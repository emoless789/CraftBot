package com.craftbot.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DropRulesTest {
	@Test
	void normalizeItemIdAddsNamespaceAndLowercases() {
		assertEquals("minecraft:dirt", DropRules.normalizeItemId("dirt"));
		assertEquals("minecraft:dirt", DropRules.normalizeItemId("  DIRT "));
		assertEquals("minecraft:iron_ore", DropRules.normalizeItemId("Minecraft:IRON_ORE"));
		assertEquals("mymod:custom_item", DropRules.normalizeItemId("mymod:custom_item"));
		assertEquals("minecraft:cobblestone", DropRules.normalizeItemId("minecraft:cobblestone"));
	}

	@Test
	void normalizeItemIdRejectsInvalidInput() {
		assertNull(DropRules.normalizeItemId(null));
		assertNull(DropRules.normalizeItemId(""));
		assertNull(DropRules.normalizeItemId("   "));
		assertNull(DropRules.normalizeItemId("bad id"));
		assertNull(DropRules.normalizeItemId("a:b:c"));
		assertNull(DropRules.normalizeItemId("minecraft:"));
		assertNull(DropRules.normalizeItemId(":dirt"));
		assertNull(DropRules.normalizeItemId("dirt/with space"));
	}

	@Test
	void sanitizeNormalizesDeduplicatesAndSkipsInvalid() {
		Set<String> result = DropRules.sanitize(Arrays.asList("Dirt", "bogus id!", null, "minecraft:dirt", " GOLD_INGOT ", ""));
		assertEquals(List.of("minecraft:dirt", "minecraft:gold_ingot"), new ArrayList<>(result));
		assertTrue(DropRules.sanitize(null).isEmpty());
	}

	@Test
	void sanitizeCapsAtMaxItems() {
		List<String> huge = new ArrayList<>();
		for (int i = 0; i < DropRules.MAX_ITEMS + 50; i++) {
			huge.add("minecraft:item_" + i);
		}
		assertEquals(DropRules.MAX_ITEMS, DropRules.sanitize(huge).size());
	}

	@Test
	void blacklistDropsListedItemsOnly() {
		CraftBotConfig cfg = config(CraftBotConfig.DROP_MODE_BLACKLIST, "minecraft:dirt", "minecraft:cobblestone");
		assertTrue(DropRules.shouldDrop("minecraft:dirt", false, cfg));
		assertTrue(DropRules.shouldDrop("dirt", false, cfg));
		assertFalse(DropRules.shouldDrop("minecraft:stone", false, cfg));
		assertFalse(DropRules.shouldDrop("minecraft:diamond", false, cfg));
	}

	@Test
	void whitelistDropsEverythingNotListed() {
		CraftBotConfig cfg = config(CraftBotConfig.DROP_MODE_WHITELIST, "minecraft:diamond", "minecraft:gold_ingot");
		assertFalse(DropRules.shouldDrop("minecraft:diamond", false, cfg));
		assertFalse(DropRules.shouldDrop("minecraft:gold_ingot", false, cfg));
		assertTrue(DropRules.shouldDrop("minecraft:dirt", false, cfg));
		assertTrue(DropRules.shouldDrop("minecraft:stone", false, cfg));
	}

	@Test
	void emptyWhitelistDropsEverythingButEmptyBlacklistDropsNothing() {
		CraftBotConfig whitelist = config(CraftBotConfig.DROP_MODE_WHITELIST);
		assertTrue(DropRules.shouldDrop("minecraft:dirt", false, whitelist));
		CraftBotConfig blacklist = config(CraftBotConfig.DROP_MODE_BLACKLIST);
		assertFalse(DropRules.shouldDrop("minecraft:dirt", false, blacklist));
	}

	@Test
	void damageableItemsAreNeverDropped() {
		CraftBotConfig blacklist = config(CraftBotConfig.DROP_MODE_BLACKLIST, "minecraft:diamond_pickaxe");
		assertFalse(DropRules.shouldDrop("minecraft:diamond_pickaxe", true, blacklist));
		CraftBotConfig whitelist = config(CraftBotConfig.DROP_MODE_WHITELIST, "minecraft:dirt");
		assertFalse(DropRules.shouldDrop("minecraft:diamond_pickaxe", true, whitelist));
		assertFalse(DropRules.shouldDrop("minecraft:iron_sword", true, whitelist));
	}

	@Test
	void defaultConfigDropsCommonJunkInBlacklistMode() {
		CraftBotConfig cfg = new CraftBotConfig().normalize();
		assertTrue(DropRules.shouldDrop("minecraft:cobblestone", false, cfg));
		assertTrue(DropRules.shouldDrop("minecraft:dirt", false, cfg));
		assertTrue(DropRules.shouldDrop("minecraft:netherrack", false, cfg));
		assertFalse(DropRules.shouldDrop("minecraft:diamond", false, cfg));
		assertFalse(DropRules.shouldDrop("minecraft:bread", false, cfg));
		assertFalse(DropRules.shouldDrop("minecraft:diamond_pickaxe", true, cfg));
	}

	@Test
	void commonJunkReturnsIndependentCopies() {
		Set<String> first = DropRules.commonJunk();
		first.add("minecraft:gold_ingot");
		assertFalse(DropRules.commonJunk().contains("minecraft:gold_ingot"));
		// 列表本身全部是规整好的物品 id
		assertEquals(DropRules.COMMON_JUNK.size(), DropRules.sanitize(DropRules.COMMON_JUNK).size());
	}

	@Test
	void invalidAndMissingIdsAreNotDropped() {
		CraftBotConfig whitelist = config(CraftBotConfig.DROP_MODE_WHITELIST, "minecraft:dirt");
		assertFalse(DropRules.shouldDrop(null, false, whitelist));
		assertFalse(DropRules.shouldDrop("not a valid id", false, whitelist));
		assertFalse(DropRules.shouldDrop("minecraft:dirt", false, null));
	}

	private static CraftBotConfig config(String mode, String... items) {
		CraftBotConfig cfg = new CraftBotConfig();
		cfg.dropMode = mode;
		cfg.dropItems = new LinkedHashSet<>(List.of(items));
		return cfg.normalize();
	}
}
