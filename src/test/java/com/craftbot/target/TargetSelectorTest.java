package com.craftbot.target;

import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TargetSelectorTest {
	private static final OreTarget A = new OreTarget(10, 0, 0, "diamond");
	private static final OreTarget B = new OreTarget(2, 0, 0, "iron");
	private static final OreTarget C = new OreTarget(-5, 0, 0, "gold");

	@Test
	void nearestPicksClosestByDistance() {
		// 玩家在 (0,0,0)：到 A 中心 10.5，到 B 2.5，到 C 4.5
		Optional<OreTarget> nearest = TargetSelector.nearest(List.of(A, C, B), 0, 0, 0);
		assertEquals(B, nearest.orElseThrow());
	}

	@Test
	void nearestReturnsEmptyForNoCandidates() {
		assertTrue(TargetSelector.nearest(List.of(), 0, 0, 0).isEmpty());
	}

	@Test
	void nearestRespectsFilter() {
		Optional<OreTarget> nearest = TargetSelector.nearest(List.of(A, B, C), 0, 0, 0,
				t -> !t.groupId().equals("iron"));
		assertEquals(C, nearest.orElseThrow());
	}

	@Test
	void sortedByDistanceIsAscendingAndStableAcrossInputOrder() {
		List<OreTarget> forward = TargetSelector.sortedByDistance(List.of(A, B, C), 0, 0, 0);
		List<OreTarget> backward = TargetSelector.sortedByDistance(List.of(C, B, A), 0, 0, 0);
		assertEquals(List.of(B, C, A), forward);
		assertEquals(forward, backward);
	}

	@Test
	void tiesAreBrokenDeterministically() {
		OreTarget left = new OreTarget(-1, 0, 0, "diamond");
		OreTarget right = new OreTarget(1, 0, 0, "diamond");
		OreTarget up = new OreTarget(0, 0, 0, "diamond");
		OreTarget down = new OreTarget(0, 0, 0, "iron");
		List<OreTarget> first = TargetSelector.sortedByDistance(List.of(right, left, up, down), 0, 0, 0);
		List<OreTarget> second = TargetSelector.sortedByDistance(List.of(down, up, left, right), 0, 0, 0);
		assertEquals(first, second);
		// 同样距离（left/up/down 都是 0.75）时按 y、x、z、groupId 排序：left 的 x 最小排最前，
		// up 和 down 同坐标，按 groupId 排序
		assertEquals(List.of(left, up, down, right), first);
		assertEquals(right, first.get(first.size() - 1));
	}

	@Test
	void withinYIsInclusive() {
		OreTarget below = new OreTarget(0, -64, 0, "diamond");
		OreTarget middle = new OreTarget(0, 0, 0, "diamond");
		OreTarget above = new OreTarget(0, 320, 0, "diamond");
		List<OreTarget> kept = TargetSelector.withinY(List.of(below, middle, above), -64, 320);
		assertEquals(List.of(below, middle, above), kept);
		assertEquals(List.of(middle), TargetSelector.withinY(List.of(below, middle, above), 0, 100));
	}
}
