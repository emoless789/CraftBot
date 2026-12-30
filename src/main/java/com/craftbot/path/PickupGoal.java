package com.craftbot.path;

/**
 * 拾取目标：走到能把掉落物吸进背包的站位（玩家脚所在格）。
 * <p>
 * 原版 {@code Player.tick()} 用玩家碰撞箱向外膨胀 (1.0, 0.5, 1.0) 检测周围实体，与掉落物碰撞箱相交即拾取。
 * 玩家站在格子正中时碰撞箱为 [x+0.2, x+0.8] × [y, y+1.8] × [z+0.2, z+0.8]（宽 0.6、高 1.8），
 * 掉落物碰撞箱是以 (itemX, itemY, itemZ) 为底部中心的 0.25×0.25×0.25 立方体，由此得到：
 * <ul>
 *   <li>水平：玩家中心与掉落物中心距离 ≤ 0.3 + 1.0 + 0.125 = 1.425 格；</li>
 *   <li>垂直：掉落物底部在脚上方 ≤ 1.8 + 0.5 = 2.3 格、在脚下方 ≤ 0.5 + 0.25 = 0.75 格。</li>
 * </ul>
 * 例如斜对角（水平距离 √2 ≈ 1.414）站在矿石旁边时已经在水平边缘；矿石在脚下方一格时掉落物落在更低一层，
 * 原地吸不到，需要走到矿石那一层（或相邻能吸到的格子）才捡得起来。
 */
public record PickupGoal(double itemX, double itemY, double itemZ) implements Goal {
	public static final double PLAYER_HALF_WIDTH = 0.3;
	public static final double PLAYER_HEIGHT = 1.8;
	/** 拾取检测时玩家碰撞箱的水平/垂直膨胀量（与 {@code Player.tick()} 一致）。 */
	public static final double PICKUP_INFLATE_XZ = 1.0;
	public static final double PICKUP_INFLATE_Y = 0.5;
	/** 掉落物碰撞箱（EntityType.ITEM 的尺寸 0.25×0.25）。 */
	public static final double ITEM_HALF_WIDTH = 0.125;
	public static final double ITEM_HEIGHT = 0.25;

	/** 玩家中心与掉落物中心的最大水平距离：0.3 + 1.0 + 0.125。 */
	public static final double MAX_HORIZONTAL_OFFSET = PLAYER_HALF_WIDTH + PICKUP_INFLATE_XZ + ITEM_HALF_WIDTH;
	/** 掉落物底部最多可以比脚低多少：0.5 + 0.25。 */
	public static final double MAX_BELOW_FEET = PICKUP_INFLATE_Y + ITEM_HEIGHT;
	/** 掉落物底部最多可以比脚高多少：1.8 + 0.5。 */
	public static final double MAX_ABOVE_FEET = PLAYER_HEIGHT + PICKUP_INFLATE_Y;

	private static final float SQRT2_MINUS_1 = 0.41421356f;
	private static final double EPS = 1e-9;

	@Override
	public boolean isGoal(int px, int py, int pz) {
		return Math.abs(itemX - (px + 0.5)) <= MAX_HORIZONTAL_OFFSET + EPS
				&& Math.abs(itemZ - (pz + 0.5)) <= MAX_HORIZONTAL_OFFSET + EPS
				&& itemY >= py - MAX_BELOW_FEET - EPS
				&& itemY <= py + MAX_ABOVE_FEET + EPS;
	}

	/** 能拾取到掉落物的脚格 x 最小值（玩家站在格子正中）。 */
	public int minCellX() {
		return (int) Math.ceil(itemX - MAX_HORIZONTAL_OFFSET - 0.5 - EPS);
	}

	public int maxCellX() {
		return (int) Math.floor(itemX + MAX_HORIZONTAL_OFFSET - 0.5 + EPS);
	}

	public int minCellZ() {
		return (int) Math.ceil(itemZ - MAX_HORIZONTAL_OFFSET - 0.5 - EPS);
	}

	public int maxCellZ() {
		return (int) Math.floor(itemZ + MAX_HORIZONTAL_OFFSET - 0.5 + EPS);
	}

	public int minCellY() {
		return (int) Math.ceil(itemY - MAX_ABOVE_FEET - EPS);
	}

	public int maxCellY() {
		return (int) Math.floor(itemY + MAX_BELOW_FEET + EPS);
	}

	@Override
	public float heuristic(int px, int py, int pz) {
		int dx = px < minCellX() ? minCellX() - px : (px > maxCellX() ? px - maxCellX() : 0);
		int dz = pz < minCellZ() ? minCellZ() - pz : (pz > maxCellZ() ? pz - maxCellZ() : 0);
		int min = Math.min(dx, dz);
		int max = Math.max(dx, dz);
		float h = max + SQRT2_MINUS_1 * min;
		if (py < minCellY()) {
			h += minCellY() - py;
		}
		return h;
	}

	@Override
	public float heuristicDown(int px, int py, int pz) {
		return Math.max(0, py - maxCellY());
	}
}
