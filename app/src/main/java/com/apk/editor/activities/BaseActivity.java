package com.apk.editor.activities;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import com.apk.editor.mcp.Look;
import com.apk.editor.mcp.Mcp;
import android.view.View;

import androidx.annotation.LayoutRes;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

/*
 * Created by APK Explorer & Editor <apkeditor@protonmail.com> on April 16, 2026
 */
public class BaseActivity extends AppCompatActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        Look.apply(this);
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
    }

    private final Handler liveHandler = new Handler(Looper.getMainLooper());
    private final Runnable liveTick = new Runnable() {
        @Override
        public void run() {
            Mcp.tick(BaseActivity.this);
            liveHandler.postDelayed(this, 600);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        liveHandler.post(liveTick);
    }

    @Override
    protected void onPause() {
        super.onPause();
        liveHandler.removeCallbacks(liveTick);
        Mcp.dismiss();
    }

    protected void setContentView(@LayoutRes int layoutResId, int rootViewId) {
        setContentView(layoutResId);

        View root = findViewById(rootViewId);

        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars());

            view.setPadding(
                    systemBars.left,
                    systemBars.top,
                    systemBars.right,
                    systemBars.bottom
            );

            return insets;
        });
    }

}