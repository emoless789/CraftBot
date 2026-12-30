package com.craftbot.path;

/**
 * 目标：走到某个能直接看到并挖到目标方块的位置（水平切比雪夫距离 ≤ 1，且方块在脚的上一层到下两层之间）。
 * 除了距离，还要求站在这里时眼睛和目标方块之间没有别的实心方块挡着（见 {@link LineOfSight}）——
 * 隔着方块挖矿（穿过墙/角柱硬挖）是不允许的，够不着就应该先挖开挡路的方块再站过去。
 */
public record AdjacentGoal(int x, int y, int z) implements Goal {
	private static final float SQRT2_MINUS_1 = 0.41421356f;
	private static final float SQRT2 = 1.41421356f;

	@Override
	public boolean isGoal(int px, int py, int pz) {
		int dx = Math.abs(px - x);
		int dz = Math.abs(pz - z);
		int dy = y - py; // 目标在脚上方为正
		return dx <= 1 && dz <= 1 && dy >= -1 && dy <= 2;
	}

	/** 寻路用：距离合适、并且站在 (px,py,pz) 时能直接看到目标方块，才算到达目标。 */
	@Override
	public boolean isGoal(Grid grid, int px, int py, int pz) {
		return isGoal(px, py, pz) && LineOfSight.canSee(grid, px, py, pz, x, y, z);
	}

	@Override
	public float heuristic(int px, int py, int pz) {
		int dx = Math.abs(px - x);
		int dz = Math.abs(pz - z);
		int min = Math.min(dx, dz);
		int max = Math.max(dx, dz);
		float horizontal = max + SQRT2_MINUS_1 * min;
		float h = Math.max(0f, horizontal - SQRT2);
		int dyUp = y - py;
		if (dyUp > 2) {
			h += dyUp - 2;
		}
		return h;
	}

	@Override
	public float heuristicDown(int px, int py, int pz) {
		// 矿石在脚下方超过 1 格时才需要继续下降
		return Math.max(0, py - y - 1);
	}
}
