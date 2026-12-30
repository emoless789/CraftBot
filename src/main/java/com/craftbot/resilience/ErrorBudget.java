package com.craftbot.resilience;

import java.util.ArrayDeque;

/**
 * 滑动窗口错误预算（纯逻辑）：记录最近 {@code windowTicks} 内发生的意外错误次数。
 * 偶发的意外错误（一次 NPE、一次寻路异常）允许在原地恢复后继续任务；
 * 同一段时间内反复出错说明状态已经坏了，应当停止任务，而不是无限循环重启。
 */
public final class ErrorBudget {
	private final int maxErrors;
	private final long windowTicks;
	private final ArrayDeque<Long> times = new ArrayDeque<>();

	public ErrorBudget(int maxErrors, long windowTicks) {
		if (maxErrors < 1 || windowTicks < 1) {
			throw new IllegalArgumentException("invalid error budget: max=" + maxErrors + " window=" + windowTicks);
		}
		this.maxErrors = maxErrors;
		this.windowTicks = windowTicks;
	}

	/**
	 * 记录一次错误。
	 *
	 * @return true 表示窗口内的错误数已经超过预算，应当放弃恢复、停止任务
	 */
	public boolean recordAndCheckExceeded(long now) {
		prune(now);
		times.addLast(now);
		return times.size() > maxErrors;
	}

	/** 窗口内的错误数（不记录）。 */
	public int recentCount(long now) {
		prune(now);
		return times.size();
	}

	public void clear() {
		times.clear();
	}

	private void prune(long now) {
		while (!times.isEmpty() && now - times.peekFirst() >= windowTicks) {
			times.pollFirst();
		}
	}
}
