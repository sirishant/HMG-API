package hmgapi.vehicle;

/** The front climate's readings from climate control's pushes (Climate), off the car. */
public final class ClimateTest {
    static int fails;

    static void check(String what, String want, String got) {
        if (want == null ? got == null : want.equals(got)) System.out.println("ok    " + what);
        else {
            System.out.println("FAIL  " + what + ": wanted " + want + ", got " + got);
            fails++;
        }
    }

    public static void main(String[] a) {
        Climate c = new Climate();
        for (String r : new String[] { "on", "sync", "driver_only", "driver_temp", "passenger_temp" }) {
            check("before any status: no " + r, null, c.read(r));
        }

        boolean first = c.status(1, 2, 1, 22f, 24.5f);
        check("the first status is the first", "true", String.valueOf(first));
        check("... on (operation 1)", "1", c.read("on"));
        check("... Sync shown 2 is not on (1 is)", "0", c.read("sync"));
        check("... Driver Only 1: on", "1", c.read("driver_only"));
        check("... driver's temperature from the status, whole", "22", c.read("driver_temp"));
        check("... passenger's, a half degree", "24.5", c.read("passenger_temp"));
        check("a second status isn't the first", "false", String.valueOf(c.status(1, 1, 0, 22f, 24.5f)));
        check("... Sync on", "1", c.read("sync"));
        check("... Driver Only off", "0", c.read("driver_only"));

        for (int op : new int[] { 0, 2, 3, 4, 7 }) {
            c.status(op, 1, 0, 22f, 22f);
            check("operation " + op + ": not on", "0", c.read("on"));
        }

        c.temperatures(23f, 21.5f);
        check("a temperature report sets the driver's", "23", c.read("driver_temp"));
        check("... and the passenger's", "21.5", c.read("passenger_temp"));
        c.status(1, 1, 0, 19f, 19f);
        check("after a report, a status's old temperatures don't count", "23", c.read("driver_temp"));
        check("... nor the passenger's", "21.5", c.read("passenger_temp"));
        check("... its state still does", "1", c.read("on"));
        c.temperatures(Float.NaN, 25f);
        check("an unreadable temperature: no reading", null, c.read("driver_temp"));
        check("... the other one stands", "25", c.read("passenger_temp"));
        check("an unknown name: none", null, c.read("rear_temp"));

        Climate d = new Climate();
        d.temperatures(20f, 20f);
        check("temperatures before any status: still no readings", null, d.read("driver_temp"));
        d.status(1, 1, 0, 30f, 30f);
        check("... the status after them keeps the report's", "20", d.read("driver_temp"));

        System.out.println(fails == 0 ? "climate: all ok" : "climate: " + fails + " failed");
        if (fails > 0) System.exit(1);
    }
}
