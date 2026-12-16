package com.genius.drivers;

import android.content.pm.ApplicationInfo;
import android.os.Bundle;
import android.os.Build;
import java.io.File;
import android.view.Display;
import android.opengl.GLSurfaceView;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import com.badlogic.gdx.backends.android.AndroidApplicationBase;
import com.badlogic.gdx.backends.android.AndroidGraphics;
import com.badlogic.gdx.backends.android.surfaceview.FillResolutionStrategy;
import com.badlogic.gdx.backends.android.surfaceview.GLSurfaceView20;
import com.badlogic.gdx.backends.android.surfaceview.ResolutionStrategy;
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
        float weather=debug ? getIntent().getFloatExtra("weather",Float.NaN) : Float.NaN;
        // The private marker stays on this emulator through updates and never follows a backup.
        boolean testGarage=debug && "ranchu".equals(Build.HARDWARE)
                && new File(getNoBackupFilesDir(),"test-garage").isFile();
        initialize(new DriveGame(test,refresh,weather,testGarage), configuration);
    }

    // Keep hardware controls out of the IME. Profile editing has its own native EditText.
    @Override protected AndroidGraphics createGraphics(AndroidApplicationConfiguration config) {
        ResolutionStrategy fit=config.resolutionStrategy==null ? new FillResolutionStrategy() : config.resolutionStrategy;
        return new AndroidGraphics(this,config,fit) {
            @Override protected GLSurfaceView20 createGLSurfaceView(AndroidApplicationBase app,ResolutionStrategy size) {
                if (!checkGL20()) throw new IllegalStateException("OpenGL ES required");
                GLSurfaceView20 surface=new GLSurfaceView20(app.getContext(),size,3) {
                    @Override public InputConnection onCreateInputConnection(EditorInfo out) { return null; }
                };
                GLSurfaceView.EGLConfigChooser chooser=getEglConfigChooser();
                if (chooser!=null) surface.setEGLConfigChooser(chooser);
                else surface.setEGLConfigChooser(config.r,config.g,config.b,config.a,config.depth,config.stencil);
                surface.setRenderer(this);
                return surface;
            }
        };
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
