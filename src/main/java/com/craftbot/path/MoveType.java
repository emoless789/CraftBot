package com.craftbot.path;

/** 寻路动作类型。 */
public enum MoveType {
	/** 平走一格（直走或斜走），可能需要在落脚处挖开方块。 */
	WALK,
	/** 跳上一格台阶。 */
	STEP_UP,
	/** 从边缘下落 1~3 格。 */
	DROP,
	/** 挖开脚下一格并落下 1 格。 */
	DIG_DOWN,
	/** 跳起在脚下放方块，上升 1 格。 */
	PILLAR_UP,
	/** 在身前下方放方块搭桥，前进一步。 */
	BRIDGE,
	/** 游泳：进入水中、在水面横向/向下游动，或从水里游上同层的岸边。 */
	SWIM,
	/** 从水里爬上岸（岸边与水面齐平，向上 1 格）。 */
	SWIM_CLIMB
}
