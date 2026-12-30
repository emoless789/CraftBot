package com.craftbot.ore;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 26.3 原版矿石目录。8 种带 tag 的矿用 {@code #minecraft:<x>_ores}，
 * 下界石英和远古残骸原版没有独立 tag，直接按方块 id 匹配。
 */
public final class OreCatalog {
	public static final List<OreGroup> GROUPS;
	private static final Map<String, OreGroup> BY_ID;

	private static final Set<OreDimension> OVERWORLD_ONLY = Set.of(OreDimension.OVERWORLD);
	private static final Set<OreDimension> NETHER_ONLY = Set.of(OreDimension.NETHER);
	/** 金矿 tag（#minecraft:gold_ores）包含主世界金矿和下界金矿：两界都会生成。 */
	private static final Set<OreDimension> BOTH_DIMENSIONS = Set.of(OreDimension.OVERWORLD, OreDimension.NETHER);

	static {
		List<OreGroup> groups = new ArrayList<>();
		groups.add(tagged("coal", "Coal", OVERWORLD_ONLY));
		groups.add(tagged("iron", "Iron", OVERWORLD_ONLY));
		groups.add(tagged("copper", "Copper", OVERWORLD_ONLY));
		groups.add(tagged("gold", "Gold", BOTH_DIMENSIONS));
		groups.add(tagged("redstone", "Redstone", OVERWORLD_ONLY));
		groups.add(tagged("lapis", "Lapis Lazuli", OVERWORLD_ONLY));
		groups.add(tagged("diamond", "Diamond", OVERWORLD_ONLY));
		groups.add(tagged("emerald", "Emerald", OVERWORLD_ONLY));
		groups.add(byBlock("quartz", "Nether Quartz", "nether_quartz_ore", NETHER_ONLY));
		groups.add(byBlock("ancient_debris", "Ancient Debris", "ancient_debris", NETHER_ONLY));
		GROUPS = List.copyOf(groups);

		Map<String, OreGroup> byId = new LinkedHashMap<>();
		for (OreGroup group : GROUPS) {
			byId.put(group.id(), group);
		}
		BY_ID = Collections.unmodifiableMap(byId);
	}

	private OreCatalog() {
	}

	private static OreGroup tagged(String id, String displayName, Set<OreDimension> dimensions) {
		TagKey<Block> tag = TagKey.create(Registries.BLOCK, Identifier.withDefaultNamespace(id + "_ores"));
		return new OreGroup(id, displayName, tag, null, dimensions);
	}

	private static OreGroup byBlock(String id, String displayName, String blockPath, Set<OreDimension> dimensions) {
		return new OreGroup(id, displayName, null, Identifier.withDefaultNamespace(blockPath), dimensions);
	}

	public static Optional<OreGroup> byId(String id) {
		return Optional.ofNullable(BY_ID.get(id));
	}

	/** 目录中全部矿石分组 id，按固定顺序。 */
	public static List<String> ids() {
		List<String> ids = new ArrayList<>(GROUPS.size());
		for (OreGroup group : GROUPS) {
			ids.add(group.id());
		}
		return ids;
	}

	/** 默认启用的矿石：全部。 */
	public static Set<String> defaultEnabled() {
		return new LinkedHashSet<>(ids());
	}

	/**
	 * 规整用户输入的矿石 id：去空白、转小写、去重、丢弃不认识的，并按目录顺序排列。
	 */
	public static Set<String> sanitize(Collection<String> raw) {
		Set<String> requested = new LinkedHashSet<>();
		if (raw != null) {
			for (String entry : raw) {
				if (entry != null) {
					requested.add(entry.trim().toLowerCase(Locale.ROOT));
				}
			}
		}
		Set<String> result = new LinkedHashSet<>();
		for (OreGroup group : GROUPS) {
			if (requested.contains(group.id())) {
				result.add(group.id());
			}
		}
		return result;
	}

	public static String displayName(String groupId) {
		OreGroup group = BY_ID.get(groupId);
		return group != null ? group.displayName() : groupId;
	}

	/**
	 * 为启用的矿石分组构建匹配器。注册表里找不到的方块 id（例如被其他模组移除）会被跳过。
	 */
	public static GroupMatcher matcher(Set<String> enabledIds) {
		List<String> ids = new ArrayList<>();
		List<Predicate<BlockState>> predicates = new ArrayList<>();
		for (String id : sanitize(enabledIds)) {
			OreGroup group = BY_ID.get(id);
			if (group.tag() != null) {
				TagKey<Block> tag = group.tag();
				ids.add(id);
				predicates.add(state -> state.is(tag));
			} else {
				Optional<Block> block = BuiltInRegistries.BLOCK.getOptional(group.blockId());
				if (block.isPresent()) {
					Block target = block.get();
					ids.add(id);
					predicates.add(state -> state.is(target));
				}
			}
		}
		String[] idArray = ids.toArray(new String[0]);
		@SuppressWarnings("unchecked")
		Predicate<BlockState>[] predicateArray = predicates.toArray(new Predicate[0]);
		if (idArray.length == 0) {
			return state -> null;
		}
		return state -> {
			for (int i = 0; i < predicateArray.length; i++) {
				if (predicateArray[i].test(state)) {
					return idArray[i];
				}
			}
			return null;
		};
	}

	@FunctionalInterface
	public interface GroupMatcher {
		/** 返回匹配到的矿石分组 id；不是目标矿石时返回 {@code null}。 */
		String matchGroup(BlockState state);

		default boolean matches(BlockState state) {
			return matchGroup(state) != null;
		}
	}
}
