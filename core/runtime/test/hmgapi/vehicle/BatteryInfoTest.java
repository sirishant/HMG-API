package hmgapi.vehicle;

/** Simulates cluster replies and overlapping reads on an elapsed-realtime clock. */
public final class BatteryInfoTest {
    private static void check(String message, boolean ok) {
        if (!ok) throw new AssertionError(message);
        System.out.println("ok    " + message);
    }

    public static void main(String[] args) {
        BatteryInfo info = new BatteryInfo();
        check("nominal capacity in 2 Wh steps from CAN database generation 2 (E-GMP)", BatteryInfo.capacityWhPerUnit(2) == 2 && BatteryInfo.capacityWhPerUnit(3) == 2);
        check("in 1 Wh steps below it (the Creta Electric)", BatteryInfo.capacityWhPerUnit(1) == 1 && BatteryInfo.capacityWhPerUnit(0) == 1);
        check("generation not known: as E-GMP", BatteryInfo.capacityWhPerUnit(-1) == 2 && !BatteryInfo.rangeFromHev(-1));
        check("steps by energy and SOC: a Creta (51400, about 46 kWh usable) is 1 Wh", BatteryInfo.capacityWhPerUnit(-1, 51400, 46144) == 1
                && BatteryInfo.capacityWhPerUnit(2, 51400, 42490) == 1);
        check("an Ioniq 5 (38700, about 74 kWh) is 2 Wh, even below generation 2", BatteryInfo.capacityWhPerUnit(1, 38700, 74000) == 2);
        check("energy not known: by generation", BatteryInfo.capacityWhPerUnit(1, 51400, -1) == 1 && BatteryInfo.capacityWhPerUnit(2, 38700, -1) == 2);
        check("implied size: 17800 x 2 Wh at 76 % is 46.8 kWh", BatteryInfo.impliedPackWh(17800, 152) == 46842);
        check("implied size: not known under 10 % or unread", BatteryInfo.impliedPackWh(17800, 19) == -1
                && BatteryInfo.impliedPackWh(-1, 152) == -1 && BatteryInfo.impliedPackWh(0xffff, 152) == -1);
        check("range from HEV only below generation 2", BatteryInfo.rangeFromHev(1) && BatteryInfo.rangeFromHev(0) && !BatteryInfo.rangeFromHev(2));
        // values logged by the Creta's EV app next to its dte_cur / dte_tot: 46082 -> 180 / 182, 72465 -> 283 / 300
        check("HEV range: bits 8-23", BatteryInfo.hevRangeKm(46082, 0) == 180 && BatteryInfo.hevRangeKm(72465, 0) == 283);
        check("HEV range: DISPLAY_DTE_OFF not read doesn't hide it", BatteryInfo.hevRangeKm(65544, -1) == 256);
        check("HEV range: hidden while DISPLAY_DTE_OFF is 1", BatteryInfo.hevRangeKm(72465, 1) == -1);
        check("HEV range: unknown when not read, 0 km or over 1000 km", BatteryInfo.hevRangeKm(-1, 0) == -1
                && BatteryInfo.hevRangeKm(0x7f, 0) == -1 && BatteryInfo.hevRangeKm(1001 << 8, 0) == -1);
        check("first battery-info request is sent", info.beginRequest(0));
        check("a second reader shares the in-flight request", !info.beginRequest(0));
        check("a timeout does not allow a request within 2 s", !info.beginRequest(1999));
        check("request can be retried after 2 s", info.beginRequest(2000));

        int[] warm = { 80, 32, 0xffff, 0, 0, 0, 0, 0 };
        info.received(warm, 2400);
        check("range and temperature can read the same reply", info.fresh(2400) == warm);
        check("unknown usable energy preserves a valid pack temperature", BatteryInfo.packTempMin(warm) == 32);
        check("unknown usable energy suppresses wake-up range", BatteryInfo.rangeKm(warm) == -1);
        int[] wakeZero = { 80, 0, 0xffff, 0, 0, 0, 0, 0 };
        check("a wake-up packet's 0 C (maybe a placeholder) is no reading", BatteryInfo.packTempMin(wakeZero) == Integer.MIN_VALUE);
        check("cached reply is reused for 2 s", !info.beginRequest(4399));
        check("expired reply triggers a new request", info.fresh(4400) == null && info.beginRequest(4400));

        int[] invalidTemperature = { 80, 127, 20000, 0, 0, 0, 240, 0 };
        check("out-of-bounds temperature is unavailable", BatteryInfo.packTempMin(invalidTemperature) == Integer.MIN_VALUE);
        check("out-of-bounds temperature preserves valid range", BatteryInfo.rangeKm(invalidTemperature) == 240);
        int[] startup = new int[8];
        check("all-zero startup packet has no temperature or range",
                BatteryInfo.packTempMin(startup) == Integer.MIN_VALUE && BatteryInfo.rangeKm(startup) == -1);
        int[] depleted = { 0, 12, 0, 0, 0, 0, 0, 0 };
        check("valid zero range and pack temperature survive an empty battery",
                BatteryInfo.rangeKm(depleted) == 0 && BatteryInfo.packTempMin(depleted) == 12);

        info.received(depleted, 4500);
        info.clear();
        check("wake discards the previous reply", info.fresh(4600) == null);
    }
}
