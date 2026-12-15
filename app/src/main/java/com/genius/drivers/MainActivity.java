package com.genius.drivers;

import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;

public final class MainActivity extends AndroidApplication {
    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        AndroidApplicationConfiguration configuration = new AndroidApplicationConfiguration();
        configuration.useGL30 = true;
        configuration.useImmersiveMode = true;
        configuration.useAccelerometer = false;
        configuration.useCompass = false;
        configuration.useGyroscope = false;
        configuration.useWakelock = false;
        configuration.depth = 24;
        configuration.r = configuration.g = configuration.b = configuration.a = 8;
        boolean debug = (getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        String test = debug ? getIntent().getStringExtra("run") : null;
        initialize(new DriveGame(test), configuration);
    }
}
