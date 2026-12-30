package com.craftbot.target;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;

/** 目标矿石的筛选与排序。纯逻辑。 */
public final class TargetSelector {
	private TargetSelector() {
	}

	/** 按到玩家位置的距离由近到远排序；距离相同时按坐标和矿石分组确定性排序。 */
	public static List<OreTarget> sortedByDistance(Collection<OreTarget> targets, double px, double py, double pz) {
		List<OreTarget> sorted = new ArrayList<>(targets);
		sorted.sort(Comparator
				.comparingDouble((OreTarget t) -> t.distanceSqTo(px, py, pz))
				.thenComparingInt(OreTarget::y)
				.thenComparingInt(OreTarget::x)
				.thenComparingInt(OreTarget::z)
				.thenComparing(OreTarget::groupId));
		return sorted;
	}

	public static Optional<OreTarget> nearest(Collection<OreTarget> targets, double px, double py, double pz) {
		return nearest(targets, px, py, pz, t -> true);
	}

	/** 在满足 {@code filter} 的目标里找最近的一个。 */
	public static Optional<OreTarget> nearest(Collection<OreTarget> targets, double px, double py, double pz,
			Predicate<OreTarget> filter) {
		OreTarget best = null;
		double bestDistanceSq = Double.POSITIVE_INFINITY;
		for (OreTarget target : targets) {
			if (!filter.test(target)) {
				continue;
			}
			double distanceSq = target.distanceSqTo(px, py, pz);
			if (distanceSq < bestDistanceSq) {
				best = target;
				bestDistanceSq = distanceSq;
			}
		}
		return Optional.ofNullable(best);
	}

	/** 只保留 y 在 [minY, maxY] 内的目标。 */
	public static List<OreTarget> withinY(Collection<OreTarget> targets, int minY, int maxY) {
		List<OreTarget> result = new ArrayList<>();
		for (OreTarget target : targets) {
			if (target.isWithinY(minY, maxY)) {
				result.add(target);
			}
		}
		return result;
	}
}
