package com.pillerbean.slimefinder

/** JNI 桥：cubiomes-bedrock 群系查询 + 基岩群系刷怪权重。 */
object Native {
    var available: Boolean = false
        private set

    init {
        try {
            System.loadLibrary("slimecore")
            available = true
            android.util.Log.i("SlimeFinder", "native slimecore loaded: " + buildInfo())
        } catch (t: Throwable) {
            available = false
            android.util.Log.e("SlimeFinder", "native slimecore load failed", t)
        }
    }

    external fun setWorld(seed: Long, versionLabel: String): Boolean
    external fun biomeAt(x: Int, y: Int, z: Int): Int
    external fun biomeBatch(xs: IntArray, ys: IntArray, zs: IntArray): IntArray?
    external fun generateSlimeTile(minCx: Int, minCz: Int, tileChunks: Int, out: ByteArray): Boolean
    external fun biomeArea(scale: Int, x: Int, z: Int, sx: Int, sz: Int): IntArray?
    external fun bedrockWeight(biomeId: Int, hasSulfurCube: Boolean): Double
    external fun buildInfo(): String
}
