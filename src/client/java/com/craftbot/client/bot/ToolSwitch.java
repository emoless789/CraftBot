package com.craftbot.client.bot;

import com.craftbot.CraftBotMod;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 自动换工具：当前快捷栏里的工具不够用（耐久不足或已经坏了）时，从背包主区挑一把备用工具，和快捷栏里该顶掉的槽位交换。
 * 和原版背包里 Shift/数字键交换是同一个容器点击（{@link ContainerInput#SWAP}），不需要打开背包界面。
 */
public final class ToolSwitch {

	private ToolSwitch() {
	}

	/**
	 * 尝试把一把能挖 state 的备用工具换进快捷栏。返回 true 表示换工具成功（快捷栏里现在多了一把能用的工具）。
	 * 玩家开着箱子等其他容器界面时不换（点击会被忽略），返回 false，外层按原来的规则停下。
	 */
	public static boolean swapInSpare(Minecraft mc, LocalPlayer player, BlockState state, double minDurability) {
		if (mc.gameMode == null || !AutoDrop.containerReady(player)) {
			return false;
		}
		int spare = ToolSupport.findSpareSlot(player, state, minDurability);
		if (spare < 0) {
			return false;
		}
		int receiver = ToolSupport.findReceiverSlot(player, state, minDurability);
		if (receiver < 0) {
			return false;
		}
		InventoryMenu menu = player.inventoryMenu;
		int menuSlot = AutoDrop.menuSlotFor(menu, player.getInventory(), spare);
		if (menuSlot < 0) {
			return false;
		}
		ItemStack spareStack = player.getInventory().getItem(spare).copy();
		String displaced = describe(player.getInventory().getItem(receiver));
		// 按钮号就是快捷栏槽位（0..8）：背包槽 spare 和快捷栏槽 receiver 交换
		mc.gameMode.handleContainerInput(menu.containerId, menuSlot, receiver, ContainerInput.SWAP, player);
		ItemStack now = player.getInventory().getItem(receiver);
		if (now.getItem() != spareStack.getItem() || now.getDamageValue() != spareStack.getDamageValue()) {
			// 客户端预测没有生效：这次不算，外层会按原规则停下，别在这里死循环
			CraftBotMod.LOGGER.info("Tool switch into hotbar slot {} did not take effect", receiver);
			return false;
		}
		CraftBotMod.LOGGER.info("Tool switch: hotbar slot {} now {} (was {}), spare from inventory slot {}", receiver,
				describe(now), displaced, spare);
		return true;
	}

	private static String describe(ItemStack stack) {
		return stack.isEmpty() ? "empty" : stack.getHoverName().getString();
	}
}
