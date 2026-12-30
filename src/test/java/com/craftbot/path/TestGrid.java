package com.craftbot.path;

/** 寻路单元测试用的网格搭建助手。 */
final class TestGrid {
	static final float STONE = 7.5f;
	static final float DEEPSLATE = 15f;
	static final float OBSIDIAN = 200f;
	static final int STONE_FLAGS = CellFlags.SUPPORT | CellFlags.BREAKABLE | CellFlags.ATTACH;
	static final int LAVA_FLAGS = CellFlags.FLUID | CellFlags.LAVA | CellFlags.HAZARD;
	/** 岩浆块：实心危险方块（带 ATTACH），不能直接踩，但可以在上面放方块盖住再站上去。 */
	static final int MAGMA_FLAGS = CellFlags.HAZARD | CellFlags.ATTACH;
	static final int WATER_FLAGS = CellFlags.FLUID;
	static final int SAND_FLAGS = CellFlags.SUPPORT | CellFlags.BREAKABLE | CellFlags.GRAVITY | CellFlags.ATTACH;
	static final int BEDROCK_FLAGS = CellFlags.SUPPORT | CellFlags.ATTACH;
	/** 空气：可通行且完全无碰撞。 */
	static final int AIR_FLAGS = CellFlags.PASSABLE | CellFlags.OPEN;
	/** 贴在水面/地面的低矮方块（雪层、地毯、睡莲、下半砖）：可通行但身体不能占据。 */
	static final int LOW_FLAGS = CellFlags.PASSABLE;

	final Grid grid;
	final int sizeX;
	final int sizeY;
	final int sizeZ;

	TestGrid(int minX, int minY, int minZ, int sizeX, int sizeY, int sizeZ) {
		this.grid = new Grid(minX, minY, minZ, sizeX, sizeY, sizeZ);
		this.sizeX = sizeX;
		this.sizeY = sizeY;
		this.sizeZ = sizeZ;
		fill(AIR_FLAGS, 0f);
	}

	void fill(int flags, float ticks) {
		for (int x = grid.minX(); x <= grid.maxX(); x++) {
			for (int y = grid.minY(); y <= grid.maxY(); y++) {
				for (int z = grid.minZ(); z <= grid.maxZ(); z++) {
					grid.set(x, y, z, flags, ticks);
				}
			}
		}
	}

	void set(int x, int y, int z, int flags, float ticks) {
		grid.set(x, y, z, flags, ticks);
	}

	void set(int x, int y, int z, int flags) {
		grid.set(x, y, z, flags, 0f);
	}

	void fillLayer(int y, int flags, float ticks) {
		for (int x = grid.minX(); x <= grid.maxX(); x++) {
			for (int z = grid.minZ(); z <= grid.maxZ(); z++) {
				grid.set(x, y, z, flags, ticks);
			}
		}
	}
}
