package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public final class DailyRewardsTest {
    private final Preferences save = PlayerProgressTest.memory();
    private final AtomicInteger localDay = new AtomicInteger(31);

    private DailyRewards menu() {
        return new DailyRewards(save, localDay::get);
    }

    @Test public void offlineMenuDisplaysTheFullSequenceWithoutClaimingIt() {
        DailyRewards rewards = menu();
        int[] amounts = {500, 600, 750, 900, 1000};
        assertEquals(amounts.length, rewards.size());
        for (int i = 0; i < amounts.length; ++i) {
            assertEquals(amounts[i], rewards.credits(i));
            assertEquals(i == 4 ? 1 : 0, rewards.gold(i));
        }
        assertEquals(0, rewards.current());
        assertEquals(5, rewards.remaining());
        assertEquals(.1f, rewards.alpha(), 0);
        assertEquals(DailyRewards.Status.UNAVAILABLE, rewards.status());
        assertEquals("NO REWARDS LOADED, PLEASE CHECK YOUR INTERNET CONNECTION", rewards.message());
        assertEquals(31, save.getInteger("MainMenucurrentDay", -1));
        assertEquals(0, save.getInteger("currentReward", -1));
        assertEquals(5, save.getInteger("rewardsAvailable", -1));
    }

    @Test public void existingProgressSurvivesReopeningUntilLocalDayChanges() {
        save.putInteger("MainMenucurrentDay", 31)
                .putInteger("currentReward", 3).putInteger("rewardsAvailable", 2);
        DailyRewards rewards = menu();
        rewards.refresh();
        assertEquals(3, rewards.current());
        assertEquals(2, menu().remaining());
        assertEquals(DailyRewards.Status.UNAVAILABLE, rewards.status());
        localDay.set(1);
        rewards.refresh();
        assertEquals(0, rewards.current());
        assertEquals(5, menu().remaining());
        assertEquals(1, save.getInteger("MainMenucurrentDay", -1));
    }

    @Test public void exhaustedSequenceHasItsOwnMessage() {
        save.putInteger("MainMenucurrentDay", 31)
                .putInteger("currentReward", 5).putInteger("rewardsAvailable", 0);
        DailyRewards rewards = menu();
        assertEquals(DailyRewards.Status.COMPLETE, rewards.status());
        assertEquals("ALL DAILY REWARDS CLAIMED!", rewards.message());
        assertEquals(rewards.size(), rewards.current());
        assertEquals(0, rewards.remaining());
        localDay.set(30);
        assertEquals(DailyRewards.Status.UNAVAILABLE, menu().status());
    }

    @Test public void refreshingAcrossDaysLeavesProfileAndUtcTicketClockUntouched() {
        save.putInteger("credits", 5000).putInteger("gold", 10).putInteger("tickets", 7)
                .putInteger("xp", 100).putFloat("tickets.resetHour", 72);
        for (int day = 1; day <= 31; day++) {
            localDay.set(day);
            DailyRewards rewards = menu();
            rewards.refresh();
            assertEquals(DailyRewards.Status.UNAVAILABLE, rewards.status());
            assertEquals(0, rewards.current());
            assertEquals(5, rewards.remaining());
        }
        assertEquals(5000, save.getInteger("credits", -1));
        assertEquals(10, save.getInteger("gold", -1));
        assertEquals(7, save.getInteger("tickets", -1));
        assertEquals(100, save.getInteger("xp", -1));
        assertEquals(72, save.getFloat("tickets.resetHour", -1), 0);
    }

    @Test public void transientRunsNeedNoPreferencesOrAndroidServices() {
        DailyRewards rewards = new DailyRewards(null);
        assertEquals(5, rewards.remaining());
        assertEquals(DailyRewards.Status.UNAVAILABLE, rewards.status());
        assertThrows(IndexOutOfBoundsException.class, () -> rewards.credits(5));
        assertThrows(IndexOutOfBoundsException.class, () -> rewards.gold(-1));
    }
}
