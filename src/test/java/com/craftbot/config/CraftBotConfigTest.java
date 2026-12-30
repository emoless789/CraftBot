package com.craftbot.config;

import java.util.LinkedHashSet;
import java.util.List;

import com.craftbot.ore.OreCatalog;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CraftBotConfigTest {
	@Test
	void defaultsAreNormalized() {
		CraftBotConfig cfg = new CraftBotConfig().normalize();
		assertEquals(OreCatalog.defaultEnabled(), cfg.targets);
		assertEquals(0.10, cfg.minDurabilityPercent, 1e-9);
		assertEquals(CraftBotConfig.STRATEGY_SURFACE, cfg.exploreStrategy);
		assertTrue(cfg.allowBridge);
		assertTrue(cfg.allowPillar);
		assertTrue(cfg.collectDrops);
		assertTrue(cfg.autoExplore);
		assertTrue(cfg.autoFight);
		assertEquals(CraftBotConfig.DAMAGE_ACTION_CONTINUE, cfg.damageAction);
		assertEquals(CraftBotConfig.DEFAULT_FIGHT_RANGE, cfg.fightRange);
		assertEquals(CraftBotConfig.DEFAULT_MIN_HEALTH_PERCENT, cfg.minHealthPercent, 1e-9);
		assertTrue(cfg.autoRespawn);
		assertTrue(cfg.autoPortal);
		assertTrue(cfg.autoEat);
		assertEquals(CraftBotConfig.DEFAULT_EAT_THRESHOLD, cfg.eatThreshold);
	}

	@Test
	void roundTripThroughJson() {
		CraftBotConfig cfg = new CraftBotConfig();
		cfg.targets = new LinkedHashSet<>(List.of("diamond", "iron"));
		cfg.minDurabilityPercent = 0.25;
		cfg.collectDrops = false;
		cfg.autoExplore = false;
		cfg.exploreStrategy = CraftBotConfig.STRATEGY_TUNNEL;
		cfg.maxExploreDistance = 1024;
		cfg.allowBridge = false;
		cfg.allowPillar = false;
		cfg.scanTimeBudgetMs = 7;
		cfg.autoFight = false;
		cfg.damageAction = CraftBotConfig.DAMAGE_ACTION_STOP;
		cfg.fightRange = 16;
		cfg.minHealthPercent = 0.45;
		cfg.autoRespawn = false;
		cfg.autoPortal = false;
		cfg.autoEat = false;
		cfg.eatThreshold = 8;

		CraftBotConfig back = CraftBotConfig.fromJson(cfg.toJson());

		assertEquals(cfg.targets, back.targets);
		assertEquals(cfg.minDurabilityPercent, back.minDurabilityPercent, 1e-9);
		assertEquals(cfg.collectDrops, back.collectDrops);
		assertEquals(cfg.autoExplore, back.autoExplore);
		assertEquals(cfg.exploreStrategy, back.exploreStrategy);
		assertEquals(cfg.maxExploreDistance, back.maxExploreDistance);
		assertEquals(cfg.allowBridge, back.allowBridge);
		assertEquals(cfg.allowPillar, back.allowPillar);
		assertEquals(cfg.scanTimeBudgetMs, back.scanTimeBudgetMs);
		assertEquals(cfg.autoFight, back.autoFight);
		assertEquals(cfg.damageAction, back.damageAction);
		assertEquals(cfg.fightRange, back.fightRange);
		assertEquals(cfg.minHealthPercent, back.minHealthPercent, 1e-9);
		assertEquals(cfg.autoRespawn, back.autoRespawn);
		assertEquals(cfg.autoPortal, back.autoPortal);
		assertEquals(cfg.autoEat, back.autoEat);
		assertEquals(cfg.eatThreshold, back.eatThreshold);
	}

	@Test
	void eatSettingsAreClampedAndDefaulted() {
		CraftBotConfig high = CraftBotConfig.fromJson(json("{\"eatThreshold\": 99}"));
		assertEquals(CraftBotConfig.MAX_EAT_THRESHOLD, high.eatThreshold);
		CraftBotConfig low = CraftBotConfig.fromJson(json("{\"eatThreshold\": 0}"));
		assertEquals(CraftBotConfig.MIN_EAT_THRESHOLD, low.eatThreshold);
		CraftBotConfig defaults = CraftBotConfig.fromJson(json("{\"autoEat\": \"yes\", \"eatThreshold\": \"often\"}"));
		assertTrue(defaults.autoEat);
		assertEquals(CraftBotConfig.DEFAULT_EAT_THRESHOLD, defaults.eatThreshold);
	}

	@Test
	void combatSettingsAreClampedAndDefaulted() {
		CraftBotConfig high = CraftBotConfig.fromJson(json("{\"fightRange\": 999, \"minHealthPercent\": 5.0}"));
		assertEquals(CraftBotConfig.MAX_FIGHT_RANGE, high.fightRange);
		assertEquals(CraftBotConfig.MAX_MIN_HEALTH_PERCENT, high.minHealthPercent, 1e-9);

		CraftBotConfig low = CraftBotConfig.fromJson(json("{\"fightRange\": 0, \"minHealthPercent\": -1.0}"));
		assertEquals(CraftBotConfig.MIN_FIGHT_RANGE, low.fightRange);
		assertEquals(0.0, low.minHealthPercent, 1e-9);

		CraftBotConfig defaults = CraftBotConfig.fromJson(json("{\"autoFight\": \"yes\", \"fightRange\": \"far\", \"minHealthPercent\": {}}"));
		assertTrue(defaults.autoFight);
		assertEquals(CraftBotConfig.DEFAULT_FIGHT_RANGE, defaults.fightRange);
		assertEquals(CraftBotConfig.DEFAULT_MIN_HEALTH_PERCENT, defaults.minHealthPercent, 1e-9);
	}

	@Test
	void damageActionDefaultsToContinueAndFallsBackToValidValues() {
		// 旧配置里没有 damageAction 键：默认受伤后继续任务；类型不对或未知值也回退到默认
		CraftBotConfig legacy = CraftBotConfig.fromJson(json("{\"scanTimeBudgetMs\": 4}"));
		assertEquals(CraftBotConfig.DAMAGE_ACTION_CONTINUE, legacy.damageAction);
		assertEquals(CraftBotConfig.DAMAGE_ACTION_CONTINUE,
				CraftBotConfig.fromJson(json("{\"damageAction\": \"banana\"}")).damageAction);
		assertEquals(CraftBotConfig.DAMAGE_ACTION_CONTINUE,
				CraftBotConfig.fromJson(json("{\"damageAction\": true}")).damageAction);
		CraftBotConfig stop = CraftBotConfig.fromJson(json("{\"damageAction\": \"stop\"}"));
		assertEquals(CraftBotConfig.DAMAGE_ACTION_STOP, stop.damageAction);
		assertEquals(CraftBotConfig.DAMAGE_ACTION_STOP, stop.copy().damageAction);
		assertEquals(CraftBotConfig.DAMAGE_ACTION_STOP, stop.toJson().get("damageAction").getAsString());
	}

	@Test
	void autoRespawnDefaultsOnAndCopiesIndependently() {
		// 旧配置里没有 autoRespawn 键：默认开启；类型不对也回退到默认值
		CraftBotConfig legacy = CraftBotConfig.fromJson(json("{\"scanTimeBudgetMs\": 4}"));
		assertTrue(legacy.autoRespawn);
		assertTrue(CraftBotConfig.fromJson(json("{\"autoRespawn\": \"yes\"}")).autoRespawn);
		CraftBotConfig off = CraftBotConfig.fromJson(json("{\"autoRespawn\": false}"));
		assertFalse(off.autoRespawn);
		assertFalse(off.copy().autoRespawn);
		assertFalse(off.toJson().get("autoRespawn").getAsBoolean());
	}

	@Test
	void autoPortalDefaultsOnAndCopiesIndependently() {
		// 旧配置里没有 autoPortal 键：默认开启；类型不对也回退到默认值
		CraftBotConfig legacy = CraftBotConfig.fromJson(json("{\"scanTimeBudgetMs\": 4}"));
		assertTrue(legacy.autoPortal);
		assertTrue(CraftBotConfig.fromJson(json("{\"autoPortal\": \"yes\"}")).autoPortal);
		CraftBotConfig off = CraftBotConfig.fromJson(json("{\"autoPortal\": false}"));
		assertFalse(off.autoPortal);
		assertFalse(off.copy().autoPortal);
		assertFalse(off.toJson().get("autoPortal").getAsBoolean());
		off.copy().autoPortal = true;
		assertFalse(off.autoPortal);
	}

	@Test
	void sevenByTwentyFourOptionsDefaultOnAndRoundTrip() {
		// 旧配置没有这两个键：7×24 连续运行相关的选项默认开启（自动重连、到达探索上限后继续探索）
		CraftBotConfig legacy = CraftBotConfig.fromJson(json("{\"scanTimeBudgetMs\": 4}"));
		assertTrue(legacy.autoReconnect);
		assertTrue(legacy.continueAtExploreLimit);
		CraftBotConfig off = CraftBotConfig.fromJson(json("{\"autoReconnect\": false, \"continueAtExploreLimit\": \"no\"}"));
		assertFalse(off.autoReconnect);
		assertTrue(off.continueAtExploreLimit);
		CraftBotConfig back = CraftBotConfig.fromJson(CraftBotConfig.fromJson(json("{\"continueAtExploreLimit\": false}")).toJson());
		assertFalse(back.continueAtExploreLimit);
		assertTrue(back.autoReconnect);
		assertFalse(back.copy().continueAtExploreLimit);
	}

	@Test
	void outOfRangeNumbersAreClamped() {
		CraftBotConfig high = CraftBotConfig.fromJson(json("{\"scanTimeBudgetMs\": 500}"));
		assertEquals(CraftBotConfig.MAX_SCAN_BUDGET_MS, high.scanTimeBudgetMs);

		CraftBotConfig low = CraftBotConfig.fromJson(json("{\"scanTimeBudgetMs\": 0}"));
		assertEquals(CraftBotConfig.MIN_SCAN_BUDGET_MS, low.scanTimeBudgetMs);
	}

	@Test
	void legacyRangeFieldsAreIgnoredGracefully() {
		// 旧版本配置里的 searchRadius / minY / maxY 已移除（扫描范围固定为所有已加载区块、高度不限），读到时直接忽略
		CraftBotConfig cfg = CraftBotConfig.fromJson(json(
				"{\"searchRadius\": 9999, \"minY\": 500, \"maxY\": -100, \"scanTimeBudgetMs\": 5}"));
		assertEquals(5, cfg.scanTimeBudgetMs);
		assertEquals(new CraftBotConfig().normalize().targets, cfg.targets);
		String encoded = cfg.toJson().toString();
		assertFalse(encoded.contains("searchRadius"));
		assertFalse(encoded.contains("minY"));
		assertFalse(encoded.contains("maxY"));
	}

	@Test
	void durabilityAndStrategyFallBackToValidValues() {
		CraftBotConfig tooHigh = CraftBotConfig.fromJson(json("{\"minDurabilityPercent\": 5.0, \"exploreStrategy\": \"banana\"}"));
		assertEquals(CraftBotConfig.MAX_DURABILITY_THRESHOLD, tooHigh.minDurabilityPercent, 1e-9);
		assertEquals(CraftBotConfig.STRATEGY_SURFACE, tooHigh.exploreStrategy);

		CraftBotConfig negative = CraftBotConfig.fromJson(json("{\"minDurabilityPercent\": -1.0, \"exploreStrategy\": \"tunnel\"}"));
		assertEquals(0.0, negative.minDurabilityPercent, 1e-9);
		assertEquals(CraftBotConfig.STRATEGY_TUNNEL, negative.exploreStrategy);
	}

	@Test
	void toolBreakAndToolSwitchDefaultsAndRoundTrip() {
		CraftBotConfig defaults = new CraftBotConfig().normalize();
		assertFalse(defaults.allowToolBreak);
		assertTrue(defaults.toolSwitch);
		assertEquals(defaults.minDurabilityPercent, defaults.effectiveMinDurabilityPercent(), 1e-9);

		CraftBotConfig cfg = CraftBotConfig.fromJson(json("{\"allowToolBreak\": true, \"toolSwitch\": false}"));
		assertTrue(cfg.allowToolBreak);
		assertFalse(cfg.toolSwitch);
		// 允许用坏时耐久停止线不生效：有效阈值为 0，但配置里的数值保留
		assertEquals(0.0, cfg.effectiveMinDurabilityPercent(), 1e-9);
		assertEquals(CraftBotConfig.DEFAULT_DURABILITY_THRESHOLD, cfg.minDurabilityPercent, 1e-9);

		CraftBotConfig back = CraftBotConfig.fromJson(cfg.toJson());
		assertTrue(back.allowToolBreak);
		assertFalse(back.toolSwitch);
		assertTrue(cfg.copy().allowToolBreak);
		assertFalse(cfg.copy().toolSwitch);

		CraftBotConfig wrongType = CraftBotConfig.fromJson(json("{\"allowToolBreak\": \"yes\", \"toolSwitch\": 0}"));
		assertFalse(wrongType.allowToolBreak);
		assertTrue(wrongType.toolSwitch);
	}

	@Test
	void missingOrWrongTypedFieldsUseDefaults() {
		CraftBotConfig cfg = CraftBotConfig.fromJson(json(
				"{\"maxExploreDistance\": 1024, \"collectDrops\": 1, \"minDurabilityPercent\": \"lots\", \"exploreStrategy\": 5}"));
		CraftBotConfig defaults = new CraftBotConfig().normalize();
		assertEquals(1024, cfg.maxExploreDistance);
		assertEquals(defaults.collectDrops, cfg.collectDrops);
		assertEquals(defaults.minDurabilityPercent, cfg.minDurabilityPercent, 1e-9);
		assertEquals(defaults.exploreStrategy, cfg.exploreStrategy);
		assertEquals(defaults.targets, cfg.targets);
		assertEquals(defaults.scanTimeBudgetMs, cfg.scanTimeBudgetMs);
	}

	@Test
	void targetsAreSanitizedIntoCatalogOrder() {
		CraftBotConfig cfg = CraftBotConfig.fromJson(json("{\"targets\": [\"diamond\", \"bogus\", \"DIAMOND\", \" iron \"]}"));
		assertEquals(List.of("iron", "diamond"), List.copyOf(cfg.targets));
	}

	@Test
	void emptyOrAllInvalidTargetsFallBackToDefaults() {
		assertEquals(OreCatalog.defaultEnabled(), CraftBotConfig.fromJson(json("{\"targets\": []}")).targets);
		assertEquals(OreCatalog.defaultEnabled(), CraftBotConfig.fromJson(json("{\"targets\": [\"nope\"]}")).targets);
		assertEquals(OreCatalog.defaultEnabled(), CraftBotConfig.fromJson(json("{\"targets\": \"diamond\"}")).targets);
	}

	@Test
	void copyIsIndependent() {
		CraftBotConfig original = new CraftBotConfig();
		original.targets = new LinkedHashSet<>(List.of("diamond"));
		original.normalize();
		CraftBotConfig copy = original.copy();
		copy.targets.add("iron");
		copy.maxExploreDistance = 1024;
		assertFalse(original.targets.contains("iron"));
		assertEquals(512, original.maxExploreDistance);
		original.targets.remove("diamond");
		assertTrue(copy.targets.contains("diamond"));
		assertTrue(original.targets.isEmpty(), "copy must not share the target set with the original");
	}

	@Test
	void dropSettingsDefaultToOffWithCommonJunkBlacklist() {
		CraftBotConfig cfg = new CraftBotConfig().normalize();
		assertFalse(cfg.autoDrop);
		assertEquals(CraftBotConfig.DROP_MODE_BLACKLIST, cfg.dropMode);
		assertEquals(DropRules.commonJunk(), cfg.dropItems);
		assertTrue(cfg.dropItems.contains("minecraft:cobblestone") && cfg.dropItems.contains("minecraft:dirt"));
		JsonObject json = cfg.toJson();
		assertTrue(json.has("autoDrop") && json.get("autoDrop").getAsBoolean() == false);
		assertEquals(CraftBotConfig.DROP_MODE_BLACKLIST, json.get("dropMode").getAsString());
		assertEquals(DropRules.COMMON_JUNK.size(), json.getAsJsonArray("dropItems").size());
	}

	@Test
	void dropSettingsRoundTripThroughJson() {
		CraftBotConfig cfg = new CraftBotConfig();
		cfg.autoDrop = true;
		cfg.dropMode = CraftBotConfig.DROP_MODE_WHITELIST;
		cfg.dropItems = new LinkedHashSet<>(List.of("minecraft:diamond", "minecraft:dirt"));
		cfg.normalize();

		CraftBotConfig back = CraftBotConfig.fromJson(cfg.toJson());
		assertTrue(back.autoDrop);
		assertEquals(CraftBotConfig.DROP_MODE_WHITELIST, back.dropMode);
		assertEquals(List.of("minecraft:diamond", "minecraft:dirt"), List.copyOf(back.dropItems));
		assertEquals(CraftBotConfig.DROP_MODE_WHITELIST, back.copy().dropMode);
		assertEquals(back.dropItems, back.copy().dropItems);
	}

	@Test
	void dropItemsAreNormalizedAndInvalidModeFallsBack() {
		CraftBotConfig cfg = CraftBotConfig.fromJson(json(
				"{\"dropMode\": \"WHITELIST\", \"dropItems\": [\"Dirt\", \"bogus id!\", \"minecraft:dirt\", \" GOLD_INGOT \"]}"));
		assertEquals(CraftBotConfig.DROP_MODE_BLACKLIST, cfg.dropMode);
		assertEquals(List.of("minecraft:dirt", "minecraft:gold_ingot"), List.copyOf(cfg.dropItems));

		CraftBotConfig whitelist = CraftBotConfig.fromJson(json("{\"dropMode\": \"whitelist\"}"));
		assertEquals(CraftBotConfig.DROP_MODE_WHITELIST, whitelist.dropMode);

		CraftBotConfig defaults = CraftBotConfig.fromJson(json(
				"{\"autoDrop\": \"yes\", \"dropMode\": 5, \"dropItems\": \"minecraft:dirt\"}"));
		assertFalse(defaults.autoDrop);
		assertEquals(CraftBotConfig.DROP_MODE_BLACKLIST, defaults.dropMode);
		assertEquals(DropRules.commonJunk(), defaults.dropItems);
	}

	@Test
	void missingDropItemsKeyUsesDefaultJunkListButExplicitEmptyListIsKept() {
		// 旧版本配置文件里没有 dropItems：补上默认杂物列表
		CraftBotConfig legacy = CraftBotConfig.fromJson(json("{\"scanTimeBudgetMs\": 4}"));
		assertEquals(DropRules.commonJunk(), legacy.dropItems);
		// 用户显式清空列表：保持为空，不强行塞回默认值
		CraftBotConfig cleared = CraftBotConfig.fromJson(json("{\"dropItems\": []}"));
		assertTrue(cleared.dropItems.isEmpty());
	}

	@Test
	void copySharesNoDropItemSet() {
		CraftBotConfig original = new CraftBotConfig();
		original.dropItems = new LinkedHashSet<>(List.of("minecraft:dirt"));
		original.normalize();
		CraftBotConfig copy = original.copy();
		copy.dropItems.add("minecraft:stone");
		assertFalse(original.dropItems.contains("minecraft:stone"));
		assertTrue(copy.dropItems.contains("minecraft:stone"));
	}

	private static JsonObject json(String text) {
		return JsonParser.parseString(text).getAsJsonObject();
	}
}
