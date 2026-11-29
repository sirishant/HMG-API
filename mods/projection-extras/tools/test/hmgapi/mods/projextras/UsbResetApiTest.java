package hmgapi.mods.projextras;

import hmgapi.mods.wireless.api.UsbReset;

/** The Wireless mod's usb_reset API reached by reflection (its real interface, compiled beside this test). */
public final class UsbResetApiTest {
    static int fail, checks;

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            fail++;
            System.out.println("FAIL  " + what);
        }
    }

    static class Base implements UsbReset {
        public String skipReason() {
            return "wireless CarPlay start (no cable)";
        }
    }

    static final class Sub extends Base {}

    public static void main(String[] a) throws Exception {
        UsbReset anon = new UsbReset() {
            @Override
            public String skipReason() {
                return "wireless CarPlay session (no cable)";
            }
        };
        check("wireless CarPlay session (no cable)".equals(UsbResetApi.skipReason(anon)), "an anonymous (private) implementation is reached through the interface");
        check("wireless CarPlay start (no cable)".equals(UsbResetApi.skipReason(new Sub())), "an implementation's subclass is reached too");
        UsbReset none = new UsbReset() {
            @Override
            public String skipReason() {
                return null;
            }
        };
        check(UsbResetApi.skipReason(none) == null, "null (DiPO's own reset) comes through as null");
        boolean threw = false;
        try {
            UsbResetApi.skipReason(new Object());
        } catch (NoSuchMethodException e) {
            threw = true;
        }
        check(threw, "something else published under the name: an error (the hook then leaves the reset to DiPO)");
        UsbReset broken = new UsbReset() {
            @Override
            public String skipReason() {
                throw new IllegalStateException("bridge");
            }
        };
        threw = false;
        try {
            UsbResetApi.skipReason(broken);
        } catch (IllegalStateException e) {
            threw = "bridge".equals(e.getMessage());
        }
        check(threw, "the API's own error comes through unwrapped (the hook then leaves the reset to DiPO)");
        System.out.println((fail == 0 ? "ok    " : "FAIL  ") + "Wireless usb_reset API: " + (checks - fail) + "/" + checks + " checks");
        if (fail != 0) System.exit(1);
    }
}
