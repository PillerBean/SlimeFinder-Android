package com.example.nativesmoke;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        StringBuilder sb = new StringBuilder();
        try {
            sb.append("ABI: ").append(android.os.Build.SUPPORTED_ABIS[0]).append('\n');
            sb.append("native: ").append(NativeBridge.buildInfo()).append('\n');
            // MC_1_21_60 = 25；桌面参考工具同参数结果应为 id=0（ocean）
            int biome = NativeBridge.biomeAt(12345L, 0, 63, 0, 25);
            sb.append("bedrock biome(seed=12345, 0,63,0) = ").append(biome).append(" (expect 0)\n");
            int count = 0;
            for (int cx = 0; cx < 16; cx++) {
                for (int cz = 0; cz < 16; cz++) {
                    if (NativeBridge.slimeAt(cx, cz)) count++;
                }
            }
            sb.append("slime chunks in 16x16 = ").append(count).append('\n');
        } catch (Throwable t) {
            sb.append("NATIVE FAILED: ").append(t).append('\n');
        }
        TextView tv = new TextView(this);
        tv.setText(sb.toString());
        tv.setTextSize(18f);
        tv.setPadding(48, 200, 48, 48);
        setContentView(tv);
    }
}
