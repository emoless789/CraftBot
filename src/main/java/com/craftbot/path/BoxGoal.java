package com.craftbot.path;

/** 目标：玩家脚所在格落入给定长方体（含边界）。用于探索路点等。 */
public record BoxGoal(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) implements Goal {
	private static final float SQRT2_MINUS_1 = 0.41421356f;

	public static BoxGoal around(int centerX, int centerY, int centerZ, int horizontalRadius, int up, int down) {
		return new BoxGoal(centerX - horizontalRadius, centerY - down, centerZ - horizontalRadius,
				centerX + horizontalRadius, centerY + up, centerZ + horizontalRadius);
	}

	@Override
	public boolean isGoal(int px, int py, int pz) {
		return px >= minX && px <= maxX && py >= minY && py <= maxY && pz >= minZ && pz <= maxZ;
	}

	@Override
	public float heuristic(int px, int py, int pz) {
		int dx = px < minX ? minX - px : (px > maxX ? px - maxX : 0);
		int dz = pz < minZ ? minZ - pz : (pz > maxZ ? pz - maxZ : 0);
		int min = Math.min(dx, dz);
		int max = Math.max(dx, dz);
		float h = max + SQRT2_MINUS_1 * min;
		if (py < minY) {
			h += minY - py;
		}
		return h;
	}

	@Override
	public float heuristicDown(int px, int py, int pz) {
		return Math.max(0, py - maxY);
	}
}
