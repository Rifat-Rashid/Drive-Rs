package com.genius.drivers;

import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.view.Display;
import android.view.WindowManager;
import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;

public final class MainActivity extends AndroidApplication {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        AndroidApplicationConfiguration configuration = new AndroidApplicationConfiguration();
        configuration.useGL30 = true;
        configuration.useImmersiveMode = true;
        configuration.useAccelerometer = true;
        configuration.useCompass = false;
        configuration.useGyroscope = false;
        configuration.useWakelock = false;
        configuration.depth = 24;
        configuration.r = configuration.g = configuration.b = configuration.a = 8;
        boolean debug = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        String test = debug ? getIntent().getStringExtra("run") : null;
        FrameRate refresh=new FrameRate(supportsHighRate(),this::requestRate);
        initialize(new DriveGame(test,refresh), configuration);
    }

    @SuppressWarnings("deprecation")
    private boolean supportsHighRate() {
        Display display=getWindowManager().getDefaultDisplay();
        Display.Mode current=display.getMode();
        for (Display.Mode candidate:display.getSupportedModes()) {
            if (candidate.getPhysicalWidth()==current.getPhysicalWidth()
                    && candidate.getPhysicalHeight()==current.getPhysicalHeight()
                    && candidate.getRefreshRate()>=119.5f) return true;
        }
        return false;
    }

    private void requestRate(int fps) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            WindowManager.LayoutParams params=getWindow().getAttributes();
            params.preferredRefreshRate=fps;
            getWindow().setAttributes(params);
        });
    }
}
