package com.craftbot.resilience;

/**
 * 指数退避（纯逻辑，单位由调用方决定，这里统一用游戏 tick）。
 * 第 n 次失败后等待 {@code min(baseTicks * 2^n, maxTicks)}，累计失败达到 {@code maxAttempts} 次后就放弃。
 * 连续运行时用来控制重连、重试这类“失败了要等一会儿再试”的动作，避免紧循环打爆服务器或刷日志。
 */
public final class RetryBackoff {
	private final int baseTicks;
	private final int maxTicks;
	private final int maxAttempts;
	private int attempts;

	public RetryBackoff(int baseTicks, int maxTicks, int maxAttempts) {
		if (baseTicks < 0 || maxTicks < baseTicks || maxAttempts < 1) {
			throw new IllegalArgumentException("invalid backoff: base=" + baseTicks + " max=" + maxTicks
					+ " attempts=" + maxAttempts);
		}
		this.baseTicks = baseTicks;
		this.maxTicks = maxTicks;
		this.maxAttempts = maxAttempts;
	}

	/** 已经记录的失败次数。 */
	public int attempts() {
		return attempts;
	}

	/** 失败次数已经用完，应当放弃。 */
	public boolean exhausted() {
		return attempts >= maxAttempts;
	}

	/** 记一次失败并返回下一次尝试前应等待的 tick 数。 */
	public int nextDelayTicks() {
		long delay = (long) baseTicks << Math.min(attempts, 30);
		attempts++;
		return (int) Math.min(delay, maxTicks);
	}

	/** 成功之后调用：从头开始计算退避。 */
	public void reset() {
		attempts = 0;
	}
}
