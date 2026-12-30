package com.craftbot.host;

/** 一次扫描任务开始时的范围信息（给 /craftbot mine 的启动提示用）。 */
public record StartInfo(int totalColumns, int minY, int maxY) {
}
