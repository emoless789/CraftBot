package com.craftbot.client.bot;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import com.craftbot.ore.OreCatalog;
import com.craftbot.ore.OreGroup;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 快捷栏工具与放置材料相关工具函数。约定：工具和方块只用快捷栏 0..8 里的物品；进食额外支持副手（左手）。
 */
public final class ToolSupport {
	public static final int HOTBAR_SIZE = 9;
	/**
	 * 副手（左手）在 {@link Inventory#getItem(int)} 里的槽位号（{@code Inventory.SLOT_OFFHAND} = 40）。
	 * 进食时和快捷栏 0..8 一样作为食物来源，但不需要也不能用 {@link #selectSlot} 选中。
	 */
	public static final int OFFHAND_SLOT = Inventory.SLOT_OFFHAND;
	/** 食物来源总数：快捷栏 0..8 加副手。 */
	public static final int FOOD_SLOT_COUNT = HOTBAR_SIZE + 1;
	/** pickDigSlot：空手即可（不需要工具或工具帮不上忙）。 */
	public static final int EMPTY_HAND = -1;
	/** pickDigSlot：有能用的工具，但耐久都低于阈值。 */
	public static final int STOP_DURABILITY = -2;
	/** pickDigSlot：没有能正确采集该方块的物品。 */
	public static final int STOP_NO_TOOL = -3;

	private ToolSupport() {
	}

	/**
	 * 快捷栏里是否有能正确采集该方块的物品（不需要正确工具的方块空手也算）。{@code withSpares} 为真时背包里的备用工具也算
	 * （开了自动换工具：缺的工具可以从背包换进来）。
	 */
	public static boolean hasAnyHarvestTool(Player player, BlockState state, boolean withSpares) {
		Inventory inventory = player.getInventory();
		for (int slot = 0; slot < scanLimit(withSpares); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty() && stack.isCorrectToolForDrops(state)) {
				return true;
			}
		}
		return !state.requiresCorrectToolForDrops();
	}

	/**
	 * 快捷栏（开自动换工具时含背包）里没有任何物品能正确采集的矿石分组 id（按矿石目录顺序）。用于“缺少工具”判定：分组按注册表里的方块状态逐个检查
	 * {@link #hasAnyHarvestTool}，只要有一种方块能被物品正确采集就算可挖；注册表里找不到该分组的任何方块时无法判断，不计入缺少。
	 */
	public static List<String> oreGroupsWithoutHarvestTool(Player player, Collection<String> oreIds, boolean withSpares) {
		List<String> missing = new ArrayList<>();
		for (String id : OreCatalog.sanitize(oreIds)) {
			if (!canHarvestOreGroup(player, id, withSpares)) {
				missing.add(id);
			}
		}
		return missing;
	}

	private static boolean canHarvestOreGroup(Player player, String oreId, boolean withSpares) {
		OreGroup group = OreCatalog.byId(oreId).orElse(null);
		if (group == null) {
			return true;
		}
		List<BlockState> states = oreGroupStates(group);
		if (states.isEmpty()) {
			return true;
		}
		for (BlockState state : states) {
			if (hasAnyHarvestTool(player, state, withSpares)) {
				return true;
			}
		}
		return false;
	}

	/** 矿石分组在注册表里对应的全部方块默认状态（tag 分组取 tag 里所有方块，按方块 id 的分组只取那一个方块）。 */
	private static List<BlockState> oreGroupStates(OreGroup group) {
		List<BlockState> states = new ArrayList<>();
		if (group.tag() != null) {
			for (Holder<Block> holder : BuiltInRegistries.BLOCK.getTagOrEmpty(group.tag())) {
				states.add(holder.value().defaultBlockState());
			}
		} else if (group.blockId() != null) {
			BuiltInRegistries.BLOCK.getOptional(group.blockId()).ifPresent(block -> states.add(block.defaultBlockState()));
		}
		return states;
	}

	/** 物品剩余耐久比例（不可损坏的物品返回 1）。 */
	public static float durabilityRatio(ItemStack stack) {
		if (!stack.isDamageableItem()) {
			return 1f;
		}
		int max = stack.getMaxDamage();
		return max <= 0 ? 1f : (max - stack.getDamageValue()) / (float) max;
	}

	/**
	 * 选快捷栏里挖该方块最快的槽位。返回 0..8、{@link #EMPTY_HAND}、{@link #STOP_DURABILITY} 或 {@link #STOP_NO_TOOL}。
	 * 耐久比例低于 {@code minDurabilityPercent} 的工具不参与选择。
	 */
	public static int pickDigSlot(Player player, BlockState state, double minDurabilityPercent) {
		Inventory inventory = player.getInventory();
		boolean requiresCorrect = state.requiresCorrectToolForDrops();
		int bestSlot = EMPTY_HAND;
		float bestSpeed = requiresCorrect ? -1f : 1f; // 空手速度 1.0
		boolean foundValid = !requiresCorrect;
		boolean sawToolBelowThreshold = false;
		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				continue;
			}
			boolean correct = stack.isCorrectToolForDrops(state);
			if (requiresCorrect && !correct) {
				continue;
			}
			if (stack.isDamageableItem() && durabilityRatio(stack) < minDurabilityPercent) {
				sawToolBelowThreshold = true;
				continue;
			}
			float speed = stack.getDestroySpeed(state);
			if (!foundValid || speed > bestSpeed) {
				bestSlot = slot;
				bestSpeed = speed;
				foundValid = true;
			}
		}
		if (foundValid) {
			return bestSlot;
		}
		return sawToolBelowThreshold ? STOP_DURABILITY : STOP_NO_TOOL;
	}

	/**
	 * 选一把背包（36 格主背包，不含快捷栏）里能挖该方块、耐久够用且挖得最快的备用工具，返回背包槽位号（9..35）；没有返回 -1。
	 * 只在方块需要正确工具时才找（不需要的话快捷栏里总有能用的）。
	 */
	public static int findSpareSlot(Player player, BlockState state, double minDurabilityPercent) {
		if (!state.requiresCorrectToolForDrops()) {
			return -1;
		}
		Inventory inventory = player.getInventory();
		int best = -1;
		float bestSpeed = -1f;
		for (int slot = HOTBAR_SIZE; slot < Inventory.INVENTORY_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty() || !stack.isCorrectToolForDrops(state)) {
				continue;
			}
			if (stack.isDamageableItem() && durabilityRatio(stack) < minDurabilityPercent) {
				continue;
			}
			float speed = stack.getDestroySpeed(state);
			if (speed > bestSpeed) {
				best = slot;
				bestSpeed = speed;
			}
		}
		return best;
	}

	/**
	 * 备用工具要换进来时，快捷栏里应该被顶掉的槽位：先找空格；没有就找耐久已经不够用、或者挖这个方块用不上的可损坏物品（工具/武器）。
	 * 食物和可放置方块不会被顶掉。找不到返回 -1。
	 */
	public static int findReceiverSlot(Player player, BlockState state, double minDurabilityPercent) {
		Inventory inventory = player.getInventory();
		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			if (inventory.getItem(slot).isEmpty()) {
				return slot;
			}
		}
		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isDamageableItem()) {
				continue;
			}
			if (durabilityRatio(stack) < minDurabilityPercent || !stack.isCorrectToolForDrops(state)) {
				return slot;
			}
		}
		return -1;
	}

	/** 扫描范围：只看快捷栏，或者（允许备用工具时）整个主背包。 */
	private static int scanLimit(boolean withSpares) {
		return withSpares ? Inventory.INVENTORY_SIZE : HOTBAR_SIZE;
	}

	/**
	 * 估算用快捷栏（策略允许换工具时含背包备用工具）里最好的工具挖开该方块需要的 tick 数（与游戏公式同构的近似；不可采集返回 +∞）。
	 */
	public static float estimateDigTicks(Player player, ClientLevel level, BlockPos pos, BlockState state, ToolPolicy policy) {
		float hardness = state.getDestroySpeed(level, pos);
		if (hardness < 0f) {
			return Float.POSITIVE_INFINITY;
		}
		if (hardness == 0f) {
			return 1f;
		}
		boolean requiresCorrect = state.requiresCorrectToolForDrops();
		Inventory inventory = player.getInventory();
		float bestProgress = 0f;
		boolean anyCorrect = false;
		for (int slot = 0; slot < scanLimit(policy.toolSwitch()); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				continue;
			}
			boolean correct = stack.isCorrectToolForDrops(state);
			if (requiresCorrect && !correct) {
				continue;
			}
			if (correct) {
				anyCorrect = true;
			}
			if (stack.isDamageableItem() && durabilityRatio(stack) < policy.minDurability()) {
				continue;
			}
			float speed = stack.getDestroySpeed(state);
			float progress = speed / hardness / (correct ? 30f : 100f);
			bestProgress = Math.max(bestProgress, progress);
		}
		if (requiresCorrect && !anyCorrect) {
			return Float.POSITIVE_INFINITY;
		}
		if (!requiresCorrect) {
			bestProgress = Math.max(bestProgress, 1f / hardness / 100f); // 空手
		}
		if (bestProgress <= 0f) {
			return Float.POSITIVE_INFINITY;
		}
		return (float) Math.ceil(1.0 / bestProgress);
	}

	/** 切换快捷栏选中槽位并同步给服务端。slot 为 {@link #EMPTY_HAND} 时不做任何事。 */
	public static void selectSlot(LocalPlayer player, int slot) {
		if (slot < 0 || slot >= HOTBAR_SIZE) {
			return;
		}
		Inventory inventory = player.getInventory();
		if (inventory.getSelectedSlot() != slot) {
			inventory.setSelectedSlot(slot);
			player.connection.send(new ServerboundSetCarriedItemPacket(slot));
		}
	}

	/** 第 index 个食物来源槽位：0..8 是快捷栏，之后（index == HOTBAR_SIZE）是副手 {@link #OFFHAND_SLOT}。 */
	public static int foodSlot(int index) {
		return index < HOTBAR_SIZE ? index : OFFHAND_SLOT;
	}

	/** 槽位对应的使用手：{@link #OFFHAND_SLOT} 是副手，快捷栏 0..8 是主手。 */
	public static InteractionHand handForSlot(int slot) {
		return slot == OFFHAND_SLOT ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
	}

	/** 该物品能否作为搭桥/垫脚的填充方块：完整实心方块、无方块实体、不会下落。 */
	public static boolean isPlaceableMaterial(ItemStack stack) {
		if (stack.isEmpty() || !(stack.getItem() instanceof BlockItem blockItem)) {
			return false;
		}
		BlockState def = blockItem.getBlock().defaultBlockState();
		return def.isSolidRender() && !def.hasBlockEntity() && !(blockItem.getBlock() instanceof FallingBlock);
	}

	/** 快捷栏里可放置方块最多的槽位；没有则返回 -1。 */
	public static int findPlaceSlot(Player player) {
		Inventory inventory = player.getInventory();
		int best = -1;
		int bestCount = 0;
		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (isPlaceableMaterial(stack) && stack.getCount() > bestCount) {
				best = slot;
				bestCount = stack.getCount();
			}
		}
		return best;
	}

	/** 快捷栏里可放置方块的总数。 */
	public static int countPlaceMaterials(Player player) {
		Inventory inventory = player.getInventory();
		int total = 0;
		for (int slot = 0; slot < HOTBAR_SIZE; slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (isPlaceableMaterial(stack)) {
				total += stack.getCount();
			}
		}
		return total;
	}
}
