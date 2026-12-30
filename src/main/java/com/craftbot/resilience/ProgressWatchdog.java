package com.craftbot.resilience;

/**
 * 无进展看门狗（纯逻辑）：机器人在“忙”的状态下如果很久既没挖到东西、也没有明显移动，说明卡在某个循环里
 * （反复重规划、原地转圈、挖不动又不报错），由调用方重置当前动作。
 * <p>
 * “进展”的定义：挖到矿（计数变化）或离开上一个锚点超过 {@code moveRadius} 格。锚点只在有进展时更新，
 * 所以原地抖动也会被发现；不忙（空闲、进食、战斗、撤离、复活中）时直接清零，由各自的超时机制兜底。
 */
public final class ProgressWatchdog {
	private final int stallTicks;
	private final double moveRadius;

	private boolean anchored;
	private long anchorTick;
	private double anchorX;
	private double anchorY;
	private double anchorZ;
	private int lastMined;

	public ProgressWatchdog(int stallTicks, double moveRadius) {
		if (stallTicks < 1 || moveRadius <= 0) {
			throw new IllegalArgumentException("invalid watchdog: stallTicks=" + stallTicks + " moveRadius=" + moveRadius);
		}
		this.stallTicks = stallTicks;
		this.moveRadius = moveRadius;
	}

	/**
	 * 每 tick 调用一次。
	 *
	 * @return true 表示已经超过 stallTicks 没有进展，调用方应重置当前动作；返回 true 时看门狗会自动清零重新计时
	 */
	public boolean observe(long tick, boolean busy, double x, double y, double z, int minedCount) {
		if (!busy) {
			reset();
			return false;
		}
		if (!anchored || minedCount != lastMined || distance(x, y, z) > moveRadius) {
			anchored = true;
			anchorTick = tick;
			anchorX = x;
			anchorY = y;
			anchorZ = z;
			lastMined = minedCount;
			return false;
		}
		if (tick - anchorTick >= stallTicks) {
			reset();
			return true;
		}
		return false;
	}

	/** 清零计时（任务开始/结束、动作被主动取消、进入不计时的状态时调用）。 */
	public void reset() {
		anchored = false;
		anchorTick = 0;
		lastMined = 0;
	}

	/** 从上一个锚点起已经过去的 tick 数（没有锚点时为 0），给日志和状态展示用。 */
	public long ticksSinceProgress(long tick) {
		return anchored ? tick - anchorTick : 0;
	}

	private double distance(double x, double y, double z) {
		double dx = x - anchorX;
		double dy = y - anchorY;
		double dz = z - anchorZ;
		return Math.sqrt(dx * dx + dy * dy + dz * dz);
	}
}
