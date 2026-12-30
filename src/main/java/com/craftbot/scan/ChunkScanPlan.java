package com.craftbot.scan;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 区块扫描计划：给定扫描中心（方块坐标）和水平半径，列出所有需要扫描的区块列，
 * 按离中心的距离由近到远排序。纯逻辑，不依赖游戏类。
 */
public final class ChunkScanPlan {
	public static final int CHUNK_SIZE = 16;

	/** 一个区块列（16×16 的整列）。{@code distanceSq} 是中心方块到该列矩形最近点的水平距离平方。 */
	public record Column(int cx, int cz, double distanceSq) {
		public int minX() {
			return cx << 4;
		}

		public int minZ() {
			return cz << 4;
		}
	}

	/** 按距离由近到远、距离相同再按坐标排序。 */
	public static final Comparator<Column> BY_DISTANCE = Comparator.comparingDouble(Column::distanceSq)
			.thenComparingInt(Column::cx)
			.thenComparingInt(Column::cz);

	private ChunkScanPlan() {
	}

	/** 单个区块列：{@code distanceSq} 为中心方块到该列矩形最近点的水平距离平方。 */
	public static Column columnAt(int cx, int cz, int centerBlockX, int centerBlockZ) {
		int minX = cx << 4;
		int minZ = cz << 4;
		double nearestX = clamp(centerBlockX, minX, minX + 15);
		double nearestZ = clamp(centerBlockZ, minZ, minZ + 15);
		double dx = nearestX - centerBlockX;
		double dz = nearestZ - centerBlockZ;
		return new Column(cx, cz, dx * dx + dz * dz);
	}

	public static List<Column> plan(int centerBlockX, int centerBlockZ, int radius) {
		if (radius < 0) {
			throw new IllegalArgumentException("radius must be >= 0: " + radius);
		}
		int minCx = Math.floorDiv(centerBlockX - radius, CHUNK_SIZE);
		int maxCx = Math.floorDiv(centerBlockX + radius, CHUNK_SIZE);
		int minCz = Math.floorDiv(centerBlockZ - radius, CHUNK_SIZE);
		int maxCz = Math.floorDiv(centerBlockZ + radius, CHUNK_SIZE);

		double radiusSq = (double) radius * radius;
		List<Column> columns = new ArrayList<>();
		for (int cx = minCx; cx <= maxCx; cx++) {
			int minX = cx << 4;
			double nearestX = clamp(centerBlockX, minX, minX + 15);
			for (int cz = minCz; cz <= maxCz; cz++) {
				int minZ = cz << 4;
				double nearestZ = clamp(centerBlockZ, minZ, minZ + 15);
				double dx = nearestX - centerBlockX;
				double dz = nearestZ - centerBlockZ;
				double distanceSq = dx * dx + dz * dz;
				if (distanceSq <= radiusSq) {
					columns.add(new Column(cx, cz, distanceSq));
				}
			}
		}
		columns.sort(BY_DISTANCE);
		return columns;
	}

	private static double clamp(double value, double min, double max) {
		return value < min ? min : Math.min(value, max);
	}
}
