package com.example.smoke;

import android.app.Activity;
import android.os.Bundle;
import android.widget.TextView;

public class MainActivity extends Activity {
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        TextView tv = new TextView(this);
        tv.setText("SlimeFinder Android smoke test OK\nSDK " + android.os.Build.VERSION.SDK_INT);
        tv.setTextSize(22f);
        tv.setPadding(64, 240, 64, 64);
        setContentView(tv);
    }
}
