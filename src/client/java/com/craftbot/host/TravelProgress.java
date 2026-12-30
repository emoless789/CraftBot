package com.craftbot.host;

/**
 * 路线执行阶段的实时进度快照（给 Web UI 的移动进度条用）。
 * {@code kind} 是这一趟路线的目标类型：{@code target}（前往目标矿石）、{@code approach}（分段接近目标）、
 * {@code explore}（向外探索）、{@code pickup}（走向掉落物）；{@code progress} 为 0.0 ~ 1.0。
 */
public record TravelProgress(String kind, double progress) {
}
