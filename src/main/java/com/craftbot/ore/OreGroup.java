package com.craftbot.ore;

import java.util.Set;

import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.block.Block;

/**
 * 一个可扫描的矿石分组。
 * 要么按方块 tag 匹配（{@code tag != null}，能兼容挂同样 tag 的其他模组矿石），
 * 要么按具体方块 id 匹配（{@code blockId != null}，用于没有 tag 的远古残骸/下界石英）。
 * {@code dimensions} 是这种矿石会生成的维度：机器人在某个维度挖不到它时据此决定要不要走传送门去另一个维度。
 */
public record OreGroup(String id, String displayName, TagKey<Block> tag, Identifier blockId,
		Set<OreDimension> dimensions) {
	public OreGroup {
		if ((tag == null) == (blockId == null)) {
			throw new IllegalArgumentException("exactly one of tag/blockId must be set for ore group " + id);
		}
		if (dimensions == null || dimensions.isEmpty()) {
			throw new IllegalArgumentException("at least one generation dimension is required for ore group " + id);
		}
		dimensions = Set.copyOf(dimensions);
	}
}
