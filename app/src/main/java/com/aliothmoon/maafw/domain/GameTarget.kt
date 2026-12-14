package com.aliothmoon.maafw.domain

/** 用户任务可选的游戏目标；包名由应用内固定提供，不让用户手填。 */
enum class GameTarget(
    val id: String,
    val label: String,
    val packageName: String,
) {
    STAR_RAIL("star_rail", "星铁", "com.miHoYo.hkrpg"),
    CLOUD_STAR_RAIL("cloud_star_rail", "云星铁", "com.miHoYo.cloudgames.hkrpg");

    companion object {
        val default: GameTarget get() = STAR_RAIL
        fun fromId(id: String?): GameTarget = entries.firstOrNull { it.id == id } ?: default
        fun fromPackage(packageName: String?): GameTarget? = entries.firstOrNull { it.packageName == packageName }
    }
}
