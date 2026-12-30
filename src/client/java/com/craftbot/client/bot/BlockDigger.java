package com.craftbot.client.bot;

import com.craftbot.client.world.WorldSnapshot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 挖掉一个指定方块的小状态机：自动切到最快的工具、瞄准、调用 {@code MultiPlayerGameMode} 的
 * startDestroyBlock / continueDestroyBlock 推进破坏进度。寻路执行器和“挖目标矿石”共用。
 */
public final class BlockDigger {
	/** 目标被别的方块挡住、从眼睛看不到：不能穿过方块硬挖。 */
	public static final String REASON_NOT_VISIBLE = "blocked by another block";

	public enum Result {
		WORKING, DONE, FAILED
	}

	private BlockPos pos;
	private net.minecraft.world.level.block.Block targetBlock;
	private int ticks;
	private int timeout;
	private String failReason = "";

	/** 取消当前挖掘并松开按键。 */
	public void reset(Minecraft mc) {
		if (pos != null && mc.gameMode != null && mc.gameMode.isDestroying()) {
			mc.gameMode.stopDestroyBlock();
		}
		pos = null;
		targetBlock = null;
		ticks = 0;
		timeout = 0;
	}

	public boolean isActive() {
		return pos != null;
	}

	public int ticks() {
		return ticks;
	}

	public String failReason() {
		return failReason;
	}

	public BlockPos pos() {
		return pos;
	}

	/** 该位置是否已经可以通行（空气、无碰撞且非流体非危险的方块）。 */
	public static boolean isOpen(ClientLevel level, BlockPos pos, BlockState state) {
		if (!state.getFluidState().isEmpty()) {
			return false;
		}
		if (state.isAir()) {
			return true;
		}
		if (WorldSnapshot.isHazard(state)) {
			return false;
		}
		return state.getCollisionShape(level, pos).isEmpty();
	}

	public Result tick(Minecraft mc, LocalPlayer player, ClientLevel level, BlockPos target, ToolPolicy policy) {
		failReason = "";
		BlockState state = level.getBlockState(target);
		if (isOpen(level, target, state)) {
			reset(mc);
			return Result.DONE;
		}
		if (!state.getFluidState().isEmpty()) {
			reset(mc);
			failReason = "blocked by fluid";
			return Result.FAILED;
		}
		if (state.getDestroySpeed(level, target) < 0f) {
			reset(mc);
			failReason = "block is unbreakable";
			return Result.FAILED;
		}
		// 只能挖眼睛直接看得见的方块：中间隔着别的实心方块（斜着挖角、隔着墙挖矿）一律拒绝，绝不“穿过方块挖方块”
		Aim.Hit hit = Aim.findVisible(level, player, target);
		if (hit == null) {
			reset(mc);
			failReason = REASON_NOT_VISIBLE;
			return Result.FAILED;
		}
		if (pos != null && !pos.equals(target)) {
			reset(mc);
		}
		int slot = ToolSupport.pickDigSlot(player, state, policy.minDurability());
		if ((slot == ToolSupport.STOP_DURABILITY || slot == ToolSupport.STOP_NO_TOOL) && policy.toolSwitch()
				&& ToolSwitch.swapInSpare(mc, player, state, policy.minDurability())) {
			// 当前工具不够用（耐久不足或已经坏了）：背包里有备用工具，已换进快捷栏，重新选
			slot = ToolSupport.pickDigSlot(player, state, policy.minDurability());
		}
		if (slot == ToolSupport.STOP_DURABILITY) {
			reset(mc);
			failReason = PathExecutor.REASON_DURABILITY;
			return Result.FAILED;
		}
		if (slot == ToolSupport.STOP_NO_TOOL) {
			reset(mc);
			failReason = PathExecutor.REASON_NO_TOOL;
			return Result.FAILED;
		}
		ToolSupport.selectSlot(player, slot);
		Direction face = hit.face();
		Aim.lookAt(player, hit.location());

		if (pos == null) {
			pos = target;
			targetBlock = state.getBlock();
			ticks = 0;
			float estimate = ToolSupport.estimateDigTicks(player, level, target, state, policy);
			timeout = (int) Math.min(4000, (Float.isFinite(estimate) ? estimate : 100f) * 3f + 80f);
			mc.gameMode.startDestroyBlock(target, face);
			// 原版 startAttack 在挖方块时会立刻开始挥手并通知服务端，否则手/工具会一直僵着
			HandSwing.attack(player);
			ticks = 1;
			return Result.WORKING;
		}
		if (targetBlock != state.getBlock()) {
			// 方块种类变了（比如沙子落进来）：下一 tick 重新开始
			reset(mc);
			return Result.WORKING;
		}
		if (mc.gameMode.continueDestroyBlock(target, face)) {
			// 原版 continueAttack 每 tick 推进破坏进度成功时都会继续挥手（26.3 的挥动不会自己循环）
			HandSwing.attack(player);
		}
		ticks++;
		if (ticks > timeout) {
			reset(mc);
			failReason = "dig timeout";
			return Result.FAILED;
		}
		return Result.WORKING;
	}
}
