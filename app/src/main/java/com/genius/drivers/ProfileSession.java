package com.genius.drivers;

import com.badlogic.gdx.Preferences;
import com.genius.drivers.ui.FirstVisit;

/** Persist setup separately from the balances and vehicle inventory. */
final class ProfileSession implements FirstVisit.Listener {
    private static final String SESSIONS="sessions", STARTER="starterCashAwarded",
            PHYSICS="hasSelectedPhysics2", CONTROLS="hasSelectedControls";
    private final Preferences save;
    final boolean firstPlay;

    ProfileSession(Preferences save) {
        this.save=save;
        // Earlier builds already initialized the player and exposed both settings.
        boolean recorded=save.contains(SESSIONS);
        boolean existing=!recorded && (save.contains("music.count") || save.contains("car")
                || save.contains("credits") || save.contains("tickets.resetHour"));
        firstPlay=!recorded && !existing;
        if (existing) {
            save.putBoolean(STARTER,true).putBoolean(PHYSICS,true).putBoolean(CONTROLS,true);
        }
        save.putInteger(SESSIONS,save.getInteger(SESSIONS,0)+1).flush();
    }

    boolean awarded() { return save.getBoolean(STARTER,false); }
    boolean chosePhysics() { return save.getBoolean(PHYSICS,false); }
    int mode() {
        int index=save.getInteger("mode",1);
        return index>=0 && index<3 ? index : 1;
    }
    boolean choseControls() { return save.getBoolean(CONTROLS,false); }

    @Override public void starterShown() {
        // The initial credits and the three starter cars already come from PlayerProgress.
        save.putBoolean(STARTER,true).flush();
    }

    @Override public void physics(int index) {
        if (index<0 || index>2) throw new IllegalArgumentException("Unknown physics choice");
        save.putInteger("mode",index).putBoolean(PHYSICS,true).flush();
    }

    @Override public void controls(boolean tilt) {
        save.putBoolean("tilt",tilt).putBoolean(CONTROLS,true).flush();
    }
}
