package com.craftbot.path;

import java.util.ArrayList;
import java.util.List;

/**
 * 目标：走到任意一格指定的传送门方块格（玩家脚所在格 = 传送门方块所在格，脚下是黑曜石框底）。
 * 站在其中一格里不动，服务器在约 4 秒后把玩家传送走（见 BotController 的 PORTAL 状态）。
 * <p>
 * 一个传送门底排通常有 2～3 格都能站进去：只盯最近的那一格时，那一格在网格里不可达（门口有坑/台阶、
 * 或只是这一侧被挡住）就会把整个传送门判死。这里支持多格目标：寻路器会走到代价最小、真正可达的那一格，
 * 启发值取到所有目标格的最小值（仍然可采纳）。
 */
public final class PortalGoal implements Goal {
	private static final float SQRT2_MINUS_1 = 0.41421356f;

	private final List<BlockCoord> cells;

	public PortalGoal(int x, int y, int z) {
		this(List.of(new BlockCoord(x, y, z)));
	}

	public PortalGoal(List<BlockCoord> cells) {
		if (cells == null || cells.isEmpty()) {
			throw new IllegalArgumentException("PortalGoal needs at least one cell");
		}
		this.cells = List.copyOf(new ArrayList<>(cells));
	}

	/** 目标格（至少一格）。 */
	public List<BlockCoord> cells() {
		return cells;
	}

	@Override
	public boolean isGoal(int px, int py, int pz) {
		for (BlockCoord c : cells) {
			if (c.x() == px && c.y() == py && c.z() == pz) {
				return true;
			}
		}
		return false;
	}

	@Override
	public float heuristic(int px, int py, int pz) {
		float best = Float.MAX_VALUE;
		for (BlockCoord c : cells) {
			int dx = Math.abs(px - c.x());
			int dz = Math.abs(pz - c.z());
			int min = Math.min(dx, dz);
			int max = Math.max(dx, dz);
			float h = max + SQRT2_MINUS_1 * min;
			if (c.y() > py) {
				h += c.y() - py;
			}
			if (h < best) {
				best = h;
			}
		}
		return best;
	}

	@Override
	public float heuristicDown(int px, int py, int pz) {
		int highest = Integer.MIN_VALUE;
		for (BlockCoord c : cells) {
			if (c.y() > highest) {
				highest = c.y();
			}
		}
		return Math.max(0, py - highest);
	}
}
