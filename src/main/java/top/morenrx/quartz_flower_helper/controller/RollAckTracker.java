package top.morenrx.quartz_flower_helper.controller;

import java.util.function.DoubleSupplier;

/**
 * Pure protocol state machine and math validator for single-flight Magic Quartz Flower rerolls.
 * Keeps no Minecraft client runtime dependencies so it can be unit tested directly.
 */
public class RollAckTracker {
    public static final int MATERIAL_ONLY_ACK_DELAY_TICKS = 2;
    public static final long MATERIAL_ONLY_ACK_MIN_MS = 85L;
    public static final int CREATIVE_WATCHDOG_TICKS = 10;
    public static final int SURVIVAL_WATCHDOG_TICKS = 200;
    public static final int ROLLBACK_RECOVERY_TICKS = 6;

    public enum PacketAction {
        NONE,
        COMPLETE_ROLL
    }

    public enum TickAction {
        NONE,
        SCHEDULE_DRAIN_PROBE,
        COMPLETE_SAME_RESULT_ROLL,
        WATCHDOG_TIMEOUT
    }

    private boolean awaitingResponse = false;
    private boolean creativeMode = false;
    private int inFlightEpoch = 0;
    private int expectedFlowerMenuSlot = -1;
    private int expectedMaterialSlot = -1;
    private int requiredMaterialCount = -1;
    private int expectedMaterialCount = -1;
    private String expectedFlowerFingerprint = null;
    private boolean materialAckReceived = false;
    private int materialAckTicks = 0;
    private long materialAckTimeMs = 0L;
    private boolean drainGateOpen = false;
    private boolean drainProbeScheduled = false;
    private int watchdogTimer = 0;

    public static boolean hasReachableNonZeroIntegerPercent(double minPercent, double maxPercent, int maxLimit) {
        if (!Double.isFinite(minPercent) || !Double.isFinite(maxPercent)) {
            return false;
        }
        double low = Math.min(minPercent, maxPercent);
        double high = Math.max(minPercent, maxPercent);
        if (maxLimit > 0) {
            low = Math.max(low, -maxLimit);
            high = Math.min(high, maxLimit);
        }
        int minInt = (int) Math.ceil(low);
        int maxInt = (int) Math.floor(high);
        if (minInt > maxInt) {
            return false;
        }
        return !(minInt == 0 && maxInt == 0);
    }

    public static double roundModifierPercent(double rawAmount) {
        return Math.round(rawAmount * 1000000.0) / 10000.0;
    }

    /**
     * Picks a non-zero percentage within [minPercent, maxPercent] for Creative Ctrl+Right-Click direct NBT application.
     * Prefers uniform non-zero integers when available; falls back to 0.01% steps for narrow decimal-only intervals.
     */
    public static Double pickRandomCreativePercent(double minPercent, double maxPercent, DoubleSupplier unitRandom) {
        if (!Double.isFinite(minPercent) || !Double.isFinite(maxPercent)) {
            return null;
        }
        double low = Math.min(minPercent, maxPercent);
        double high = Math.max(minPercent, maxPercent);
        if (Math.abs(low) > 100000.0 || Math.abs(high) > 100000.0) {
            return null;
        }
        if (low == 0.0 && high == 0.0) {
            return null;
        }

        double u = unitRandom != null ? unitRandom.getAsDouble() : Math.random();
        if (!Double.isFinite(u) || u < 0.0) u = 0.0;
        if (u >= 1.0) u = Math.nextDown(1.0);

        long minInt = (long) Math.ceil(low);
        long maxInt = (long) Math.floor(high);
        if (maxInt >= minInt) {
            boolean includesZero = minInt <= 0L && maxInt >= 0L;
            long count = (maxInt - minInt + 1L) - (includesZero ? 1L : 0L);
            if (count > 0L) {
                long offset = Math.min(count - 1L, (long) Math.floor(u * count));
                long chosen = minInt + offset;
                if (includesZero && chosen >= 0L) {
                    chosen++;
                }
                return (double) chosen;
            }
        }

        long minHundredths = (long) Math.ceil(low * 100.0 - 1e-9);
        long maxHundredths = (long) Math.floor(high * 100.0 + 1e-9);
        if (maxHundredths >= minHundredths) {
            boolean includesZero = minHundredths <= 0L && maxHundredths >= 0L;
            long count = (maxHundredths - minHundredths + 1L) - (includesZero ? 1L : 0L);
            if (count > 0L) {
                long offset = Math.min(count - 1L, (long) Math.floor(u * count));
                long chosen = minHundredths + offset;
                if (includesZero && chosen >= 0L) {
                    chosen++;
                }
                return chosen / 100.0;
            }
        }

        double fallback = low + u * (high - low);
        if (fallback == 0.0) {
            fallback = low != 0.0 ? low : high;
        }
        return fallback;
    }

    public static int computeDrawnCount(int rawAllEffectCount) {
        return Math.max(0, rawAllEffectCount - 1);
    }

    public static int computePoolDivisor(int rawAllEffectCount) {
        return Math.max(1, (Math.max(1, rawAllEffectCount) + 1) / 2);
    }

    public void reset() {
        inFlightEpoch++;
        awaitingResponse = false;
        creativeMode = false;
        expectedFlowerMenuSlot = -1;
        expectedMaterialSlot = -1;
        requiredMaterialCount = -1;
        expectedMaterialCount = -1;
        expectedFlowerFingerprint = null;
        materialAckReceived = false;
        materialAckTicks = 0;
        materialAckTimeMs = 0L;
        drainGateOpen = false;
        drainProbeScheduled = false;
        watchdogTimer = 0;
    }

    public void beginRoll(
            boolean creativeMode,
            int flowerMenuSlot,
            String flowerFingerprint,
            int materialSlot,
            int requiredMaterialCount,
            int expectedMaterialCount
    ) {
        inFlightEpoch++;
        this.awaitingResponse = true;
        this.creativeMode = creativeMode;
        this.expectedFlowerMenuSlot = flowerMenuSlot;
        this.expectedFlowerFingerprint = flowerFingerprint;
        this.expectedMaterialSlot = creativeMode ? -1 : materialSlot;
        this.requiredMaterialCount = creativeMode ? -1 : requiredMaterialCount;
        this.expectedMaterialCount = creativeMode ? -1 : expectedMaterialCount;
        this.materialAckReceived = false;
        this.materialAckTicks = 0;
        this.materialAckTimeMs = 0L;
        this.drainGateOpen = false;
        this.drainProbeScheduled = false;
        this.watchdogTimer = 0;
    }

    public boolean isAwaitingResponse() {
        return awaitingResponse;
    }

    public boolean isCreativeMode() {
        return creativeMode;
    }

    public int getInFlightEpoch() {
        return inFlightEpoch;
    }

    public int getExpectedFlowerMenuSlot() {
        return expectedFlowerMenuSlot;
    }

    public int getExpectedMaterialSlot() {
        return expectedMaterialSlot;
    }

    public boolean isMaterialAckReceived() {
        return materialAckReceived;
    }

    public int getWatchdogTimer() {
        return watchdogTimer;
    }

    public String getExpectedFlowerFingerprint() {
        return expectedFlowerFingerprint;
    }

    public boolean matchesExpectedMaterial(boolean isExpectedItemOrEmpty, int count) {
        if (expectedMaterialSlot < 0 || expectedMaterialCount < 0) return false;
        if (expectedMaterialCount == 0) {
            return isExpectedItemOrEmpty && count == 0;
        }
        return isExpectedItemOrEmpty && count == expectedMaterialCount;
    }

    public void onMaterialSlotPacket(int slot, boolean isExpectedItemOrEmpty, int count, long nowMs) {
        if (!awaitingResponse || creativeMode || slot != expectedMaterialSlot) {
            return;
        }
        if (matchesExpectedMaterial(isExpectedItemOrEmpty, count)) {
            if (!materialAckReceived) {
                materialAckReceived = true;
                materialAckTicks = 0;
                materialAckTimeMs = nowMs;
                drainGateOpen = false;
                drainProbeScheduled = false;
            }
            watchdogTimer = 0;
            return;
        }

        // If the server sent back an insufficient or mismatched material stack before any ACK,
        // the client's same-tick QUICK_MOVE was rolled back and the roll button did not execute.
        if (!materialAckReceived && (!isExpectedItemOrEmpty || count < requiredMaterialCount)) {
            int fastForward = SURVIVAL_WATCHDOG_TICKS - ROLLBACK_RECOVERY_TICKS;
            if (watchdogTimer < fastForward) {
                watchdogTimer = fastForward;
            }
        }
    }

    public PacketAction onFlowerSlotPacket(int slot, String flowerFingerprint) {
        if (!awaitingResponse || slot != expectedFlowerMenuSlot) {
            return PacketAction.NONE;
        }
        boolean changed = expectedFlowerFingerprint != null && !expectedFlowerFingerprint.equals(flowerFingerprint);
        if (creativeMode) {
            return changed ? PacketAction.COMPLETE_ROLL : PacketAction.NONE;
        }

        // Material-First Gate: broadcastChanges() always emits Slot 0/1 before hotbar Slots 30..38.
        // Any flower update arriving before this round's material ACK belongs to an earlier resync.
        if (!materialAckReceived) {
            expectedFlowerFingerprint = flowerFingerprint;
            return PacketAction.NONE;
        }

        return changed ? PacketAction.COMPLETE_ROLL : PacketAction.NONE;
    }

    public PacketAction onContainerContentPacket(
            boolean hasMaterialSlot,
            boolean isExpectedMaterialOrEmpty,
            int materialCount,
            boolean hasFlowerSlot,
            String flowerFingerprint,
            long nowMs
    ) {
        if (!awaitingResponse) {
            return PacketAction.NONE;
        }
        if (!creativeMode && hasMaterialSlot) {
            onMaterialSlotPacket(expectedMaterialSlot, isExpectedMaterialOrEmpty, materialCount, nowMs);
        }
        if (hasFlowerSlot) {
            return onFlowerSlotPacket(expectedFlowerMenuSlot, flowerFingerprint);
        }
        return PacketAction.NONE;
    }

    public void onPacketQueueDrained(int epoch) {
        if (awaitingResponse && this.inFlightEpoch == epoch) {
            this.drainGateOpen = true;
            this.drainProbeScheduled = false;
        }
    }

    public TickAction onScreenTick(long nowMs) {
        if (!awaitingResponse) {
            return TickAction.NONE;
        }
        if (!creativeMode && materialAckReceived) {
            if (drainGateOpen) {
                drainGateOpen = false;
                materialAckTicks++;
                if (materialAckTicks >= MATERIAL_ONLY_ACK_DELAY_TICKS
                        && (nowMs - materialAckTimeMs) >= MATERIAL_ONLY_ACK_MIN_MS) {
                    return TickAction.COMPLETE_SAME_RESULT_ROLL;
                }
            }
            if (!drainProbeScheduled) {
                drainProbeScheduled = true;
                return TickAction.SCHEDULE_DRAIN_PROBE;
            }
            return TickAction.NONE;
        }

        watchdogTimer++;
        int timeout = creativeMode ? CREATIVE_WATCHDOG_TICKS : SURVIVAL_WATCHDOG_TICKS;
        if (watchdogTimer >= timeout) {
            return TickAction.WATCHDOG_TIMEOUT;
        }
        return TickAction.NONE;
    }
}
