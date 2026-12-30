package com.craftbot.client.bot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ServerboundPunchPacket;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.BlockHitResult;

/**
 * 手部动画：复刻原版 {@code Minecraft.startAttack / continueAttack / startUseItem} 的挥手机制。
 * <p>
 * 26.3 里 {@code MultiPlayerGameMode} 的 startDestroyBlock / continueDestroyBlock / useItemOn 不再自己触发挥手，
 * 而是由调用方（原版 Minecraft 的按键处理）在交互成功后调用
 * {@code LocalPlayer.swing(hand, SwingAnimation, false)} 预测播放动画，挖掘时还要单独发
 * {@link ServerboundPunchPacket} 通知服务端。机器人直接调 gameMode 的底层方法，必须自己补上这一步，
 * 否则第一人称的手/工具、第三人称的手臂在挖矿和放置时都不会动，其他玩家也看不到挥动。
 */
final class HandSwing {
	private HandSwing() {
	}

	/** 挖掘方块时每 tick 的挥动（对应原版 startAttack / continueAttack 的方块分支）。 */
	static void attack(LocalPlayer player) {
		ItemStack stack = player.getItemInHand(InteractionHand.MAIN_HAND);
		// 和原版一样按手里的物品选动画：普通工具 WHACK 是普通挥臂，长矛等物品是 STAB
		player.swing(InteractionHand.MAIN_HAND, stack.getAttackAnimation(), false);
		if (player.connection != null) {
			// 服务端据此广播挥动动画并重置攻击冷却；原版挖掘时每 tick 都会发
			player.connection.send(ServerboundPunchPacket.INSTANCE);
		}
	}

	/** 放置/交互方块（对应原版 startUseItem 的方块分支）：预测成功才挥手，消耗了物品还要做手部下沉动画。 */
	static InteractionResult useItemOn(Minecraft mc, LocalPlayer player, InteractionHand hand, BlockHitResult hit) {
		ItemStack stack = player.getItemInHand(hand);
		SwingAnimation animation = stack.getInteractAnimation();
		int countBefore = stack.getCount();
		InteractionResult result = mc.gameMode.useItemOn(player, hand, hit);
		if (result instanceof InteractionResult.Success success
				&& success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
			player.swing(hand, animation, false);
			if (!stack.isEmpty() && (stack.getCount() != countBefore || player.hasInfiniteMaterials())) {
				player.itemUsed(hand);
			}
		}
		return result;
	}
}
