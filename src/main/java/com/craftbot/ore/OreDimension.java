package com.craftbot.ore;

/**
 * 矿石生成的维度。本模组只区分主世界和下界（靠下界传送门互相往返）：
 * 下界石英、远古残骸只在下界生成；金矿两界都有（主世界金矿 + 下界金矿）；其余原版矿石只在主世界生成。
 */
public enum OreDimension {
	OVERWORLD,
	NETHER
}
