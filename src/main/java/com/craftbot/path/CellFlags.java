package com.craftbot.path;

/**
 * 寻路快照中每个格子的分类位。由客户端的区块快照器计算，寻路器只读这些位。
 * 约定：
 * <ul>
 *   <li>PASSABLE 与 SUPPORT 互斥；流体、危险方块、不可破坏方块都不是 PASSABLE。</li>
 *   <li>BREAKABLE 表示可以挖开（成本见 {@link Grid#breakTicks}），且不是流体/危险方块。</li>
 *   <li>OPEN 是 PASSABLE 的子集：完全无碰撞的格子（空气、草等），人和漂浮的玩家身体都能占据。</li>
 * </ul>
 */
public final class CellFlags {
	/**
	 * 可以走过/占据：空气、草、火把等无碰撞且非流体的方块，以及碰撞最高点 ≤ 0.6 的低矮方块
	 * （雪层 1–4 层、地毯、睡莲、下半砖——走路会自动跨过去）。
	 */
	public static final int PASSABLE = 1;
	/** 水或岩浆。 */
	public static final int FLUID = 1 << 1;
	/** 岩浆专用标记（FLUID 的子集），用于“不要站在岩浆旁边”。 */
	public static final int LAVA = 1 << 2;
	/**
	 * 接触/占据会受伤：火、岩浆块、仙人掌、甜浆果丛、营火、细雪等。既不可通行也不可挖。
	 * 实心的危险方块（岩浆块等）同时带 ATTACH：可以在它上面放方块盖住再踩上去。
	 */
	public static final int HAZARD = 1 << 3;
	/** 有碰撞体积，可以站在上面。 */
	public static final int SUPPORT = 1 << 4;
	/** 可以用背包里的工具挖开（不是容器/基岩/刷怪笼等）。 */
	public static final int BREAKABLE = 1 << 5;
	/** 重力方块（沙、沙砾等），挖它下面的方块前要小心它掉下来。 */
	public static final int GRAVITY = 1 << 6;
	/** 完整不透明方块（isSolidRender），适合作为放置方块的附着面。 */
	public static final int ATTACH = 1 << 7;
	/**
	 * 完全无碰撞（碰撞体积为空）：空气、草、火把、花、藤蔓等。与 PASSABLE 一起设置。
	 * 低矮方块（雪层、地毯、睡莲、下半砖）只有 PASSABLE 没有 OPEN：走路能跨过去，
	 * 但它们贴着水面时相当于盖在水上的“盖子”，漂浮的玩家身体进不去，不能当成开阔水面。
	 */
	public static final int OPEN = 1 << 8;
	/** 越界/未知区块：当作不可破坏的实心墙。 */
	public static final int OPAQUE = SUPPORT | ATTACH;

	private CellFlags() {
	}

	/** 可以站在上面的地板：有碰撞、且不是流体/危险方块。 */
	public static boolean isSafeFloor(int flags) {
		return (flags & SUPPORT) != 0 && (flags & (HAZARD | FLUID)) == 0;
	}

	/** 水（不含岩浆/危险流体）：可以游泳。 */
	public static boolean isWater(int flags) {
		return (flags & FLUID) != 0 && (flags & (LAVA | HAZARD)) == 0;
	}

	/** 岩浆（含流动岩浆）。 */
	public static boolean isLava(int flags) {
		return (flags & LAVA) != 0;
	}

	/**
	 * 可以被方块盖住的实心危险方块（岩浆块）：本身有完整碰撞、可以当附着面，
	 * 在它上面放一个方块再站上去就不受伤了。
	 */
	public static boolean isCoverableHazard(int flags) {
		return (flags & HAZARD) != 0 && (flags & FLUID) == 0 && (flags & ATTACH) != 0;
	}
}
