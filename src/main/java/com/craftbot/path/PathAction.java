package com.craftbot.path;

import java.util.List;

/**
 * 寻路结果里的一步动作：从 from 到 to，可能先要挖掉 digs 里的方块，
 * 对 PILLAR_UP / BRIDGE 还需要在 toPlace 放一个方块（对着 placeAgainst 的相邻面）。
 */
public record PathAction(MoveType type, BlockCoord from, BlockCoord to, List<BlockCoord> digs,
		BlockCoord toPlace, BlockCoord placeAgainst) {
	public PathAction {
		digs = List.copyOf(digs);
	}

	public boolean needsPlacement() {
		return toPlace != null;
	}
}
