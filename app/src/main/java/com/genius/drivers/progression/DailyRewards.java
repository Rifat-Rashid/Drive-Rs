package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;

import java.util.Calendar;
import java.util.function.IntSupplier;

/**
 * Main menu reward display. Every slot requires a loaded rewarded ad and a
 * completion callback. Neither is available offline, so this model has no
 * claim operation or access to the player's balances.
 */
public final class DailyRewards {
    public enum Status { UNAVAILABLE, COMPLETE }

    private static final int[] CREDITS = {500, 600, 750, 900, 1000};
    private static final String DAY = "MainMenucurrentDay";
    private static final String CURRENT = "currentReward";
    private static final String REMAINING = "rewardsAvailable";

    private final Preferences preferences;
    private final IntSupplier localDay;
    private int current, remaining;

    public DailyRewards(Preferences preferences) {
        this(preferences, () -> Calendar.getInstance().get(Calendar.DAY_OF_MONTH));
    }

    DailyRewards(Preferences preferences, IntSupplier localDay) {
        this.preferences = preferences;
        this.localDay = localDay;
        refresh();
    }

    /** Check when the main menu starts. The original compares only local day of month. */
    public void refresh() {
        int today = localDay.getAsInt();
        if (preferences != null && preferences.getInteger(DAY, 100000) == today) {
            current = preferences.getInteger(CURRENT, 0);
            remaining = preferences.getInteger(REMAINING, size());
            return;
        }
        current = 0;
        remaining = size();
        if (preferences != null) {
            preferences.putInteger(DAY, today).putInteger(CURRENT, current)
                    .putInteger(REMAINING, remaining).flush();
        }
    }

    public int size() { return CREDITS.length; }
    public int credits(int slot) { return CREDITS[slot]; }
    public int gold(int slot) {
        if (slot < 0 || slot >= size()) throw new IndexOutOfBoundsException("Invalid reward slot");
        return slot == size() - 1 ? 1 : 0;
    }

    /** Next zero-based slot, or size() once all five have been completed. */
    public int current() { return current; }
    public int remaining() { return remaining; }
    public Status status() { return remaining == 0 ? Status.COMPLETE : Status.UNAVAILABLE; }
    public float alpha() { return .1f; }

    public String message() {
        return status() == Status.COMPLETE ? "ALL DAILY REWARDS CLAIMED!"
                : "NO REWARDS LOADED, PLEASE CHECK YOUR INTERNET CONNECTION";
    }
}
