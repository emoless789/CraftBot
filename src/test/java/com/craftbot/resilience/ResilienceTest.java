package com.craftbot.resilience;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ResilienceTest {
	@Test
	void backoffDoublesUntilCapThenGivesUp() {
		RetryBackoff backoff = new RetryBackoff(20, 100, 4);
		assertEquals(20, backoff.nextDelayTicks());
		assertEquals(40, backoff.nextDelayTicks());
		assertEquals(80, backoff.nextDelayTicks());
		assertEquals(100, backoff.nextDelayTicks());
		assertTrue(backoff.exhausted());
		assertEquals(4, backoff.attempts());
	}

	@Test
	void backoffResetStartsOver() {
		RetryBackoff backoff = new RetryBackoff(10, 1000, 2);
		backoff.nextDelayTicks();
		backoff.nextDelayTicks();
		assertTrue(backoff.exhausted());
		backoff.reset();
		assertFalse(backoff.exhausted());
		assertEquals(10, backoff.nextDelayTicks());
	}

	@Test
	void backoffDoesNotOverflowForLargeAttemptCounts() {
		RetryBackoff backoff = new RetryBackoff(1000, 60_000, 1000);
		int last = 0;
		for (int i = 0; i < 200; i++) {
			last = backoff.nextDelayTicks();
			assertTrue(last >= 0 && last <= 60_000);
		}
		assertEquals(60_000, last);
	}

	@Test
	void backoffRejectsInvalidArguments() {
		assertThrows(IllegalArgumentException.class, () -> new RetryBackoff(-1, 10, 1));
		assertThrows(IllegalArgumentException.class, () -> new RetryBackoff(20, 10, 1));
		assertThrows(IllegalArgumentException.class, () -> new RetryBackoff(10, 20, 0));
	}

	@Test
	void watchdogFiresWhenNothingProgresses() {
		ProgressWatchdog dog = new ProgressWatchdog(100, 4.0);
		assertFalse(dog.observe(0, true, 0, 64, 0, 0));
		for (long t = 1; t < 100; t++) {
			assertFalse(dog.observe(t, true, 0.5, 64, 0.5, 0), "tick " + t);
		}
		assertTrue(dog.observe(100, true, 0.5, 64, 0.5, 0));
		// 触发后自动重新计时：紧接着不会再次触发
		assertFalse(dog.observe(101, true, 0.5, 64, 0.5, 0));
	}

	@Test
	void watchdogResetsOnMiningOrMovement() {
		ProgressWatchdog dog = new ProgressWatchdog(50, 4.0);
		dog.observe(0, true, 0, 64, 0, 0);
		assertFalse(dog.observe(40, true, 0, 64, 0, 1)); // 挖到一块矿：计数变化算进展
		assertFalse(dog.observe(80, true, 0, 64, 0, 1)); // 距上次进展只过了 40 tick
		assertFalse(dog.observe(85, true, 6, 64, 0, 1)); // 移动超过 4 格：算进展
		assertFalse(dog.observe(130, true, 6, 64, 0, 1));
		assertTrue(dog.observe(136, true, 6, 64, 0, 1));
	}

	@Test
	void watchdogClearsWhenNotBusy() {
		ProgressWatchdog dog = new ProgressWatchdog(10, 4.0);
		dog.observe(0, true, 0, 64, 0, 0);
		for (long t = 1; t < 9; t++) {
			dog.observe(t, true, 0, 64, 0, 0);
		}
		// 进入进食/战斗等不计时的状态：计时清零，之后回到忙碌不应立刻触发
		assertFalse(dog.observe(9, false, 0, 64, 0, 0));
		assertFalse(dog.observe(10, true, 0, 64, 0, 0));
		assertFalse(dog.observe(19, true, 0, 64, 0, 0));
		assertTrue(dog.observe(20, true, 0, 64, 0, 0));
	}

	@Test
	void errorBudgetAllowsOccasionalErrorsButNotBursts() {
		ErrorBudget budget = new ErrorBudget(3, 100);
		assertFalse(budget.recordAndCheckExceeded(0));
		assertFalse(budget.recordAndCheckExceeded(10));
		assertFalse(budget.recordAndCheckExceeded(20));
		assertTrue(budget.recordAndCheckExceeded(30));
		assertEquals(4, budget.recentCount(30));
	}

	@Test
	void errorBudgetForgetsOldErrors() {
		ErrorBudget budget = new ErrorBudget(2, 100);
		assertFalse(budget.recordAndCheckExceeded(0));
		assertFalse(budget.recordAndCheckExceeded(50));
		// 第一次错误已经滑出窗口：又来一次也不超预算
		assertFalse(budget.recordAndCheckExceeded(120));
		assertEquals(2, budget.recentCount(120));
		budget.clear();
		assertEquals(0, budget.recentCount(120));
	}
}
