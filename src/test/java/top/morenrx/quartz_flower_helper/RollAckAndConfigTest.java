package top.morenrx.quartz_flower_helper;

import com.google.gson.Gson;
import com.google.gson.reflect.TypeToken;
import org.junit.jupiter.api.Test;
import top.morenrx.quartz_flower_helper.config.AutoRollConfig;
import top.morenrx.quartz_flower_helper.controller.RollAckTracker;
import top.morenrx.quartz_flower_helper.controller.RollAckTracker.PacketAction;
import top.morenrx.quartz_flower_helper.controller.RollAckTracker.TickAction;

import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class RollAckAndConfigTest {

    @Test
    void survivalNormalFlowCompletesImmediatelyAfterMaterialAndFlower() {
        RollAckTracker tracker = new RollAckTracker();
        tracker.beginRoll(false, 30, "flower|1|old", 1, 4, 60);

        tracker.onMaterialSlotPacket(1, true, 60, 1000L);
        assertTrue(tracker.isMaterialAckReceived());

        PacketAction action = tracker.onFlowerSlotPacket(30, "flower|1|new");
        assertEquals(PacketAction.COMPLETE_ROLL, action);
    }

    @Test
    void survivalSameResultSurvivesCatchUpTicksAndRequiresTwoQueueDrainsAndMinElapsedMs() {
        RollAckTracker tracker = new RollAckTracker();
        tracker.beginRoll(false, 30, "flower|1|same", 1, 4, 60);

        tracker.onMaterialSlotPacket(1, true, 60, 1000L);
        assertTrue(tracker.isMaterialAckReceived());

        // First tick schedules drain probe #1
        assertEquals(TickAction.SCHEDULE_DRAIN_PROBE, tracker.onScreenTick(1000L));
        int epoch = tracker.getInFlightEpoch();

        // Catch-up ticks within the same frame must not advance or complete early
        for (int i = 0; i < 5; i++) {
            assertEquals(TickAction.NONE, tracker.onScreenTick(1001L + i));
        }

        // First queue drain runs on next frame -> tick increments to 1 and schedules probe #2
        tracker.onPacketQueueDrained(epoch);
        assertEquals(TickAction.SCHEDULE_DRAIN_PROBE, tracker.onScreenTick(1050L));

        // More catch-up ticks while probe #2 is still pending -> must stay NONE
        assertEquals(TickAction.NONE, tracker.onScreenTick(1051L));

        // Second queue drain before 85ms elapsed -> consumes drain #2, schedules probe #3
        tracker.onPacketQueueDrained(epoch);
        assertEquals(TickAction.SCHEDULE_DRAIN_PROBE, tracker.onScreenTick(1060L));

        // Third queue drain after >= 85ms elapsed -> safely completes same-result roll
        tracker.onPacketQueueDrained(epoch);
        assertEquals(TickAction.COMPLETE_SAME_RESULT_ROLL, tracker.onScreenTick(1090L));
    }

    @Test
    void materialFirstGateBlocksDelayedFlowerPacketFromPreviousRound() {
        RollAckTracker tracker = new RollAckTracker();
        tracker.beginRoll(false, 30, "flower|1|round0", 1, 4, 60);

        // Delayed QFHelper2 arrives BEFORE current round's material ACK
        PacketAction delayed = tracker.onFlowerSlotPacket(30, "flower|1|round1_delayed");
        assertEquals(PacketAction.NONE, delayed);
        assertEquals("flower|1|round1_delayed", tracker.getExpectedFlowerFingerprint());
        assertFalse(tracker.isMaterialAckReceived());

        // Current round's material ACK arrives, followed by current round's flower packet
        tracker.onMaterialSlotPacket(1, true, 60, 2000L);
        assertTrue(tracker.isMaterialAckReceived());
        assertEquals(PacketAction.NONE, tracker.onFlowerSlotPacket(30, "flower|1|round1_delayed"));
        assertEquals(PacketAction.COMPLETE_ROLL, tracker.onFlowerSlotPacket(30, "flower|1|round2"));
    }

    @Test
    void setContentPacketRespectsMaterialFirstGate() {
        RollAckTracker tracker = new RollAckTracker();
        tracker.beginRoll(false, 30, "flower|1|old", 1, 4, 60);

        // Resync packet from QUICK_MOVE still has 64 items (not consumed to 60 yet)
        PacketAction preConsume = tracker.onContainerContentPacket(true, true, 64, true, "flower|1|stale_change", 1000L);
        assertEquals(PacketAction.NONE, preConsume);
        assertFalse(tracker.isMaterialAckReceived());

        // Full sync packet after button click shows 60 items and new flower
        PacketAction postConsume = tracker.onContainerContentPacket(true, true, 60, true, "flower|1|new_roll", 1050L);
        assertEquals(PacketAction.COMPLETE_ROLL, postConsume);
    }

    @Test
    void quickMoveRollbackFastForwardsWatchdogToSixTicks() {
        RollAckTracker tracker = new RollAckTracker();
        tracker.beginRoll(false, 30, "flower|1|old", 1, 4, 60);

        // Server rejects QUICK_MOVE and sends slot count = 0 (< required 4)
        tracker.onMaterialSlotPacket(1, true, 0, 1000L);
        assertFalse(tracker.isMaterialAckReceived());

        for (int i = 0; i < RollAckTracker.ROLLBACK_RECOVERY_TICKS - 1; i++) {
            assertEquals(TickAction.NONE, tracker.onScreenTick(1000L + i * 50L));
        }
        assertEquals(TickAction.WATCHDOG_TIMEOUT, tracker.onScreenTick(1300L));
    }

    @Test
    void mathValidatorsAndConfigNormalizationWorkCorrectly() {
        assertFalse(RollAckTracker.hasReachableNonZeroIntegerPercent(0.0, 0.0, 16));
        assertFalse(RollAckTracker.hasReachableNonZeroIntegerPercent(-0.5, 0.5, 16));
        assertFalse(RollAckTracker.hasReachableNonZeroIntegerPercent(0.1, 0.9, 16));
        assertFalse(RollAckTracker.hasReachableNonZeroIntegerPercent(15.2, 15.8, 16));
        assertFalse(RollAckTracker.hasReachableNonZeroIntegerPercent(Double.NaN, 5.0, 16));
        assertFalse(RollAckTracker.hasReachableNonZeroIntegerPercent(20.0, 25.0, 16));

        assertTrue(RollAckTracker.hasReachableNonZeroIntegerPercent(14.0, 14.0, 16));
        assertTrue(RollAckTracker.hasReachableNonZeroIntegerPercent(-16.0, 0.0, 16));
        assertTrue(RollAckTracker.hasReachableNonZeroIntegerPercent(0.0, 16.0, 16));
        assertTrue(RollAckTracker.hasReachableNonZeroIntegerPercent(1.5, 2.5, 16));

        assertEquals(14.0, RollAckTracker.roundModifierPercent(0.14));
        assertEquals(-14.0, RollAckTracker.roundModifierPercent(-0.14));
        assertEquals(7.0, RollAckTracker.roundModifierPercent(0.07));
        assertEquals(-7.0, RollAckTracker.roundModifierPercent(-0.07));

        assertEquals(0, RollAckTracker.computeDrawnCount(0));
        assertEquals(0, RollAckTracker.computeDrawnCount(1));
        assertEquals(1, RollAckTracker.computeDrawnCount(2));
        assertEquals(1, RollAckTracker.computePoolDivisor(0));
        assertEquals(1, RollAckTracker.computePoolDivisor(1));
        assertEquals(1, RollAckTracker.computePoolDivisor(2));
        assertEquals(2, RollAckTracker.computePoolDivisor(3));

        AutoRollConfig cfg = new AutoRollConfig();
        cfg.minAttrPercent = 12.0;
        cfg.maxAttrPercent = 5.0;
        cfg.rollIntervalTicks = 99;
        cfg.provideEffectFilterType = -3;
        cfg.immuneEffectFilterType = 9;
        cfg.selectedMods = new HashSet<>(Set.of(" Minecraft ", "bad mod!", "enigmaticaddons"));
        cfg.selectedAttributes = new HashSet<>(Set.of("minecraft:generic.attack_damage", "INVALID KEY"));
        cfg.normalize();

        assertEquals(5.0, cfg.minAttrPercent);
        assertEquals(12.0, cfg.maxAttrPercent);
        assertEquals(20, cfg.rollIntervalTicks);
        assertEquals(0, cfg.provideEffectFilterType);
        assertEquals(2, cfg.immuneEffectFilterType);
        assertEquals(Set.of("minecraft", "enigmaticaddons"), cfg.selectedMods);
        assertEquals(Set.of("minecraft:generic.attack_damage"), cfg.selectedAttributes);
    }

    @Test
    void creativeDirectPercentPickerRespectsBoundsAndSkipsZero() {
        assertNull(RollAckTracker.pickRandomCreativePercent(0.0, 0.0, () -> 0.5));
        assertNull(RollAckTracker.pickRandomCreativePercent(Double.NaN, 5.0, () -> 0.5));
        assertNull(RollAckTracker.pickRandomCreativePercent(1.0, 200000.0, () -> 0.5));

        assertEquals(16.0, RollAckTracker.pickRandomCreativePercent(16.0, 16.0, () -> 0.0));
        assertEquals(16.0, RollAckTracker.pickRandomCreativePercent(16.0, 16.0, () -> 0.999));

        // Inverted [16, 1] picks from [1..16]
        assertEquals(1.0, RollAckTracker.pickRandomCreativePercent(16.0, 1.0, () -> 0.0));
        assertEquals(16.0, RollAckTracker.pickRandomCreativePercent(16.0, 1.0, () -> 0.999));

        // [-2, 2] has 4 non-zero integers: -2, -1, 1, 2 (0 is skipped)
        assertEquals(-2.0, RollAckTracker.pickRandomCreativePercent(-2.0, 2.0, () -> 0.0));
        assertEquals(-1.0, RollAckTracker.pickRandomCreativePercent(-2.0, 2.0, () -> 0.25));
        assertEquals(1.0, RollAckTracker.pickRandomCreativePercent(-2.0, 2.0, () -> 0.5));
        assertEquals(2.0, RollAckTracker.pickRandomCreativePercent(-2.0, 2.0, () -> 0.999));

        // Decimal-only ranges work in Creative mode while still skipping 0
        assertEquals(12.5, RollAckTracker.pickRandomCreativePercent(12.5, 12.5, () -> 0.5));
        Double smallVal = RollAckTracker.pickRandomCreativePercent(-0.5, 0.5, () -> 0.5);
        assertNotNull(smallVal);
        assertNotEquals(0.0, smallVal);
        assertTrue(smallVal >= -0.5 && smallVal <= 0.5);
    }

    @Test
    void localizationFilesAreSymmetricAndCoverAllSourceKeys() throws IOException {
        Path langDir = Path.of("src/main/resources/assets/quartz_flower_helper/lang");
        Gson gson = new Gson();
        Type mapType = new TypeToken<Map<String, String>>() {}.getType();

        Map<String, String> zh = gson.fromJson(Files.readString(langDir.resolve("zh_cn.json"), StandardCharsets.UTF_8), mapType);
        Map<String, String> en = gson.fromJson(Files.readString(langDir.resolve("en_us.json"), StandardCharsets.UTF_8), mapType);

        assertNotNull(zh);
        assertNotNull(en);
        assertEquals(zh.keySet(), en.keySet(), "zh_cn.json and en_us.json must have identical keys");

        Pattern keyPattern = Pattern.compile("\"(quartz_flower_helper\\.[a-z0-9_.]+)\"");
        Set<String> referencedKeys = new HashSet<>();
        try (Stream<Path> paths = Files.walk(Path.of("src/main/java"))) {
            for (Path p : paths.filter(Files::isRegularFile).toList()) {
                String content = Files.readString(p, StandardCharsets.UTF_8);
                Matcher m = keyPattern.matcher(content);
                while (m.find()) {
                    String key = m.group(1);
                    if (!key.endsWith(".json")) {
                        referencedKeys.add(key);
                    }
                }
            }
        }

        assertFalse(referencedKeys.isEmpty());
        for (String key : referencedKeys) {
            assertTrue(zh.containsKey(key), "Missing key in zh_cn.json: " + key);
            assertTrue(en.containsKey(key), "Missing key in en_us.json: " + key);
        }
        assertEquals(referencedKeys, zh.keySet(), "Unused or missing keys detected in zh_cn.json");
    }
}
