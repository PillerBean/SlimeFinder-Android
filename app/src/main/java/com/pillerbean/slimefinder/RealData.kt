package com.pillerbean.slimefinder

/** 运行期真实数据（P2 起启用；world 为空时回退模拟数据）。 */
object RealData {
    @Volatile
    var world: SlimeWorld? = null

    @Volatile
    var cacheError: String? = null
}
