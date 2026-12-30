package com.craftbot.host;

/** 给 /craftbot status 展示用的目标矿石信息（不暴露可热重载模块内部的类型）。 */
public record TargetView(int x, int y, int z, String groupId, double distance) {
}
