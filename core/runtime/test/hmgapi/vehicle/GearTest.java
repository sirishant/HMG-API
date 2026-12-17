package hmgapi.vehicle;

/** Gear: which reading wins, what counts as no reading, and the transaction from the framework. */
public final class GearTest {
    private static int fails;

    private static void check(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) System.out.println("ok    " + what);
        else {
            System.out.println("FAIL  " + what + ": wanted [" + want + "], got [" + got + "]");
            fails++;
        }
    }

    static Gear.Source says(final int v) {
        return new Gear.Source() {
            public int read() {
                return v;
            }
        };
    }

    static final Gear.Source FAILS = new Gear.Source() {
        public int read() throws Exception {
            throw new Exception("no service");
        }
    };

    /** a stand-in for the framework's ISystemService.Stub */
    static final class Stub {
        private static final String DESCRIPTOR = "com.hkmc.micom.ISystemService";
        static final int TRANSACTION_getGearPStatus = 36;
    }

    /** a build whose stub has no such transaction */
    static final class OtherStub {
        private static final String DESCRIPTOR = "com.hkmc.micom.ISystemService";
        static final int TRANSACTION_somethingElse = 36;
    }

    public static void main(String[] args) {
        check("dedicated P", 1, Gear.confirm(1,-1,-1,-1,-1,false));
        check("reverse wins", 0, Gear.confirm(1,1,1,0,0,true));
        check("P message with UI, brake and speed confirming", 1, Gear.confirm(0,1,0,0,0,true));
        check("missing primary", -1, Gear.confirm(-1,1,0,0,0,true));
        check("moving or no speed", 0, Gear.confirm(0,1,0,0,0,false));
        for (int raw : new int[] {-1, 1, 2, 5, 6, 7, 255}) {
            check("no P message " + raw, 0, Gear.confirm(0,1,0,raw,0,true));
            check("restricted or unknown " + raw, 0, Gear.confirm(0,1,0,0,raw,true));
            check("reverse or unknown " + raw, 0, Gear.confirm(0,1,raw,0,0,true));
        }
        for (int raw : new int[] {-1, 0, 2}) check("brake off or unknown " + raw, 0, Gear.confirm(0,raw,0,0,0,true));
        check("the map's point in P: P", 1, Gear.pick(true, says(1), says(0)));
        check("the map's point not in P: not in P (the stock one isn't asked)", 0, Gear.pick(true, says(0), says(1)));
        check("no map point: the stock service", 1, Gear.pick(false, says(0), says(1)));
        check("the map's point answers -1: the stock service", 1, Gear.pick(true, says(-1), says(1)));
        check("the map's point throws: the stock service", 0, Gear.pick(true, FAILS, says(0)));
        check("the map's point answers something getGearPStatus never gives: the stock service", 1, Gear.pick(true, says(7), says(1)));
        check("no map point, the stock service unavailable: no reading", -1, Gear.pick(false, says(0), says(-1)));
        check("no map point, the stock service throws: no reading", -1, Gear.pick(false, says(0), FAILS));
        check("the stock service answers something else (another method): no reading", -1, Gear.pick(false, says(0), says(42)));
        check("both fail: no reading", -1, Gear.pick(true, FAILS, FAILS));
        check("no reading is never P (park() is gearP() == 1)", false, Gear.pick(false, says(0), says(-1)) == 1);

        ClassLoader l = GearTest.class.getClassLoader();
        check("the transaction from the framework's stub", 36, Gear.transaction(Stub.class.getName(), l));
        check("... and its interface name", "com.hkmc.micom.ISystemService", Gear.descriptor(Stub.class.getName(), l));
        check("a stub with no getGearPStatus: no transaction", -1, Gear.transaction(OtherStub.class.getName(), l));
        check("no stub class at all: no transaction", -1, Gear.transaction("com.example.NoSuchStub", l));
        check("no stub class: no interface name", null, Gear.descriptor("com.example.NoSuchStub", l));
        if (fails > 0) System.exit(1);
    }
}
