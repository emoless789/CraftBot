package com.craftbot.client.scan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import com.craftbot.ore.OreCatalog;
import com.craftbot.scan.ChunkScanPlan;
import com.craftbot.target.OreTarget;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * 分帧矿石扫描器：按离玩家由近到远的顺序扫描给定的区块列（通常是全部已加载区块），高度覆盖整个世界，
 * 每 tick 最多占用给定时间预算，不阻塞客户端。只读已加载区块（{@code load=false}）。
 * 扫描结果按区块列顺序追加到 {@link #found()}（最靠近玩家中心的列先扫），所以“第一块发现的矿就是最近的矿”，
 * 调用方可以在还没扫完时就用已经找到的目标开始挖矿，再继续调用 {@link #tick} 把剩下的区块扫完。
 */
public final class OreScanner {
	private final List<ChunkScanPlan.Column> columns;
	private final int minY;
	private final int maxY;
	private final OreCatalog.GroupMatcher matcher;
	private final Predicate<BlockState> isTarget;
	private final List<OreTarget> found = new ArrayList<>();

	private int nextColumn;
	private int scannedColumns;
	private int unloadedColumns;
	private int scannedSections;
	private int skippedSections;
	private boolean stopped;

	public OreScanner(List<ChunkScanPlan.Column> columns, int minY, int maxY, Set<String> enabledOres) {
		if (minY > maxY) {
			throw new IllegalArgumentException("minY > maxY: " + minY + " > " + maxY);
		}
		this.columns = List.copyOf(columns);
		this.minY = minY;
		this.maxY = maxY;
		this.matcher = OreCatalog.matcher(enabledOres);
		this.isTarget = matcher::matches;
	}

	/**
	 * 列出客户端当前已加载的所有区块列（以玩家为中心、半径 chunkRadius 的方形范围内，只保留真正加载的），
	 * 按离中心由近到远排序。
	 */
	public static List<ChunkScanPlan.Column> loadedColumns(ClientLevel level, int centerBlockX, int centerBlockZ,
			int chunkRadius) {
		List<ChunkScanPlan.Column> columns = new ArrayList<>();
		int centerCx = centerBlockX >> 4;
		int centerCz = centerBlockZ >> 4;
		for (int cx = centerCx - chunkRadius; cx <= centerCx + chunkRadius; cx++) {
			for (int cz = centerCz - chunkRadius; cz <= centerCz + chunkRadius; cz++) {
				if (level.getChunkSource().getChunk(cx, cz, ChunkStatus.FULL, false) != null) {
					columns.add(ChunkScanPlan.columnAt(cx, cz, centerBlockX, centerBlockZ));
				}
			}
		}
		columns.sort(ChunkScanPlan.BY_DISTANCE);
		return columns;
	}

	/** 在时间预算内继续扫描。到预算就用完即返回，下次 tick 接着扫。 */
	public void tick(ClientLevel level, long budgetNanos) {
		if (stopped || isDone()) {
			return;
		}
		long deadline = System.nanoTime() + Math.max(0L, budgetNanos);
		while (nextColumn < columns.size()) {
			scanColumn(level, columns.get(nextColumn++));
			if (System.nanoTime() >= deadline) {
				break;
			}
		}
	}

	private void scanColumn(ClientLevel level, ChunkScanPlan.Column column) {
		LevelChunk chunk = level.getChunkSource().getChunk(column.cx(), column.cz(), ChunkStatus.FULL, false);
		if (chunk == null) {
			unloadedColumns++;
			return;
		}
		LevelChunkSection[] sections = chunk.getSections();
		int minSectionY = level.getMinSectionY();
		int baseX = column.cx() << 4;
		int baseZ = column.cz() << 4;
		for (int i = 0; i < sections.length; i++) {
			LevelChunkSection section = sections[i];
			if (section == null || section.hasOnlyAir()) {
				continue;
			}
			int baseY = (minSectionY + i) << 4;
			if (baseY + 15 < minY || baseY > maxY) {
				continue;
			}
			if (!section.maybeHas(isTarget)) {
				skippedSections++;
				continue;
			}
			scannedSections++;
			int lyFrom = Math.max(0, minY - baseY);
			int lyTo = Math.min(15, maxY - baseY);
			for (int ly = lyFrom; ly <= lyTo; ly++) {
				int y = baseY + ly;
				for (int lx = 0; lx < 16; lx++) {
					int x = baseX + lx;
					for (int lz = 0; lz < 16; lz++) {
						BlockState state = section.getBlockState(lx, ly, lz);
						String group = matcher.matchGroup(state);
						if (group == null) {
							continue;
						}
						found.add(new OreTarget(x, y, baseZ + lz, group));
					}
				}
			}
		}
		scannedColumns++;
	}

	public void stop() {
		stopped = true;
	}

	public boolean isStopped() {
		return stopped;
	}

	public boolean isDone() {
		return nextColumn >= columns.size();
	}

	public int minY() {
		return minY;
	}

	public int maxY() {
		return maxY;
	}

	public int totalColumns() {
		return columns.size();
	}

	/** 已处理过的区块列数（含未加载被跳过的）。 */
	public int processedColumns() {
		return nextColumn;
	}

	/** 实际扫描过的已加载区块列数。 */
	public int scannedColumns() {
		return scannedColumns;
	}

	public int unloadedColumns() {
		return unloadedColumns;
	}

	public int remainingColumns() {
		return columns.size() - nextColumn;
	}

	public int scannedSections() {
		return scannedSections;
	}

	public int skippedSections() {
		return skippedSections;
	}

	/** 0.0 ~ 1.0。 */
	public double progress() {
		return columns.isEmpty() ? 1.0 : (double) nextColumn / columns.size();
	}

	/** 目前找到的全部矿石（扫描过程中持续增长）。 */
	public List<OreTarget> found() {
		return Collections.unmodifiableList(found);
	}

	/** 目前已经找到的目标数（不复制列表，轻量）。 */
	public int foundCount() {
		return found.size();
	}

	/** 已经处理过的区块列坐标键（高 32 位 cx，低 32 位 cz），供自动探索记录“已探索区域”。 */
	public java.util.Set<Long> processedChunkKeys() {
		java.util.Set<Long> keys = new java.util.HashSet<>();
		for (int i = 0; i < nextColumn && i < columns.size(); i++) {
			ChunkScanPlan.Column column = columns.get(i);
			keys.add((((long) column.cx()) << 32) ^ (column.cz() & 0xFFFFFFFFL));
		}
		return keys;
	}
}
