package com.genius.drivers.progression;

import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;
import com.genius.drivers.vehicles.UpgradeShop;
import com.genius.drivers.vehicles.UpgradeShop.Part;

import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.*;

public final class UpgradeShopTest {
    private static final float EPS = .0001f;
    private static final String RULES = "{schemaVersion:1,credits:10000,gold:13,tickets:3,"
            + "thresholds:[10,100],fuelSeconds:100,refuelCost:200,notificationSeconds:1,"
            + "gauges:{a:{starter:true},b:{starter:true},locked:{currency:CREDITS,cost:100000,powerToWeightRatio:0.2}}}";
    private static final String SETTINGS = "{engine:true,powerToWeightRatio:0.14,performanceClass:5,"
            + "performanceClassOffset:0,turboProfile:0,minSuspensionHeight:0.12,"
            + "suspensionUpgradeScale:2,brakeUpgradeScale:3}";

    private static String tier(int category, int level, int cost, String attributes) {
        return "{type:" + category + ",level:0,cost:0,name:Stock,color:[100,100,100]},"
                + "{type:" + category + ",level:" + level + ",cost:" + cost
                + ",name:Upgrade,color:[10,20,30]" + attributes + "}";
    }

    private static final String LIST = "{schemaVersion:1,cars:{a:" + SETTINGS + ",locked:" + SETTINGS
            + ",b:" + SETTINGS.replace("0.14", "0.7") + "},"
            + "turboProfiles:[{1:{powerIncreasePercentage:50,rpmScale:0.01}}],parts:["
            + tier(1, 1, 5000, "") + "," + tier(2, 1, 100, ",rpmBoost:10") + ","
            + tier(3, 1, 500, ",horsepowerBaseline:20") + ","
            + tier(10, 4, 1000, ",horsepowerBaseline:10,weight:18") + ","
            + tier(11, 3, 200, ",brakeTorque:400,brakePower:0.05") + ","
            + tier(16, 3, 500, ",rideHeightAdjustment:-0.09,spring:60000,damper:3200") + ","
            + tier(17, 4, 100, "") + "]}";

    private static JsonValue vehicle(String id) {
        return new JsonReader().parse("{id:" + id + ",weight:1000,"
                + "controller:{maxMPH:100,useCustomMassIncrease:true,massIncrease:1.5,brakeTorque:1500},"
                + "engine:{horsepower:100,engineTorque:100},physics:{mass:1500,wheels:["
                + "{position:[1,0,1],travel:0.2,spring:50000,damper:2200},"
                + "{position:[1,0,-1],travel:0.25,spring:51000,damper:2300}]},"
                + "drift:{inertiaScale:1.2},upgrade:{totalHorsepower:0,totalTorque:0,"
                + "maxHorsepowerScale:1,minHorsepowerScale:0.5,horsepowerScaleThreshold:100,horsepowerScaleMaxHP:200}}");
    }

    private final Preferences save = PlayerProgressTest.memory();
    private final JsonValue stock = vehicle("a");
    private final JsonValue list = new JsonReader().parse(LIST);
    private UpgradeShop shop;
    private PlayerProgress player;

    @Before public void start() {
        player = new PlayerProgress(save, new JsonReader().parse(RULES));
        shop = new UpgradeShop(save, player, list);
        shop.select(stock);
    }

    private void addAppearance() {
        JsonReader reader=new JsonReader();
        JsonValue wheels=reader.parse("{cars:{a:{},b:{},locked:{}},items:["
                + "{id:0,level:0,name:Stock,cost:0,address:\"\",radius:0},"
                + "{id:1,level:3,name:One,cost:3000,address:first,radius:0.33},"
                + "{id:2,level:3,name:Two,cost:3000,address:second,radius:0.41}]}");
        JsonValue glow=reader.parse("{cars:{a:{},b:{},locked:{}},items:["
                + "{id:0,level:0,name:Stock,key:original,cost:0,tint:[1,1,1,1]},"
                + "{id:1,level:1,name:Teal,key:teal,cost:2000,tint:[0,0.8,1,1]}]}");
        shop=new UpgradeShop(save,player,list,wheels,glow);
        shop.select(stock);
    }

    @Test public void combinedPreviewsNeverChangeTheInstalledCar() {
        addAppearance();
        assertTrue(shop.preview(offer(15)));
        shop.close();
        assertTrue(shop.preview(offer(18)));
        assertSame(offer(15),shop.style(15,true));
        assertSame(offer(18),shop.style(18,true));
        assertNull(shop.style(18,false));
        assertFalse(shop.apply().has("wheelUpgrade"));
        assertEquals(10000,player.credits());
        shop.leaveShowroom();
        assertNull(shop.style(15,true));
        assertNull(shop.style(18,true));
        assertFalse(shop.buy());
    }

    @Test public void sameTierWheelsHaveSeparateOwnershipAndStockResetRestoresPhysics() {
        addAppearance();
        buy(15);
        assertFalse(shop.buy());
        Part other=shop.options(15).get(2);
        assertFalse(shop.owns(other));
        assertTrue(shop.preview(other));
        assertEquals("first",shop.apply().get("wheelUpgrade").getString("address"));
        assertTrue(shop.buy());
        assertEquals(4000,player.credits());
        shop.select(stock);
        assertTrue(shop.owns(offer(15)));
        assertEquals("second",shop.apply().get("wheelUpgrade").getString("address"));
        for (JsonValue w:shop.apply().get("physics").get("wheels")) assertEquals(.41f,w.getFloat("radius"),EPS);
        assertEquals("--",shop.upgradedClass());
        assertTrue(shop.preview(shop.options(15).get(0)));
        shop.select(stock);
        assertFalse(shop.apply().has("wheelUpgrade"));
        assertFalse(stock.get("physics").get("wheels").get(0).has("radius"));
        assertTrue(shop.preview(offer(15)));
        assertEquals(4000,player.credits());
        assertEquals(2,save.getInteger("upgradesPurchased",0));
    }

    @Test public void wheelsCombineWithOtherPartsAndRemainSpecificToOwnedCar() {
        addAppearance();
        buy(15);
        buy(18);
        buy(16);
        shop.select(vehicle("b"));
        assertFalse(shop.owns(offer(15)));
        assertEquals(4800,offer(15).cost);
        assertFalse(shop.apply().has("wheelUpgrade"));
        shop.select(vehicle("locked"));
        assertFalse(shop.preview(offer(18)));
        shop.select(stock);
        JsonValue result=shop.apply();
        assertTrue(result.has("wheelUpgrade"));
        assertEquals(.12f,result.get("physics").get("wheels").get(0).getFloat("travel"),EPS);
        assertEquals(.33f,result.get("physics").get("wheels").get(0).getFloat("radius"),EPS);
        JsonValue parked=shop.showroomVehicle();
        assertFalse(parked.has("wheelUpgrade"));
        assertEquals(.12f,parked.get("physics").get("wheels").get(0).getFloat("travel"),EPS);
        assertFalse(parked.get("physics").get("wheels").get(0).has("radius"));
        assertSame(offer(18),shop.style(18,false));
        assertEquals(0x00ccffff,offer(18).rgba);
    }

    @Test public void tokensMustCoverAnEntirePurchaseAndTakePriority() {
        addAppearance();
        save.putInteger("tokens.a",3200);
        buy(15);
        assertEquals(200,shop.tokens());
        assertEquals(10000,player.credits());
        buy(18);
        assertEquals(200,shop.tokens());
        assertEquals(8000,player.credits());
        assertTrue(player.spendCredits(5150));
        assertTrue(shop.preview(shop.options(15).get(2)));
        assertFalse(shop.buy());
        assertEquals(2850,player.credits());
        assertEquals(200,shop.tokens());
        assertEquals("first",shop.apply().get("wheelUpgrade").getString("address"));
    }

    private Part offer(int category) { return shop.options(category).get(1); }

    private void buy(int category) {
        assertTrue(shop.preview(offer(category)));
        assertTrue(shop.buy());
    }

    @Test public void previewCannotModifyDriveOrStockData() {
        assertEquals("--", shop.upgradedClass());
        assertTrue(shop.preview(offer(1)));
        assertEquals(150f, shop.horsepower(), EPS);
        assertEquals(100f, shop.fittedHorsepower(), EPS);
        assertEquals("--", shop.upgradedClass());
        assertFalse(shop.apply().has("turbo"));
        shop.apply().require("physics").remove("wheels");
        assertTrue(stock.require("physics").has("wheels"));
        shop.close();
        assertEquals(100f, shop.horsepower(), EPS);
        assertFalse(shop.buy());
        assertEquals(10000, player.credits());
    }

    @Test public void previewAddsOnePartAfterInstalledItemsWithoutChangingEquippedStats() {
        buy(10);
        assertEquals(110f, shop.fittedHorsepower(), EPS);
        assertEquals(1018f, shop.fittedWeight(), EPS);
        assertTrue(shop.preview(offer(3)));
        assertEquals(129f, shop.horsepower(), EPS);
        assertEquals(110f, shop.fittedHorsepower(), EPS);
        assertEquals("D", shop.upgradedClass());
        assertTrue(shop.preview(offer(17)));
        assertEquals(828f, shop.weight(), EPS);
        assertEquals(1018f, shop.fittedWeight(), EPS);
        shop.close();
        assertEquals(1018f, shop.weight(), EPS);
    }

    @Test public void equippedPartsSurviveReloadAndCanBeRemovedWithoutPayingAgain() {
        buy(2);
        assertFalse(shop.buy());
        start();
        assertTrue(shop.equipped(offer(2)));
        JsonValue installed = shop.apply().require("upgrade");
        assertEquals(10f, installed.getFloat("rpmBoost"), EPS);
        assertEquals(.1f, installed.getFloat("rpmPercentBoost"), EPS);
        assertTrue(shop.preview(shop.options(2).get(0)));
        assertTrue(shop.owns(offer(2)));
        assertFalse(shop.equipped(offer(2)));
        assertTrue(shop.preview(offer(2)));
        assertTrue(shop.equipped(offer(2)));
        assertEquals(9900, player.credits());
        assertEquals(13, player.gold());
    }

    @Test public void pricingUsesStockClassAndSelectionDoesNotLeakBetweenCars() {
        buy(3);
        Part old = offer(3);
        assertEquals(500, old.cost);
        assertEquals(0x0a141eff, old.rgba);
        shop.select(vehicle("b"));
        assertEquals(800, offer(3).cost);
        assertFalse(shop.owns(offer(3)));
        assertFalse(shop.preview(old));
        assertFalse(shop.buy());
        shop.select(stock);
        assertTrue(shop.equipped(offer(3)));
    }

    @Test public void rejectsLockedVehiclesAndInsufficientCredits() {
        shop.select(vehicle("locked"));
        assertFalse(shop.editable());
        assertFalse(shop.preview(offer(3)));
        assertFalse(shop.buy());
        shop.select(stock);
        assertTrue(player.spendCredits(5001));
        assertTrue(shop.preview(offer(1)));
        assertFalse(shop.buy());
        assertFalse(shop.owns(offer(1)));
        assertEquals(4999, player.credits());
    }

    @Test public void engineRestrictionDoesNotHideChassisParts() {
        JsonValue s = list.require("cars").require("a");
        s.remove("engine");
        s.addChild("engine", new JsonValue(false));
        shop.select(stock);
        assertTrue(shop.options(1).isEmpty());
        assertTrue(shop.options(10).isEmpty());
        assertEquals(2, shop.options(11).size());
    }

    @Test public void engineCalculationUsesLoadOrderAndSamplesTorqueAfterHorsepower() {
        buy(1);
        buy(10);
        buy(3);
        JsonValue car = shop.apply();
        JsonValue u = car.require("upgrade");
        assertEquals(29f, u.getFloat("totalHorsepower"), EPS);
        assertEquals(13.275f, u.getFloat("totalTorque"), EPS);
        assertEquals(14.854921f, u.getFloat("totalMPH"), EPS);
        assertEquals(184.1475f, shop.horsepower(), EPS);
        assertEquals("C", shop.upgradedClass());
        assertEquals(1f, car.require("turbo").getFloat("rpmScale"), EPS);
        assertEquals(.01f, list.require("turboProfiles").get(0).get("1").getFloat("rpmScale"), EPS);
        assertFalse(stock.has("turbo"));
        assertTrue(shop.preview(shop.options(1).get(0)));
        assertFalse(shop.apply().has("turbo"));
        assertEquals(129f, shop.horsepower(), EPS);
    }

    @Test public void reductionUsesBaseWeightAndDoesNotCompoundOnRepeatedApplication() {
        buy(10);
        buy(17);
        assertEquals(828f, shop.weight(), EPS);
        assertEquals(1242f, shop.apply().require("physics").getFloat("mass"), EPS);
        assertEquals(1242f, shop.apply().require("physics").getFloat("mass"), EPS);
        assertEquals(1500f, stock.require("physics").getFloat("mass"), EPS);
    }

    @Test public void suspensionUsesMinimumTravelAndRearSpringAndDamper() {
        buy(16);
        JsonValue car = shop.apply();
        JsonValue wheels = car.require("physics").require("wheels");
        assertEquals(.12f, wheels.get(0).getFloat("travel"), EPS);
        assertEquals(.16f, wheels.get(1).getFloat("travel"), EPS);
        assertEquals(50000f, wheels.get(0).getFloat("spring"), EPS);
        assertEquals(2200f, wheels.get(0).getFloat("damper"), EPS);
        assertEquals(60000f, wheels.get(1).getFloat("spring"), EPS);
        assertEquals(3200f, wheels.get(1).getFloat("damper"), EPS);
        assertEquals(2.4f, car.require("drift").getFloat("inertiaScale"), EPS);
    }

    @Test public void brakeUpgradeTotalsRemainSeparateFromStockBrakeTorque() {
        buy(11);
        JsonValue car = shop.apply();
        assertEquals(400, car.require("upgrade").getFloat("brakeTorque"), EPS);
        assertEquals(.05f, car.require("upgrade").getFloat("brakePower"), EPS);
        assertTrue(car.require("upgrade").getBoolean("driftBrakes"));
        assertEquals(1500, car.require("controller").getFloat("brakeTorque"), EPS);
    }
}
