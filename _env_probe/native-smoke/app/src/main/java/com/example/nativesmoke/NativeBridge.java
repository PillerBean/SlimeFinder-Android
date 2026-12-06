package com.example.nativesmoke;

public final class NativeBridge {
    static {
        System.loadLibrary("slimecore");
    }

    private NativeBridge() {}

    // 基岩版群系查询（cubiomes-bedrock）
    public static native int biomeAt(long seed, int x, int y, int z, int mcVersion);

    // 基岩版史莱姆区块判定（seed 无关，MT19937 首输出 %10 == 0）
    public static native boolean slimeAt(int chunkX, int chunkZ);

    public static native String buildInfo();
}
