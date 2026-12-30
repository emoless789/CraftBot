package com.craftbot.host;

/**
 * 扫描阶段的实时进度快照（给 Web UI 的扫描进度条用）。
 * {@code progress} 为 0.0 ~ 1.0；{@code scannedColumns} 是已扫描的已加载区块列数，{@code totalColumns} 是本次要处理的区块列总数，
 * {@code unloadedColumns} 是处理时已卸载被跳过的列数，{@code foundTargets} 是当前已找到的目标矿石数。
 */
public record ScanProgress(double progress, int scannedColumns, int totalColumns, int unloadedColumns, int foundTargets) {
}
