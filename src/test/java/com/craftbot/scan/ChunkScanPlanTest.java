package com.craftbot.scan;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.craftbot.scan.ChunkScanPlan.Column;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChunkScanPlanTest {
	@Test
	void centerChunkComesFirstAndAllCandidateColumnsAreIncluded() {
		// 方块坐标 0 是区块 (0,0) 的角：负方向相邻列最近只差 1 格，正方向相邻列最近差 16 格。
		// 半径 16 时：(0,0)、(-1,0)、(0,-1)、(-1,-1)、(1,0)、(0,1) 共 6 列，斜对角的 (1,1)/(-1,1)/(1,-1) 超出。
		List<Column> columns = ChunkScanPlan.plan(0, 0, 16);
		assertEquals(6, columns.size());
		assertEquals(new Column(0, 0, 0.0), columns.get(0));
		Set<String> keys = new HashSet<>();
		for (Column column : columns) {
			keys.add(column.cx() + "," + column.cz());
		}
		assertEquals(Set.of("0,0", "-1,0", "0,-1", "-1,-1", "1,0", "0,1"), keys);
	}

	@Test
	void columnsOutsideRadiusAreExcluded() {
		// 中心在区块 (0,0) 正中 (8,8)，半径 8：只够到相邻的右/下两列，右下角斜对角的列最近距离是 sqrt(128)
		List<Column> columns = ChunkScanPlan.plan(8, 8, 8);
		assertEquals(3, columns.size());
		assertTrue(columns.stream().noneMatch(c -> c.cx() == 1 && c.cz() == 1));
		assertEquals(new Column(0, 0, 0.0), columns.get(0));
	}

	@Test
	void sortedByNearestDistance() {
		List<Column> columns = ChunkScanPlan.plan(37, -21, 24);
		assertFalse(columns.isEmpty());
		for (int i = 1; i < columns.size(); i++) {
			assertTrue(columns.get(i - 1).distanceSq() <= columns.get(i).distanceSq(),
					"columns not sorted at index " + i);
		}
	}

	@Test
	void columnsStayWithinRadiusAndAreUnique() {
		int radius = 24;
		int centerX = 37;
		int centerZ = -21;
		List<Column> columns = ChunkScanPlan.plan(centerX, centerZ, radius);
		Set<String> seen = new HashSet<>();
		for (Column column : columns) {
			assertTrue(seen.add(column.cx() + "," + column.cz()), "duplicate column");
			double nearestX = Math.max(column.minX(), Math.min(centerX, column.minX() + 15));
			double nearestZ = Math.max(column.minZ(), Math.min(centerZ, column.minZ() + 15));
			double dx = nearestX - centerX;
			double dz = nearestZ - centerZ;
			assertTrue(dx * dx + dz * dz <= (double) radius * radius + 1e-9);
		}
		Column center = columns.get(0);
		assertEquals(Math.floorDiv(centerX, 16), center.cx());
		assertEquals(Math.floorDiv(centerZ, 16), center.cz());
	}

	@Test
	void negativeCoordinatesUseFloorDivision() {
		List<Column> columns = ChunkScanPlan.plan(-1, -1, 8);
		assertEquals(-1, columns.get(0).cx());
		assertEquals(-1, columns.get(0).cz());
		assertEquals(0.0, columns.get(0).distanceSq());
		assertEquals(4, columns.size());
	}

	@Test
	void zeroRadiusYieldsOnlyCenterChunk() {
		List<Column> columns = ChunkScanPlan.plan(0, 0, 0);
		assertEquals(1, columns.size());
		assertEquals(0, columns.get(0).cx());
		assertEquals(0, columns.get(0).cz());
	}

	@Test
	void columnAtMatchesPlanDistances() {
		for (Column column : ChunkScanPlan.plan(37, -21, 24)) {
			Column viaColumnAt = ChunkScanPlan.columnAt(column.cx(), column.cz(), 37, -21);
			assertEquals(column.distanceSq(), viaColumnAt.distanceSq(), 1e-9);
		}
		// 中心所在区块距离为 0；(3,-3) 列 x∈[48,63]、z∈[-48,-33] → 最近点 (48,-33)，dx=11、dz=12 → 265
		assertEquals(0.0, ChunkScanPlan.columnAt(2, -2, 37, -21).distanceSq(), 1e-9);
		assertEquals(265.0, ChunkScanPlan.columnAt(3, -3, 37, -21).distanceSq(), 1e-9);
	}

	@Test
	void negativeRadiusIsRejected() {
		assertThrows(IllegalArgumentException.class, () -> ChunkScanPlan.plan(0, 0, -1));
	}
}
