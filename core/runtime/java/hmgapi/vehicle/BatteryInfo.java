package hmgapi.vehicle;

/** The cluster's shared battery-info reply and request cooldown. */
final class BatteryInfo {
    private static final long INTERVAL_MS = 2000;
    private int[] packet;
    private long receivedAt;
    private long requestedAt = -INTERVAL_MS;

    synchronized void received(int[] values, long now) {
        if (packet == null) {
            System.out.println("vehicle: battery info, first values: " + java.util.Arrays.toString(values));
        }
        packet = values;
        receivedAt = now;
    }

    synchronized void clear() {
        packet = null;
    }

    synchronized int[] fresh(long now) {
        return now - receivedAt < INTERVAL_MS ? packet : null;
    }

    /** Claim the request before calling the cluster, so a failed call also observes the cooldown. */
    synchronized boolean beginRequest(long now) {
        if (fresh(now) != null || now - requestedAt < INTERVAL_MS) return false;
        requestedAt = now;
        return true;
    }

    static int packTempMin(int[] values) {
        // Pack temperature remains usable while the energy and range fields are waking up, except a
        // 0 then: it can't be told from a placeholder, and a false 0 C would read as a cold pack.
        if (!hasData(values) || values[1] < -40 || values[1] > 60) return Integer.MIN_VALUE;
        if (values[2] == 0xffff && values[1] == 0) return Integer.MIN_VALUE;
        return values[1];
    }

    static int rangeKm(int[] values) {
        if (!hasData(values) || values[2] == 0xffff || values[6] < 0 || values[6] >= 0xffff) return -1;
        return values[6];
    }

    /** a CAN database generation below 2: the car's stock apps read its EV signals the older way (-1: not known) */
    static boolean olderCanDb(int generation) {
        return generation >= 0 && generation < 2;
    }

    /**
     * Wh per HEV BMS_EVENERGYCAPA unit, by the car's CAN database generation: 2 from generation 2
     * (E-GMP: 38700 on a 77.4 kWh Ioniq 5) and when it isn't known; 1 below it (the Creta
     * Electric: 51400 on its 51.4 kWh pack; the only car below 2 seen so far).
     */
    static int capacityWhPerUnit(int generation) {
        return olderCanDb(generation) ? 1 : 2;
    }

    /**
     * Wh per BMS_EVENERGYCAPA unit for this reading: the step whose pack agrees with the size
     * the car's remaining energy and SOC imply (impliedWh: ENERGYMAP in 2 Wh steps / SOC; -1
     * when not known), else by generation. Usable energy is below the nominal and well above
     * three quarters of it (E-GMP about 95 %; a Creta Electric's logs 83-94 %), so the two
     * steps part at 1.5 x the raw value: a 51.4 kWh Creta (51400) implies about 46 kWh, a
     * 77.4 kWh Ioniq 5 (38700) about 74. A car below generation 2 whose pack counts in 2 Wh
     * steps reads right this way too.
     */
    static int capacityWhPerUnit(int generation, int nominalRaw, int impliedWh) {
        if (nominalRaw > 0 && impliedWh > 0) {
            return impliedWh < nominalRaw * 3L / 2 ? 1 : 2;
        }
        return capacityWhPerUnit(generation);
    }

    /** the pack size (Wh) ENERGYMAP (2 Wh steps) and DISPLAY_SOC (0.5 % steps) imply; -1 if either isn't read or the SOC is under 10 % (too coarse) */
    static int impliedPackWh(int energyRaw, int socHalf) {
        if (energyRaw <= 0 || energyRaw > 0xfffe || socHalf < 20 || socHalf > 200) return -1;
        return (int) ((long) energyRaw * 2 * 200 / socHalf);
    }

    /**
     * Whether a range the cluster battery info doesn't carry comes from HEV ADDED_DIST_DATC_OFF:
     * below CAN database generation 2, as the Creta Electric's EV app reads it (its cluster
     * battery info's range, energy and SOC bytes are always 0xff). Only a fallback: a car whose
     * cluster sends the range keeps it.
     */
    static boolean rangeFromHev(int generation) {
        return olderCanDb(generation);
    }

    /**
     * The range in HEV ADDED_DIST_DATC_OFF (bits 8-23, km; bits 0-7 are what turning the climate
     * off would add, as the EV app's dte_tot), -1 if unknown: not read, 0, over 1000, or hidden
     * (DISPLAY_DTE_OFF 1).
     */
    static int hevRangeKm(int added, int dteOff) {
        if (added <= 0 || dteOff == 1) return -1;
        int km = (added >> 8) & 0xffff;
        return km > 0 && km <= 1000 ? km : -1;
    }

    private static boolean hasData(int[] values) {
        if (values == null || values.length != 8) return false;
        // The cluster can send an all-zero packet before the BMS has reported after startup.
        for (int value : values) if (value != 0) return true;
        return false;
    }
}
