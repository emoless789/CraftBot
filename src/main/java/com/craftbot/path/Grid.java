package com.craftbot.path;

/**
 * 寻路用的三维方块网格快照。越界视为不可破坏的实心墙（未知区域不进）。
 * 单边尺寸上限 256（由 {@link Pathfinder} 的键打包方式决定）。
 */
public final class Grid {
	public static final int MAX_SIZE = 256;

	private final int originX;
	private final int originY;
	private final int originZ;
	private final int sizeX;
	private final int sizeY;
	private final int sizeZ;
	private final short[] flags;
	private final float[] breakTicks;

	public Grid(int originX, int originY, int originZ, int sizeX, int sizeY, int sizeZ) {
		if (sizeX <= 0 || sizeY <= 0 || sizeZ <= 0 || sizeX > MAX_SIZE || sizeY > MAX_SIZE || sizeZ > MAX_SIZE) {
			throw new IllegalArgumentException("bad grid size: " + sizeX + "x" + sizeY + "x" + sizeZ);
		}
		this.originX = originX;
		this.originY = originY;
		this.originZ = originZ;
		this.sizeX = sizeX;
		this.sizeY = sizeY;
		this.sizeZ = sizeZ;
		int count = sizeX * sizeY * sizeZ;
		this.flags = new short[count];
		this.breakTicks = new float[count];
		java.util.Arrays.fill(this.flags, (short) CellFlags.OPAQUE);
	}

	public void set(int x, int y, int z, int cellFlags, float ticksToBreak) {
		int idx = index(x, y, z);
		flags[idx] = (short) cellFlags;
		breakTicks[idx] = ticksToBreak;
	}

	public int originX() {
		return originX;
	}

	public int originY() {
		return originY;
	}

	public int originZ() {
		return originZ;
	}

	public int sizeX() {
		return sizeX;
	}

	public int sizeY() {
		return sizeY;
	}

	public int sizeZ() {
		return sizeZ;
	}

	public int minX() {
		return originX;
	}

	public int minY() {
		return originY;
	}

	public int minZ() {
		return originZ;
	}

	public int maxX() {
		return originX + sizeX - 1;
	}

	public int maxY() {
		return originY + sizeY - 1;
	}

	public int maxZ() {
		return originZ + sizeZ - 1;
	}

	public boolean contains(int x, int y, int z) {
		return x >= originX && x < originX + sizeX
				&& y >= originY && y < originY + sizeY
				&& z >= originZ && z < originZ + sizeZ;
	}

	/** 越界返回 OPAQUE。 */
	public int flags(int x, int y, int z) {
		if (!contains(x, y, z)) {
			return CellFlags.OPAQUE;
		}
		return flags[index(x, y, z)] & 0xFFFF;
	}

	/** 越界或不可破坏返回 Float.POSITIVE_INFINITY。 */
	public float breakTicks(int x, int y, int z) {
		if (!contains(x, y, z)) {
			return Float.POSITIVE_INFINITY;
		}
		return breakTicks[index(x, y, z)];
	}

	private int index(int x, int y, int z) {
		int lx = x - originX;
		int ly = y - originY;
		int lz = z - originZ;
		return (lx * sizeZ + lz) * sizeY + ly;
	}
}
