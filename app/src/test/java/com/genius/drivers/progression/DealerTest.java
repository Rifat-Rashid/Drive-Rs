package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.physics.VehicleState;
import org.junit.Test;

import static org.junit.Assert.*;

public final class DealerTest {
    private static final JsonValue DATA = new JsonReader().parse(
            "{schemaVersion:1,credits:5000,gold:10,tickets:15,thresholds:[423,872,1347,1851],"
            + "fuelSeconds:360,refuelCost:1000,notificationSeconds:1,gauges:{"
            + "starter:{starter:true,fuelTankSize:1,currentFuelLevel:1,milesPerGallon:4},"
            + "red:{currency:CREDITS,cost:5000,powerToWeightRatio:0.18,fuelTankSize:1,"
            + "currentFuelLevel:1,milesPerGallon:4},"
            + "blue:{currency:GOLD,cost:10,powerToWeightRatio:0.25,fuelTankSize:2,"
            + "currentFuelLevel:1,milesPerGallon:4},"
            + "more:{currency:CREDITS,cost:5001,powerToWeightRatio:0.5},"
            + "extra:{currency:GOLD,cost:11,powerToWeightRatio:0.5},"
            + "unsupported:{currency:OTHER,cost:1,powerToWeightRatio:0.1},"
            + "invalid:{currency:CREDITS,cost:0,powerToWeightRatio:0.5}}}");

    private final Preferences preferences = PlayerProgressTest.memory();
    private final PlayerProgress player = new PlayerProgress(preferences, DATA);
    private final VehicleState state = new VehicleState(4);

    @Test public void testGarageDoesNotSpendOrGrantOwnershipToTheSave() {
        player.enableTestGarage();
        for (String id:new String[]{"starter","red","blue","more","extra"}) {
            assertTrue(player.owns(id));
            assertFalse(player.canBuy(id));
            assertFalse(player.buyCar(id));
        }
        assertFalse(player.owns("unsupported"));
        assertFalse(player.owns("invalid"));
        assertTrue(player.beginDrive("red",state));
        player.save();
        PlayerProgress normal=new PlayerProgress(preferences,DATA);
        assertTrue(normal.owns("starter"));
        assertFalse(normal.owns("red"));
        assertFalse(normal.owns("blue"));
        assertEquals(5000,normal.credits());
        assertEquals(10,normal.gold());
        assertEquals(0,normal.xp());
        assertFalse(preferences.contains("owned.red"));
    }

    @Test public void startersWorkWithoutOptionalDealerAssets() {
        PlayerProgress starters = new PlayerProgress(preferences, DATA, false);
        assertTrue(starters.owns("starter"));
        assertTrue(starters.beginDrive("starter", state));
        assertEquals(0, starters.price("starter"));
        assertEquals(PlayerProgress.Currency.NONE, starters.currency("starter"));
        assertFalse(starters.buyCar("starter"));
        assertFalse(starters.buyCar("red"));
        assertFalse(starters.beginDrive("red", state));
        assertEquals(5000, starters.credits());
    }

    @Test public void previewAndUnsupportedIdsCannotDriveOrEnterTracking() {
        assertFalse(player.beginDrive("red", state));
        state.x = 500;
        player.step(state, null);
        assertEquals(0, player.totalMiles(), 0);
        for (String id : new String[] {null, "", "unknown", "unsupported", "invalid", "Red"}) {
            assertFalse(player.owns(id));
            assertFalse(player.buyCar(id));
            assertFalse(player.beginDrive(id, state));
            assertEquals(-1, player.price(id));
            assertEquals(PlayerProgress.Currency.NONE, player.currency(id));
        }
        assertFalse(player.buyCar("more"));
        assertFalse(player.buyCar("extra"));
        assertEquals(5000, player.credits());
        assertEquals(10, player.gold());
        assertEquals(0, player.xp());
        assertEquals(15, player.tickets());
    }

    @Test public void explicitCreditPurchasePersistsOnlySelectedVehicleAndCorrectBalance() {
        preferences.putInteger("zoom", 3);
        assertTrue(player.canBuy("red"));
        assertEquals(5000, player.price("red"));
        assertEquals(PlayerProgress.Currency.CREDITS, player.currency("red"));
        assertFalse(player.owns("red"));
        assertTrue(player.buyCar("red"));
        assertTrue(player.beginDrive("red", state));
        assertFalse(player.canBuy("red"));
        assertFalse(player.buyCar("red"));
        PlayerProgress restored = new PlayerProgress(preferences, DATA);
        assertTrue(restored.owns("red"));
        assertFalse(restored.owns("blue"));
        assertTrue(restored.owns("starter"));
        assertFalse(restored.buyCar("red"));
        assertEquals(0, restored.credits());
        assertEquals(10, restored.gold());
        assertEquals(15, restored.tickets());
        assertEquals(1000, restored.xp());
        assertEquals(2, restored.level());
        assertEquals(3, preferences.getInteger("zoom", 0));
    }

    @Test public void goldNeverSpendsCreditsAndDuplicateBuyDoesNotGrantXp() {
        assertEquals(PlayerProgress.Currency.GOLD, player.currency("blue"));
        assertTrue(player.buyCar("blue"));
        PlayerProgress restored = new PlayerProgress(preferences, DATA);
        assertFalse(restored.buyCar("blue"));
        assertTrue(restored.beginDrive("blue", state));
        assertEquals(.5f, restored.gaugeFraction(), 0);
        assertEquals(5000, restored.credits());
        assertEquals(0, restored.gold());
        assertEquals(15, restored.tickets());
        assertEquals(2000, restored.xp());
    }

    @Test public void powerToWeightThresholdsAreStrict() {
        float[] bounds = {.14f, .20f, .25f, .45f, .9f};
        int[] awards = {500, 1000, 2000, 5000, 10000, 25000};
        for (int i = 0; i < bounds.length; i++) {
            assertEquals(awards[i], PlayerProgress.purchaseXp(bounds[i]));
            assertEquals(awards[i+1], PlayerProgress.purchaseXp(Math.nextUp(bounds[i])));
        }
    }
}
