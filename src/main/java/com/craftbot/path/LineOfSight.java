package com.craftbot.path;

/**
 * 视线检查（纯逻辑，只读 {@link Grid} 的 {@link CellFlags#OPEN} 标记）：
 * 站在某格的玩家能不能不被别的方块挡住、直接看到目标方块。
 * 寻路器用它筛掉“隔着方块挖矿”的站位：目标矿石只能从眼睛看得见它的地方挖。
 */
public final class LineOfSight {
	/** 站立时眼睛离脚底的高度（格）。 */
	public static final double EYE_HEIGHT = 1.62;
	/** 采样点从方块表面往里缩一点，保证射线真正进入目标方块内部，而不是擦着表面打空。 */
	private static final double INSET = 0.02;
	private static final double INF = Double.POSITIVE_INFINITY;
	/** 射线经过的格子数上限（防死循环；正常视线最多经过 3~4 格）。 */
	private static final int MAX_STEPS = 64;

	private LineOfSight() {
	}

	/**
	 * 站在 (sx,sy,sz)（脚所在格）的玩家能否直接看到 (tx,ty,tz) 的方块：
	 * 从眼睛朝目标方块的采样点逐一打射线，只要有一条在碰到别的方块之前先进入目标方块，就算看得见。
	 */
	public static boolean canSee(Grid grid, int sx, int sy, int sz, int tx, int ty, int tz) {
		double ex = sx + 0.5;
		double ey = sy + EYE_HEIGHT;
		double ez = sz + 0.5;
		for (double[] sample : samples(tx, ty, tz)) {
			if (raySees(grid, ex, ey, ez, sample[0], sample[1], sample[2], sx, sy, sz, tx, ty, tz)) {
				return true;
			}
		}
		return false;
	}

	/**
	 * 目标方块里用来做视线检测的采样点（绝对坐标，顺序：方块中心、6 个面中心、12 条棱的中点，都从表面往里缩一点）。
	 * 客户端真实的射线检测和寻路快照上的视线判断共用同一组点，避免两边判断不一致。
	 */
	public static double[][] samples(int tx, int ty, int tz) {
		double cx = tx + 0.5;
		double cy = ty + 0.5;
		double cz = tz + 0.5;
		double h = 0.5 - INSET;
		double[][] points = new double[19][];
		int i = 0;
		points[i++] = new double[] {cx, cy, cz};
		for (int axis = 0; axis < 3; axis++) {
			for (int sign = -1; sign <= 1; sign += 2) {
				double[] p = {cx, cy, cz};
				p[axis] += sign * h;
				points[i++] = p;
			}
		}
		for (int a = 0; a < 3; a++) {
			for (int b = a + 1; b < 3; b++) {
				for (int sa = -1; sa <= 1; sa += 2) {
					for (int sb = -1; sb <= 1; sb += 2) {
						double[] p = {cx, cy, cz};
						p[a] += sa * h;
						p[b] += sb * h;
						points[i++] = p;
					}
				}
			}
		}
		return points;
	}

	/** 三维体素遍历（Amanatides-Woo）：从眼睛走到采样点，先进入目标格返回 true；先碰到别的实心格返回 false。 */
	private static boolean raySees(Grid grid, double ox, double oy, double oz, double px, double py, double pz,
			int sx, int sy, int sz, int tx, int ty, int tz) {
		double dx = px - ox;
		double dy = py - oy;
		double dz = pz - oz;
		int cx = (int) Math.floor(ox);
		int cy = (int) Math.floor(oy);
		int cz = (int) Math.floor(oz);
		int stepX = dx > 0 ? 1 : dx < 0 ? -1 : 0;
		int stepY = dy > 0 ? 1 : dy < 0 ? -1 : 0;
		int stepZ = dz > 0 ? 1 : dz < 0 ? -1 : 0;
		double tMaxX = firstCrossing(ox, cx, stepX, dx);
		double tMaxY = firstCrossing(oy, cy, stepY, dy);
		double tMaxZ = firstCrossing(oz, cz, stepZ, dz);
		double tDeltaX = stepX == 0 ? INF : 1.0 / Math.abs(dx);
		double tDeltaY = stepY == 0 ? INF : 1.0 / Math.abs(dy);
		double tDeltaZ = stepZ == 0 ? INF : 1.0 / Math.abs(dz);
		for (int guard = 0; guard < MAX_STEPS; guard++) {
			if (cx == tx && cy == ty && cz == tz) {
				return true;
			}
			if (!transparent(grid, cx, cy, cz, sx, sy, sz)) {
				return false;
			}
			if (tMaxX <= tMaxY && tMaxX <= tMaxZ) {
				cx += stepX;
				tMaxX += tDeltaX;
			} else if (tMaxY <= tMaxZ) {
				cy += stepY;
				tMaxY += tDeltaY;
			} else {
				cz += stepZ;
				tMaxZ += tDeltaZ;
			}
		}
		return false;
	}

	/** 沿某条轴从 o（所在格 c）出发，走到下一个格子边界的参数 t；不动返回正无穷。 */
	private static double firstCrossing(double o, int c, int step, double d) {
		if (step == 0) {
			return INF;
		}
		double boundary = step > 0 ? c + 1 : c;
		return (boundary - o) / d;
	}

	/**
	 * 玩家自己身体占的两格算透明（站定时那里一定是空的）；其他格子只有完全无碰撞（OPEN）才透光。
	 * 水也透光：客户端的射线检测不把流体当方块（Fluid.NONE），隔着水照样能看见并挖到矿石；岩浆不透光（当作挡住，不隔着岩浆挖）。
	 */
	private static boolean transparent(Grid grid, int x, int y, int z, int sx, int sy, int sz) {
		if (x == sx && z == sz && (y == sy || y == sy + 1)) {
			return true;
		}
		int flags = grid.flags(x, y, z);
		return (flags & CellFlags.OPEN) != 0 || CellFlags.isWater(flags);
	}
}
