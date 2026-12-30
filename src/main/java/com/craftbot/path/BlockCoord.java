package com.craftbot.path;

/** 寻路结果里的方块坐标（纯逻辑用，与 Minecraft 的 BlockPos 无关）。 */
public record BlockCoord(int x, int y, int z) {
}
