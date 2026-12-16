package com.genius.drivers.ui;

import org.junit.Test;

import static com.genius.drivers.ui.FirstVisit.Panel.CONTROLS;
import static com.genius.drivers.ui.FirstVisit.Panel.NONE;
import static com.genius.drivers.ui.FirstVisit.Panel.PHYSICS;
import static com.genius.drivers.ui.Garage.Button;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public final class FirstVisitTest implements FirstVisit.Listener {
    private int starterEvents, physicsEvents, controlsEvents;
    private int mode = -1;
    private boolean tilt;
    private final FirstVisit visit = new FirstVisit();

    public FirstVisitTest() {
        visit.setListener(this);
    }

    @Override public void starterShown() { starterEvents++; }
    @Override public void physics(int mode) { this.mode = mode; physicsEvents++; }
    @Override public void controls(boolean tilt) { this.tilt = tilt; controlsEvents++; }

    @Test public void starterNotificationsDoNotRepeatAndPlayRestoresWithTheLastOne() {
        visit.enter(false, false, false);
        visit.advance(1.875f);
        assertEquals(-1, visit.notification());
        assertEquals(0, starterEvents);
        visit.advance(.125f);
        for (int i = 0; i < 5; i++) {
            assertEquals(i, visit.notification());
            assertEquals(i == 4, visit.playVisible());
            visit.advance(2);
            assertEquals(i, visit.notification());
            visit.advance(.25f);
            assertEquals(-1, visit.notification());
            visit.advance(.25f);
        }
        assertTrue(visit.playVisible());
        visit.advance(60);
        assertEquals(-1, visit.notification());
        assertEquals(1, starterEvents);
        visit.enter(true, false, false);
        visit.advance(3);
        assertEquals(-1, visit.notification());
        assertEquals(1, starterEvents);
        assertTrue(visit.playVisible());
        assertFalse(visit.play());
        assertEquals(PHYSICS, visit.panel());
    }

    @Test public void opacityDoesNotBlockSelectionOrImplyCompletion() {
        visit.enter(false, false, false);
        visit.advance(3);
        assertFalse(visit.playVisible());
        assertFalse(visit.play());
        assertEquals(PHYSICS, visit.panel());
        assertFalse(visit.choose(2424, 1212, 510));
        assertEquals(1, mode);
        assertEquals(CONTROLS, visit.panel());
        assertTrue(visit.choose(2424, 1712, 510));
        assertFalse(tilt);
        assertEquals(NONE, visit.panel());
        assertFalse(visit.choose(2424, 1712, 510));
        assertEquals(1, physicsEvents);
        assertEquals(1, controlsEvents);
    }

    @Test public void persistedFlagsAreIndependentAndExistingProfilesSelectImmediately() {
        visit.enter(true, true, true);
        assertTrue(visit.play());
        assertEquals(NONE, visit.panel());
        assertFalse(visit.back());
        visit.enter(true, false, true);
        assertFalse(visit.play());
        assertTrue(visit.choose(1920, 1582, 540));
        assertEquals(2, mode);
        assertEquals(0, controlsEvents);
        visit.enter(true, true, false);
        assertFalse(visit.play());
        assertEquals(CONTROLS, visit.panel());
        assertTrue(visit.choose(1920, 564, 540));
        assertTrue(tilt);
        assertEquals(1, physicsEvents);
        assertEquals(1, controlsEvents);
    }

    @Test public void interruptedSetupRetainsTheSavedCardAndRestoresUpgradesAfterSetup() {
        visit.enter(false, false, false);
        visit.advance(15);
        assertTrue(visit.playVisible());
        assertFalse(visit.upgradesAvailable());
        assertFalse(visit.play());
        assertFalse(visit.playVisible());
        assertFalse(visit.choose(2424, 1212, 517));
        assertEquals(CONTROLS, visit.panel());
        assertTrue(visit.playVisible());
        assertFalse(visit.upgradesAvailable());

        visit.enter(true, true, false);
        visit.advance(3);
        assertFalse(visit.play());
        assertEquals(CONTROLS, visit.panel());
        assertTrue(visit.choose(2424, 712, 517));
        assertTrue(tilt);
        visit.enter(true, true, true);
        assertTrue(visit.upgradesAvailable());
        assertTrue(visit.play());
        assertEquals(1, starterEvents);
        assertEquals(1, physicsEvents);
        assertEquals(1, controlsEvents);
    }

    @Test public void lowerButtonsScaleWithWidthAndUseCarOwnershipAndSetupState() {
        for (float width : new float[]{1440, 1920, 2424}) {
            float s = width / 1920;
            float y = 1080 - 64 * s;
            assertEquals(Button.MUSIC, Garage.button(120 * s, y, width, false, false));
            assertEquals(Button.NONE, Garage.button(191 * s, y, width, true, true));
            assertEquals(Button.NONE, Garage.button(410 * s, y, width, true, false));
            assertEquals(Button.NONE, Garage.button(410 * s, y, width, false, true));
            assertEquals(Button.UPGRADES, Garage.button(410 * s, y, width, true, true));
            assertEquals(Button.PLAY, Garage.button(1808 * s, y, width, true, false));
            assertEquals(Button.PLAY, Garage.button(1808 * s, y, width, true, true));
            assertEquals(Button.BUY, Garage.button(1708 * s, y, width, false, true));
            assertEquals(Button.NONE, Garage.button(1808 * s, 1080 - 120 * s, width, true, true));
        }
    }

    @Test public void backAndGapsLeavePendingChoicesUnchanged() {
        visit.enter(true, false, false);
        assertFalse(visit.play());
        assertFalse(visit.choose(1920, 650, 500));
        assertFalse(visit.choose(1920, 960, 292));
        assertFalse(visit.choose(1920, 960, 703));
        assertEquals(0, physicsEvents);
        assertTrue(visit.back());
        assertFalse(visit.play());
        assertFalse(visit.choose(1920, 338, 500));
        assertEquals(0, mode);
        assertFalse(visit.choose(1920, 960, 500));
        assertEquals(0, controlsEvents);
        assertTrue(visit.back());
        assertFalse(visit.play());
        assertEquals(CONTROLS, visit.panel());
        assertTrue(visit.choose(1920, 1356, 500));
        assertFalse(tilt);
        assertEquals(1, physicsEvents);
    }

    @Test public void hitAreasTrackTheWidthScaledArtwork() {
        for (float width : new float[]{1440, 1920, 2424}) {
            float s = width / 1920;
            float y = 540 - 18 * s;
            assertEquals(0, FirstVisit.card(PHYSICS, width, 338 * s, y));
            assertEquals(1, FirstVisit.card(PHYSICS, width, 960 * s, y));
            assertEquals(2, FirstVisit.card(PHYSICS, width, 1582 * s, y));
            assertEquals(3, FirstVisit.card(CONTROLS, width, 564 * s, y));
            assertEquals(4, FirstVisit.card(CONTROLS, width, 1356 * s, y));
            assertEquals(-1, FirstVisit.card(CONTROLS, width, 960 * s, y));
            assertEquals(-1, FirstVisit.card(NONE, width, 338 * s, y));
        }
    }

    @Test public void noticeAnimationAndControlPreviewsFollowTheirKeyframes() {
        assertEquals(.8f, FirstVisit.popupScale(0), .0001f);
        assertEquals(1.05f, FirstVisit.popupScale(1 / 6f), .0001f);
        assertEquals(1.10f, FirstVisit.popupScale(1 / 3f), .0001f);
        assertEquals(1, FirstVisit.popupScale(5 / 12f), .0001f);
        assertEquals(.8f, FirstVisit.popupScale(2 + 1 / 6f), .0001f);
        assertEquals(0, FirstVisit.previewPhase(0), 0);
        assertEquals(.125f, FirstVisit.previewPhase(.25f), 0);
        assertEquals(1, FirstVisit.previewPhase(1), 0);
        assertEquals(.125f, FirstVisit.previewPhase(1.75f), 0);
        assertEquals(0, FirstVisit.previewPhase(2), 0);
    }
}
