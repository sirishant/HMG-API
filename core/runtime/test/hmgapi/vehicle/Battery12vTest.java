package hmgapi.vehicle;

/** battery12v.soc: which source wins, and what counts as no value. */
public final class Battery12vTest {
    private static int fails;

    private static void check(String what, Object want, Object got) {
        if (want == null ? got == null : want.equals(got)) System.out.println("ok    " + what);
        else {
            System.out.println("FAIL  " + what + ": wanted [" + want + "], got [" + got + "]");
            fails++;
        }
    }

    static Battery12v.Source says(final int v) {
        return new Battery12v.Source() {
            public int read() {
                return v;
            }
        };
    }

    static final Battery12v.Source FAILS = new Battery12v.Source() {
        public int read() throws Exception {
            throw new Exception("no service");
        }
    };

    public static void main(String[] args) {
        check("telematics has a value: it wins", "84", Battery12v.pick(says(84), says(70), says(60)));
        check("the Creta Electric: telematics 0, body control -1, the body bus 87", "87", Battery12v.pick(says(0), says(-1), says(87)));
        check("telematics 0, body control has it", "86", Battery12v.pick(says(0), says(86), says(87)));
        check("100 is a value", "100", Battery12v.pick(says(100)));
        check("1 is a value", "1", Battery12v.pick(says(0), says(1)));
        check("every source 0 or -1: no reading, not 0 %", null, Battery12v.pick(says(0), says(-1), says(0)));
        check("out of range (255, the BCM's no value): skipped", "80", Battery12v.pick(says(255), says(-1), says(80)));
        check("a failing source is skipped", "87", Battery12v.pick(FAILS, FAILS, says(87)));
        check("a point this car's map hasn't got (null): skipped", "87", Battery12v.pick(says(0), null, says(87)));
        check("nothing at all: no reading", null, Battery12v.pick(FAILS, null, null));
        if (fails > 0) {
            System.out.println(fails + " failed");
            System.exit(1);
        }
    }
}
