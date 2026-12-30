package com.craftbot.client.bot;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import com.craftbot.CraftBotMod;
import com.craftbot.config.CraftBotConfig;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

/**
 * 自动进食：饥饿值（饱食度 0~20）掉到阈值（{@link CraftBotConfig#eatThreshold}）以下时，
 * 暂停当前动作，吃快捷栏 0..8 或副手（左手，{@link ToolSupport#OFFHAND_SLOT}）里的普通食物，吃完继续之前的流程。
 * <ul>
 * <li>自动模式只吃普通食物（{@code canAlwaysEat == false}）：金苹果这类随时能吃的食物留给 {@link Retreat} 低血量应急；</li>
 * <li>不吃时按营养值挑最高的那一格（快捷栏和副手一起挑，同分优先快捷栏）；创造模式（物品不会被消耗）下自动模式不触发；</li>
 * <li>手动“立即进食”（Web UI 的 Eat now 按钮）吃到饱为止：普通食物优先，没有普通食物且确实饿了时才吃金苹果这类食物；</li>
 * <li>与 {@link Retreat} 相同的坑：原版 {@code handleKeybinds} 在没按住使用键时会取消使用物品，
 * 所以机器人吃东西时必须按住 {@code options.keyUse}，吃完/中止后马上松开；</li>
 * <li>副手食物直接 {@code useItem(OFF_HAND)}（不切快捷栏选中格），吃完同样要松开使用键。</li>
 * </ul>
 */
final class AutoEat {
	enum Status {
		EATING, DONE
	}

	/** 一次进食最多等多久（原版吃东西 32 tick）。 */
	private static final int EAT_TIMEOUT_TICKS = 80;

	private final InputDriver input;
	private boolean active;
	/** 手动触发（Eat now）：吃到饱为止，并允许吃金苹果这类随时能吃的食物。 */
	private boolean manual;
	private int ticks;
	private int eatSlot = -1;
	private int eatTicks;
	private int eatCountBefore;
	private int nextEatTick;
	private int foodsEaten;
	private boolean keyUseHeld;
	private String itemName = "";
	private int foodLevel;
	/** 这次进食里试过但没能吃下去（没开始使用/超时/没被消耗）的食物槽位（快捷栏 0..8 或副手 {@link ToolSupport#OFFHAND_SLOT}）。 */
	private final Set<Integer> failedSlots = new HashSet<>();

	AutoEat(InputDriver input) {
		this.input = input;
	}

	boolean isActive() {
		return active;
	}

	boolean isManual() {
		return manual;
	}

	/** 机器人是否正按着使用键（吃东西中）：控制器的手动按键检测要跳过这个自己按下的键。 */
	boolean isHoldingUseKey() {
		return keyUseHeld;
	}

	int foodsEaten() {
		return foodsEaten;
	}

	String describe() {
		String suffix = String.format(Locale.ROOT, " (hunger %d/20)", foodLevel);
		return itemName.isEmpty() ? "Eating" + suffix : "Eating " + itemName + suffix;
	}

	/** 饥饿值是否低到需要自动进食：饱食度 ≤ 阈值，且快捷栏或副手有普通食物（创造模式下自动模式不触发）。 */
	static boolean shouldAutoEat(LocalPlayer player, CraftBotConfig cfg) {
		if (player.getAbilities().instabuild) {
			return false;
		}
		return player.getFoodData().getFoodLevel() <= cfg.eatThreshold
				&& findFoodSlot(player, Set.of(), false, cfg.eatThreshold) >= 0;
	}

	/** 手动进食是否可行：快捷栏或副手有能吃的普通食物，或者饿了且有金苹果这类随时能吃的食物。 */
	static boolean canManualEat(LocalPlayer player, CraftBotConfig cfg) {
		return findFoodSlot(player, Set.of(), true, cfg.eatThreshold) >= 0;
	}

	void begin(LocalPlayer player, boolean manual) {
		active = true;
		this.manual = manual;
		ticks = 0;
		eatSlot = -1;
		eatTicks = 0;
		nextEatTick = 0;
		foodsEaten = 0;
		itemName = "";
		foodLevel = player.getFoodData().getFoodLevel();
		failedSlots.clear();
	}

	/** 自动进食途中收到 Eat now 请求：升级为手动模式（吃到饱）。 */
	void promoteToManual() {
		manual = true;
	}

	void end(Minecraft mc) {
		boolean releaseItem = eatSlot >= 0 || keyUseHeld;
		active = false;
		manual = false;
		eatSlot = -1;
		eatTicks = 0;
		if (keyUseHeld) {
			keyUseHeld = false;
			mc.options.keyUse.setDown(false);
		}
		// 被打断（战斗/低血量应急/停止）时如果正在咀嚼，取消这一口（没吃完的不会被消耗）
		LocalPlayer player = mc.player;
		if (releaseItem && player != null && player.isUsingItem()) {
			mc.gameMode.releaseUsingItem(player);
		}
		input.stop();
	}

	/**
	 * 每个客户端 tick 最开头（原版 {@code Minecraft.handleKeybinds} 之前）调用：这一口已经结束（物品被吃掉，或客户端已停止使用）
	 * 就立刻松开使用键并取消使用。否则原版会以为使用键还按着，在吃完那一 tick 立刻 {@code startUseItem()} 自动开始下一口；
	 * 吃副手食物时更糟——{@code startUseItem()} 先试主手，可能顺手把主手拿着的方块放出去或把主手物品用掉。
	 * 这里只松开按键/取消使用，不清 {@code eatSlot}：{@link #tick} 还要靠它记账（吃到了 / 失败）。
	 */
	void releaseUseKeyIfFinished(Minecraft mc, LocalPlayer player) {
		if (!keyUseHeld) {
			return;
		}
		boolean finished = eatSlot < 0;
		if (!finished) {
			ItemStack stack = player.getInventory().getItem(eatSlot);
			boolean consumed = stack.isEmpty() || stack.getCount() < eatCountBefore;
			finished = consumed || !player.isUsingItem();
		}
		if (!finished) {
			return;
		}
		keyUseHeld = false;
		mc.options.keyUse.setDown(false);
		if (eatSlot >= 0 && player.isUsingItem()) {
			mc.gameMode.releaseUsingItem(player);
		}
	}

	Status tick(Minecraft mc, LocalPlayer player, CraftBotConfig cfg) {
		ticks++;
		foodLevel = player.getFoodData().getFoodLevel();
		if (eatSlot >= 0) {
			ItemStack stack = player.getInventory().getItem(eatSlot);
			boolean consumed = stack.isEmpty() || stack.getCount() < eatCountBefore;
			if (consumed) {
				// 服务器已经吃掉了一个（这一口进到肚子里了）。原版因为使用键还按着又自动开始了下一口，releaseEating 会立刻松开取消。
				foodsEaten++;
				int eatenSlot = eatSlot;
				releaseEating(mc, player);
				nextEatTick = ticks + 2;
				CraftBotMod.LOGGER.info("Auto eat: ate item in slot {} (hunger {}/20)", eatenSlot, foodLevel);
			} else if (player.isUsingItem()) {
				input.stop();
				eatTicks++;
				if (eatTicks <= EAT_TIMEOUT_TICKS) {
					return Status.EATING;
				}
				int timedOut = eatSlot;
				releaseEating(mc, player);
				failedSlots.add(timedOut);
			} else {
				// 使用被提前中止、物品没被消耗（例如服务器拒绝）
				failedSlots.add(eatSlot);
				eatSlot = -1;
				eatTicks = 0;
				if (keyUseHeld) {
					keyUseHeld = false;
					mc.options.keyUse.setDown(false);
				}
			}
		}
		if (!manual && foodLevel > cfg.eatThreshold) {
			return Status.DONE;
		}
		if (ticks < nextEatTick) {
			return Status.EATING;
		}
		int slot = findFoodSlot(player, failedSlots, manual, cfg.eatThreshold);
		if (slot < 0) {
			return Status.DONE;
		}
		startEating(mc, player, slot);
		return Status.EATING;
	}

	private void startEating(Minecraft mc, LocalPlayer player, int slot) {
		boolean offhand = slot == ToolSupport.OFFHAND_SLOT;
		if (!offhand) {
			ToolSupport.selectSlot(player, slot);
		}
		input.stop();
		if (player.isSprinting()) {
			player.setSprinting(false);
		}
		eatSlot = slot;
		eatTicks = 0;
		ItemStack stack = player.getInventory().getItem(slot);
		eatCountBefore = stack.getCount();
		itemName = stack.getHoverName().getString();
		CraftBotMod.LOGGER.info("Auto eat: eating {} ({}) at {} (hunger {}/20)", itemName,
				offhand ? "offhand" : "hotbar slot " + slot, player.blockPosition(), foodLevel);
		// 必须同时把使用键按住：否则下一 tick 原版 handleKeybinds 会以为玩家松开了右键而取消进食
		keyUseHeld = true;
		mc.options.keyUse.setDown(true);
		mc.gameMode.useItem(player, ToolSupport.handForSlot(slot));
	}

	private void releaseEating(Minecraft mc, LocalPlayer player) {
		if (keyUseHeld) {
			keyUseHeld = false;
			mc.options.keyUse.setDown(false);
		}
		if (player.isUsingItem()) {
			mc.gameMode.releaseUsingItem(player);
		}
		eatSlot = -1;
		eatTicks = 0;
	}

	/**
	 * 快捷栏 0..8 和副手（左手，{@link ToolSupport#OFFHAND_SLOT}）里现在能吃的食物槽位；没有返回 -1。
	 * 普通食物（{@code canAlwaysEat == false}）只在饱食度未满时可选，评分 1000 + 营养值（营养高的优先）；
	 * 金苹果这类随时能吃的食物只有 {@code allowAlwaysEat}（手动模式）且饱食度 ≤ 阈值时才选，评分只有营养值（排在普通食物之后）。
	 * 同分时快捷栏优先（副手排在最后）。
	 */
	static int findFoodSlot(LocalPlayer player, Set<Integer> failedSlots, boolean allowAlwaysEat, int eatThreshold) {
		Inventory inventory = player.getInventory();
		int foodLevel = player.getFoodData().getFoodLevel();
		int bestSlot = -1;
		int bestScore = Integer.MIN_VALUE;
		for (int index = 0; index < ToolSupport.FOOD_SLOT_COUNT; index++) {
			int slot = ToolSupport.foodSlot(index);
			if (failedSlots.contains(slot)) {
				continue;
			}
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				continue;
			}
			FoodProperties food = stack.get(DataComponents.FOOD);
			if (food == null) {
				continue;
			}
			int score;
			if (food.canAlwaysEat()) {
				if (!allowAlwaysEat || foodLevel > eatThreshold) {
					continue;
				}
				score = food.nutrition();
			} else {
				if (!player.canEat(false)) {
					continue;
				}
				score = 1000 + food.nutrition();
			}
			if (score > bestScore) {
				bestScore = score;
				bestSlot = slot;
			}
		}
		return bestSlot;
	}
}
