package com.craftbot.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigManagerTest {
	@TempDir
	Path tempDir;

	@Test
	void createsDefaultFileWhenMissing() throws IOException {
		Path path = tempDir.resolve("config").resolve("craftbot.json");
		ConfigManager manager = new ConfigManager(path);
		manager.load();

		assertTrue(Files.isRegularFile(path));
		String text = Files.readString(path, StandardCharsets.UTF_8);
		assertTrue(text.contains("\"scanTimeBudgetMs\""));
		assertTrue(text.contains("\"targets\""));
		assertEquals(3, manager.config().scanTimeBudgetMs);
		assertEquals(new CraftBotConfig().normalize().targets, manager.config().targets);
	}

	@Test
	void saveAndReloadRoundTrip() {
		Path path = tempDir.resolve("craftbot.json");
		ConfigManager first = new ConfigManager(path);
		first.load();
		first.config().maxExploreDistance = 1024;
		first.config().targets = new LinkedHashSet<>(List.of("diamond", "redstone"));
		first.config().exploreStrategy = CraftBotConfig.STRATEGY_TUNNEL;
		first.save();

		ConfigManager second = new ConfigManager(path);
		second.load();
		assertEquals(1024, second.config().maxExploreDistance);
		assertEquals(List.of("redstone", "diamond"), List.copyOf(second.config().targets));
		assertEquals(CraftBotConfig.STRATEGY_TUNNEL, second.config().exploreStrategy);
	}

	@Test
	void corruptFileFallsBackToDefaultsAndIsRewritten() throws IOException {
		Path path = tempDir.resolve("craftbot.json");
		Files.writeString(path, "{ this is not json", StandardCharsets.UTF_8);

		ConfigManager manager = new ConfigManager(path);
		manager.load();

		assertEquals(3, manager.config().scanTimeBudgetMs);
		String rewritten = Files.readString(path, StandardCharsets.UTF_8);
		assertTrue(rewritten.trim().startsWith("{"));
		assertTrue(rewritten.contains("\"scanTimeBudgetMs\""));
	}

	@Test
	void nonObjectJsonFallsBackToDefaults() throws IOException {
		Path path = tempDir.resolve("craftbot.json");
		Files.writeString(path, "[1, 2, 3]", StandardCharsets.UTF_8);

		ConfigManager manager = new ConfigManager(path);
		manager.load();

		assertEquals(512, manager.config().maxExploreDistance);
		assertFalse(Files.readString(path, StandardCharsets.UTF_8).startsWith("["));
	}
}
