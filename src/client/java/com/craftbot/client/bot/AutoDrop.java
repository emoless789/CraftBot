package com.craftbot.client.bot;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

import com.craftbot.CraftBotMod;
import com.craftbot.config.CraftBotConfig;
import com.craftbot.config.DropRules;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

/**
 * 背包自动清理：按黑名单/白名单规则把背包里匹配的物品整组扔出去。
 * <ul>
 * <li>规则见 {@link DropRules}：黑名单扔列表里的物品；白名单只保留列表里的物品；有耐久的物品（工具/武器/护甲）永不丢弃；</li>
 * <li>实现方式和原版背包界面里按 Ctrl+Q 扔整组完全一样：对玩家背包菜单（{@code containerId = 0}）的对应槽位发
 * {@link ContainerInput#THROW} + button 1（{@code MultiPlayerGameMode.handleContainerInput} → {@code clicked} →
 * {@code Slot.safeTake} + {@code player.drop}，客户端预测移除并给服务端发 {@code ServerboundContainerClickPacket}）；</li>
 * <li>后台进行、不打断挖矿流程：每 {@value #DROP_INTERVAL_TICKS} tick 扔一组，最多 {@value #MAX_PASS_TICKS} tick 兜底；</li>
 * <li>自动触发条件是背包 36 格全部占满（和以前 "Inventory full, stopping" 的判定一致）；扔完一轮后
 * {@value #AUTO_COOLDOWN_TICKS} tick 内不再自动触发（防止刚扔到地上的东西被立刻捡回来时反复触发）。</li>
 * </ul>
 */
final class AutoDrop {
	enum Status {
		/** 没在清理。 */
		IDLE,
		/** 这一轮清理还在进行。 */
		RUNNING,
		/** 这一轮清理刚结束（刚扔完 / 没东西可扔 / 超时）。 */
		DONE
	}

	/** 每组之间隔多少 tick（避免同一 tick 连发多个容器点击包）。 */
	private static final int DROP_INTERVAL_TICKS = 2;
	/** 一轮清理最多持续多少 tick（例如玩家一直开着箱子界面时兜底结束）。 */
	private static final int MAX_PASS_TICKS = 400;
	/** 一轮自动清理结束后的冷却 tick 数。 */
	private static final int AUTO_COOLDOWN_TICKS = 100;

	private boolean active;
	private boolean manual;
	private int ticks;
	private int nextDropTick;
	private int droppedStacks;
	private int droppedItems;
	private int totalStacksDropped;
	private int autoCooldown;
	/** 本次清理扔掉的物品种类（路径名）→ 数量。 */
	private final Map<String, Integer> droppedNames = new LinkedHashMap<>();
	/** 发过丢弃请求但客户端预测没有生效的槽位（例如服务器拒绝），这一轮里跳过它们。 */
	private final Set<Integer> failedSlots = new LinkedHashSet<>();
	private String lastSummary = "";

	boolean isActive() {
		return active;
	}

	boolean isManual() {
		return manual;
	}

	/** 本次（或最近一次）清理扔掉的组数。 */
	int droppedStacks() {
		return droppedStacks;
	}

	/** 本次（或最近一次）清理扔掉的物品总数。 */
	int droppedItems() {
		return droppedItems;
	}

	/** 累计扔掉的组数。 */
	int totalStacksDropped() {
		return totalStacksDropped;
	}

	String lastSummary() {
		return lastSummary;
	}

	String describe() {
		return droppedStacks == 0 ? "Cleaning inventory" : "Cleaning inventory: dropped " + droppedStacks + " stack(s)";
	}

	// ---------------------------------------------------------------- 规则判定

	/** 物品 id（{@code minecraft:cobblestone} 形式）；空物品返回 null。 */
	static String itemId(ItemStack stack) {
		if (stack == null || stack.isEmpty()) {
			return null;
		}
		return BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
	}

	/** 这格物品按当前清理规则会不会被扔掉（工具/武器/护甲等有耐久的物品永不丢弃）。 */
	static boolean isDroppable(ItemStack stack, CraftBotConfig cfg) {
		if (stack == null || stack.isEmpty()) {
			return false;
		}
		return DropRules.shouldDrop(itemId(stack), stack.isDamageableItem(), cfg);
	}

	/** 背包（36 格）里有没有可以按规则扔掉的物品。 */
	static boolean hasDroppable(LocalPlayer player, CraftBotConfig cfg) {
		Inventory inventory = player.getInventory();
		for (int slot = 0; slot < Inventory.INVENTORY_SIZE; slot++) {
			if (isDroppable(inventory.getItem(slot), cfg)) {
				return true;
			}
		}
		return false;
	}

	/** 背包 36 格是否全被占用（没有空格）。 */
	static boolean isInventoryFull(LocalPlayer player) {
		return player.getInventory().getFreeSlot() == -1;
	}

	/** 现在能否对玩家背包做容器点击：玩家没有开着箱子/工作台等其他容器界面，且游戏允许丢弃物品。 */
	static boolean containerReady(LocalPlayer player) {
		return player.containerMenu == player.inventoryMenu && player.canDropItems() && !player.isSpectator();
	}

	/** 自动清理是否该触发：开着自动清理、背包满了、没有在使用物品（例如正在吃东西）、且确实有能扔的东西。 */
	boolean canAutoStart(LocalPlayer player, CraftBotConfig cfg) {
		return !active && autoCooldown <= 0 && cfg.autoDrop && containerReady(player) && isInventoryFull(player)
				&& !player.isUsingItem() && hasDroppable(player, cfg);
	}

	// ---------------------------------------------------------------- 清理流程

	void begin(LocalPlayer player, boolean manual) {
		active = true;
		this.manual = manual;
		ticks = 0;
		nextDropTick = 0;
		droppedStacks = 0;
		droppedItems = 0;
		droppedNames.clear();
		failedSlots.clear();
		lastSummary = "";
		CraftBotMod.LOGGER.info("Inventory cleanup started at {} ({})", player.blockPosition(), manual ? "manual" : "auto");
	}

	/** 取消/重置（停止、开始新任务、离开世界时调用）。 */
	void end() {
		active = false;
		manual = false;
		ticks = 0;
		failedSlots.clear();
		autoCooldown = 0;
	}

	/** 每 tick 调用（空闲和运行中都调）。不在清理时只推进自动触发冷却。 */
	Status tick(Minecraft mc, LocalPlayer player, CraftBotConfig cfg) {
		if (!active) {
			if (autoCooldown > 0) {
				autoCooldown--;
			}
			return Status.IDLE;
		}
		ticks++;
		if (ticks > MAX_PASS_TICKS) {
			CraftBotMod.LOGGER.info("Inventory cleanup timed out after {} ticks ({} stack(s) dropped)", ticks, droppedStacks);
			return finishPass();
		}
		// 玩家自己开着箱子/工作台等容器界面时先等着（容器 id 不匹配，点击会被忽略），关掉后继续
		if (!containerReady(player)) {
			return Status.RUNNING;
		}
		if (ticks < nextDropTick) {
			return Status.RUNNING;
		}
		Inventory inventory = player.getInventory();
		InventoryMenu menu = player.inventoryMenu;
		for (int invSlot = 0; invSlot < Inventory.INVENTORY_SIZE; invSlot++) {
			if (failedSlots.contains(invSlot)) {
				continue;
			}
			ItemStack stack = inventory.getItem(invSlot);
			if (!isDroppable(stack, cfg)) {
				continue;
			}
			int menuSlot = menuSlotFor(menu, inventory, invSlot);
			if (menuSlot < 0) {
				failedSlots.add(invSlot);
				continue;
			}
			int count = stack.getCount();
			String itemPath = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
			// 和原版背包界面按 Ctrl+Q 一样：THROW + button 1 表示整组扔出
			mc.gameMode.handleContainerInput(menu.containerId, menuSlot, 1, ContainerInput.THROW, player);
			nextDropTick = ticks + DROP_INTERVAL_TICKS;
			if (inventory.getItem(invSlot).isEmpty()) {
				droppedStacks++;
				droppedItems += count;
				totalStacksDropped++;
				droppedNames.merge(itemPath, count, Integer::sum);
			} else {
				// 客户端预测没有生效（例如服务器拒绝）：跳过这一格，别在同一格上死循环
				failedSlots.add(invSlot);
			}
			return Status.RUNNING;
		}
		return finishPass();
	}

	private Status finishPass() {
		active = false;
		manual = false;
		ticks = 0;
		failedSlots.clear();
		autoCooldown = AUTO_COOLDOWN_TICKS;
		if (droppedStacks == 0) {
			lastSummary = "Nothing to drop";
		} else {
			lastSummary = "Dropped " + droppedStacks + " stack(s) (" + droppedItems + " item(s): " + describeNames() + ")";
		}
		CraftBotMod.LOGGER.info("Inventory cleanup finished: {}", lastSummary);
		return Status.DONE;
	}

	private String describeNames() {
		StringBuilder sb = new StringBuilder();
		for (Map.Entry<String, Integer> entry : droppedNames.entrySet()) {
			if (sb.length() > 0) {
				sb.append(", ");
			}
			sb.append(entry.getKey()).append(" x").append(entry.getValue());
		}
		return sb.toString();
	}

	/** 背包槽位下标（0..35：0..8 快捷栏、9..35 背包）→ 玩家背包菜单（InventoryMenu）里的槽位编号（slots 列表下标）。 */
	static int menuSlotFor(InventoryMenu menu, Inventory inventory, int invSlot) {
		for (int i = 0; i < menu.slots.size(); i++) {
			Slot slot = menu.slots.get(i);
			if (slot.container == inventory && slot.getContainerSlot() == invSlot) {
				return i;
			}
		}
		return -1;
	}
}
