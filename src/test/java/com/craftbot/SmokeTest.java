package com.craftbot;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 冒烟测试：确认 JUnit 6 + Java 25 测试管线可用。 */
class SmokeTest {
	@Test
	void modIdIsStable() {
		assertEquals("craftbot", CraftBotMod.MOD_ID);
		assertTrue(CraftBotMod.VERSION.matches("\\d+\\.\\d+\\.\\d+.*"));
	}
}
