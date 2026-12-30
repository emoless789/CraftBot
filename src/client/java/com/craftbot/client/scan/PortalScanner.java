package com.craftbot.client.scan;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.craftbot.scan.ChunkScanPlan;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.status.ChunkStatus;

/**
 * 分帧传送门扫描器：和 {@link OreScanner} 一样按区块列逐个扫描已加载区块，高度覆盖整个世界，
 * 每 tick 最多占用给定时间预算。只找点亮的下界传送门方块（{@code minecraft:nether_portal}）。
 */
public final class PortalScanner {
	private final List<ChunkScanPlan.Column> columns;
	private final List<BlockPos> found = new ArrayList<>();

	private int nextColumn;
	private int scannedColumns;
	private boolean stopped;

	public PortalScanner(List<ChunkScanPlan.Column> columns) {
		this.columns = List.copyOf(columns);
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
			if (!section.maybeHas(state -> state.is(Blocks.NETHER_PORTAL))) {
				continue;
			}
			int baseY = (minSectionY + i) << 4;
			for (int ly = 0; ly < 16; ly++) {
				for (int lx = 0; lx < 16; lx++) {
					for (int lz = 0; lz < 16; lz++) {
						BlockState state = section.getBlockState(lx, ly, lz);
						if (state.is(Blocks.NETHER_PORTAL)) {
							found.add(new BlockPos(baseX + lx, baseY + ly, baseZ + lz));
						}
					}
				}
			}
		}
		scannedColumns++;
	}

	public void stop() {
		stopped = true;
	}

	public boolean isDone() {
		return nextColumn >= columns.size();
	}

	public int scannedColumns() {
		return scannedColumns;
	}

	public int totalColumns() {
		return columns.size();
	}

	/** 0.0 ~ 1.0。 */
	public double progress() {
		return columns.isEmpty() ? 1.0 : (double) nextColumn / columns.size();
	}

	/** 目前找到的全部传送门方块位置（扫描过程中持续增长）。 */
	public List<BlockPos> found() {
		return Collections.unmodifiableList(found);
	}
}
