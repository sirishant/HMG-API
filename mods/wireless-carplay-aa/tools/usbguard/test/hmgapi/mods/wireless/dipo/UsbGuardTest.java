package hmgapi.mods.wireless.dipo;

public final class UsbGuardTest {
    static int fail, checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fail++;
            System.out.println("FAIL  " + what);
        }
    }

    static String skip(int bits) {
        return UsbGuard.skip((bits & 1) != 0, (bits & 2) != 0, (bits & 4) != 0, (bits & 8) != 0, (bits & 16) != 0);
    }

    public static void main(String[] a) {
        // the drive logs' case (29 Nov 01:40:51, 23 Nov 22:01:53): the bridge's Bluetooth start, no session yet
        check("wireless CarPlay start (no cable)".equals(UsbGuard.skip(false, true, false, false, true)),
                "Bluetooth start, DiPO on the Bluetooth session: skipped, said as the start");
        check("wireless CarPlay start (no cable)".equals(UsbGuard.skip(false, true, false, false, false)),
                "Bluetooth start before DiPO saw the session: skipped");
        check("wireless CarPlay session (no cable)".equals(UsbGuard.skip(false, false, true, false, false)),
                "iAP2 in the CarPlay channel: skipped");
        check("wireless CarPlay session (no cable)".equals(UsbGuard.skip(false, false, false, true, false)),
                "CarPlay over Wi-Fi up: skipped");
        check("DiPO's iAP2 session is the Bluetooth one (no cable)".equals(UsbGuard.skip(false, false, false, false, true)),
                "the start ended but DiPO still holds the Bluetooth session: skipped");

        // DiPO's own reset
        check(UsbGuard.skip(false, false, false, false, false) == null, "nothing wireless: DiPO's own reset (a wired iPhone not yet seen by the bridge)");
        for (int bits = 0; bits < 32; bits++) {
            boolean usb = (bits & 1) != 0;
            String why = skip(bits);
            if (usb) check(why == null, "a wired iPhone's iAP2 session always gets DiPO's own reset (bits " + bits + ")");
            else check((why != null) == (bits != 0), "no cable: skipped exactly when something wireless is up (bits " + bits + ")");
        }

        System.out.println((fail == 0 ? "ok    " : "FAIL  ") + "USB reset guard: " + (checks - fail) + "/" + checks + " checks");
        if (fail != 0) System.exit(1);
    }
}
