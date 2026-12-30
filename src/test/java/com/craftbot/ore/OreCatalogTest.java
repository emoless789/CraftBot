package com.craftbot.ore;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OreCatalogTest {
	@Test
	void catalogIsWellFormed() {
		Set<String> ids = new HashSet<>();
		for (OreGroup group : OreCatalog.GROUPS) {
			assertTrue(ids.add(group.id()), "duplicate id: " + group.id());
			assertNotNull(group.displayName());
			assertTrue(!group.displayName().isBlank());
		}
		assertEquals(10, OreCatalog.GROUPS.size());
		for (String expected : List.of("coal", "iron", "copper", "gold", "redstone", "lapis", "diamond", "emerald",
				"quartz", "ancient_debris")) {
			assertTrue(ids.contains(expected), "missing ore group: " + expected);
		}
	}

	@Test
	void taggedOresUseVanillaOreTags() {
		for (String id : List.of("coal", "iron", "copper", "gold", "redstone", "lapis", "diamond", "emerald")) {
			OreGroup group = OreCatalog.byId(id).orElseThrow();
			assertNotNull(group.tag(), id + " should be tag-based");
			assertNull(group.blockId());
			assertEquals("minecraft", group.tag().location().getNamespace());
			assertEquals(id + "_ores", group.tag().location().getPath());
		}
	}

	@Test
	void quartzAndDebrisMatchSpecificBlocks() {
		OreGroup quartz = OreCatalog.byId("quartz").orElseThrow();
		assertNull(quartz.tag());
		assertEquals("minecraft:nether_quartz_ore", quartz.blockId().toString());

		OreGroup debris = OreCatalog.byId("ancient_debris").orElseThrow();
		assertNull(debris.tag());
		assertEquals("minecraft:ancient_debris", debris.blockId().toString());
	}

	@Test
	void generationDimensionsFollowVanillaWorldGen() {
		// 下界石英和远古残骸只在下界生成（在主世界下命令挖它们要先走传送门去下界）
		assertEquals(Set.of(OreDimension.NETHER), OreCatalog.byId("quartz").orElseThrow().dimensions());
		assertEquals(Set.of(OreDimension.NETHER), OreCatalog.byId("ancient_debris").orElseThrow().dimensions());
		// #minecraft:gold_ores 含下界金矿：两界都有
		assertEquals(Set.of(OreDimension.OVERWORLD, OreDimension.NETHER),
				OreCatalog.byId("gold").orElseThrow().dimensions());
		// 其余原版矿石只在主世界生成
		for (String id : List.of("coal", "iron", "copper", "redstone", "lapis", "diamond", "emerald")) {
			assertEquals(Set.of(OreDimension.OVERWORLD), OreCatalog.byId(id).orElseThrow().dimensions(), id);
		}
	}

	@Test
	void sanitizeDropsUnknownAndFollowsCatalogOrder() {
		Set<String> result = OreCatalog.sanitize(List.of("diamond", "bogus", " IRON ", "diamond", "", "Diamond"));
		assertEquals(List.of("iron", "diamond"), List.copyOf(result));
	}

	@Test
	void sanitizeHandlesNull() {
		assertTrue(OreCatalog.sanitize(null).isEmpty());
	}

	@Test
	void defaultEnabledCoversAllGroups() {
		Set<String> enabled = OreCatalog.defaultEnabled();
		assertEquals(OreCatalog.GROUPS.size(), enabled.size());
		for (OreGroup group : OreCatalog.GROUPS) {
			assertTrue(enabled.contains(group.id()));
		}
	}

	@Test
	void displayNameFallsBackToId() {
		assertEquals("Diamond", OreCatalog.displayName("diamond"));
		assertEquals("unknown_thing", OreCatalog.displayName("unknown_thing"));
	}

	@Test
	void matcherWithoutValidOresNeverMatches() {
		OreCatalog.GroupMatcher empty = OreCatalog.matcher(Set.of());
		assertEquals(null, empty.matchGroup(null));
		OreCatalog.GroupMatcher onlyUnknown = OreCatalog.matcher(Set.of("bogus"));
		assertEquals(null, onlyUnknown.matchGroup(null));
		assertTrue(!empty.matches(null) && !onlyUnknown.matches(null));
	}
}
