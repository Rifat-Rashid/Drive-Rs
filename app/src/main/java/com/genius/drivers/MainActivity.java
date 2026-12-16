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
        initialize(new DriveGame(test), configuration);
        if (debug) requestTestRate(getIntent().getIntExtra("refresh",0));
    }

    /** Opt in for frame timing runs. Leave the system policy and physical resolution intact. */
    @SuppressWarnings("deprecation")
    private void requestTestRate(int ceiling) {
        if (ceiling<=0) return;
        Display display=getWindowManager().getDefaultDisplay();
        Display.Mode current=display.getMode();
        float best=0;
        for (Display.Mode candidate:display.getSupportedModes()) {
            if (candidate.getPhysicalWidth()!=current.getPhysicalWidth()
                    || candidate.getPhysicalHeight()!=current.getPhysicalHeight()) continue;
            float hz=candidate.getRefreshRate();
            if (hz<=ceiling+.01f && hz>best) best=hz;
        }
        if (best>0) {
            WindowManager.LayoutParams params=getWindow().getAttributes();
            params.preferredRefreshRate=best;
            getWindow().setAttributes(params);
        }
    }
}
