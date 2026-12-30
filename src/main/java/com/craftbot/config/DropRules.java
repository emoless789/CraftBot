package com.craftbot.config;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 背包自动清理规则（纯 Java，不依赖任何游戏类，方便单元测试，也能被 Web UI 服务端复用）。
 * <ul>
 * <li>黑名单（{@link CraftBotConfig#DROP_MODE_BLACKLIST}）：扔掉列表里的物品种类，其余保留；</li>
 * <li>白名单（{@link CraftBotConfig#DROP_MODE_WHITELIST}）：只保留列表里的物品种类，其余都扔；</li>
 * <li>有耐久的物品（工具、武器、护甲等）无论哪种模式都永不丢弃。</li>
 * </ul>
 * 物品 id 一律规整成 {@code namespace:path} 小写形式（省略命名空间时默认 {@code minecraft:}）。
 */
public final class DropRules {
	/** 列表最多保留多少种物品 id。 */
	public static final int MAX_ITEMS = 512;
	private static final Pattern VALID_ID = Pattern.compile("[a-z0-9_.-]+:[a-z0-9_./-]+");

	/**
	 * 常见杂物（挖矿时最容易塞满背包的方块）：既是新配置的默认丢弃列表（黑名单模式），
	 * 也是 Web UI“Add common junk”按钮一键加入的列表。
	 */
	public static final List<String> COMMON_JUNK = List.of(
			"minecraft:cobblestone",
			"minecraft:cobbled_deepslate",
			"minecraft:deepslate",
			"minecraft:stone",
			"minecraft:dirt",
			"minecraft:coarse_dirt",
			"minecraft:gravel",
			"minecraft:sand",
			"minecraft:red_sand",
			"minecraft:andesite",
			"minecraft:diorite",
			"minecraft:granite",
			"minecraft:tuff",
			"minecraft:calcite",
			"minecraft:netherrack",
			"minecraft:basalt",
			"minecraft:blackstone");

	private DropRules() {
	}

	/** 一份新的默认杂物列表（可修改的有序集合，供配置默认值和测试使用）。 */
	public static Set<String> commonJunk() {
		return new LinkedHashSet<>(COMMON_JUNK);
	}

	/**
	 * 把用户输入（或配置文件里的字符串）规整成物品 id：去空白、转小写、缺省补 {@code minecraft:}；
	 * 格式不合法（空串、非法字符、多个冒号等）返回 null。
	 */
	public static String normalizeItemId(String raw) {
		if (raw == null) {
			return null;
		}
		String id = raw.trim().toLowerCase(Locale.ROOT);
		if (id.isEmpty()) {
			return null;
		}
		if (id.indexOf(':') < 0) {
			id = "minecraft:" + id;
		}
		return VALID_ID.matcher(id).matches() ? id : null;
	}

	/** 逐个规整并去重（保持顺序），丢弃格式不合法的项；超过 {@link #MAX_ITEMS} 的部分忽略。 */
	public static Set<String> sanitize(Collection<String> raw) {
		Set<String> result = new LinkedHashSet<>();
		if (raw == null) {
			return result;
		}
		for (String entry : raw) {
			if (result.size() >= MAX_ITEMS) {
				break;
			}
			String id = normalizeItemId(entry);
			if (id != null) {
				result.add(id);
			}
		}
		return result;
	}

	public static boolean isWhitelist(CraftBotConfig cfg) {
		return CraftBotConfig.DROP_MODE_WHITELIST.equals(cfg.dropMode);
	}

	/**
	 * 按当前规则判断某种物品是否应该被扔掉。
	 *
	 * @param itemId     物品 id（可以是未规整的字符串）
	 * @param damageable 该物品是否有耐久（工具/武器/护甲）：有耐久则永远不扔
	 */
	public static boolean shouldDrop(String itemId, boolean damageable, CraftBotConfig cfg) {
		if (damageable || itemId == null || cfg == null || cfg.dropItems == null) {
			return false;
		}
		String id = normalizeItemId(itemId);
		if (id == null) {
			return false;
		}
		boolean listed = cfg.dropItems.contains(id);
		return isWhitelist(cfg) ? !listed : listed;
	}
}
