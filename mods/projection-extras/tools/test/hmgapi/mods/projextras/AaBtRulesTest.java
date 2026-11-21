package hmgapi.mods.projextras;

public final class AaBtRulesTest {
    static int pass, fail;
    static void check(boolean ok, String what) {
        if (ok) { pass++; System.out.println("ok    " + what); } else { fail++; System.out.println("FAIL  " + what); }
    }
    static final String P = "AA:BB:CC:00:11:22";

    public static void main(String[] a) {
        AaBtRules r = new AaBtRules();
        long t = 0;
        check(r.tick(0, P, false, true, t) == AaBtRules.NONE, "AA never up: nothing, even with media only");
        check(r.tick(-1, P, false, false, t += 1000) == AaBtRules.NONE, "unreadable status: nothing");
        check(r.tick(1, P, false, false, t += 1000) == AaBtRules.NONE && "up".equals(r.event), "AA up: noted, nothing at once");
        check(r.tick(1, P, false, false, t += 3000) == AaBtRules.NONE, "3 s in: still waiting for handsfree");
        check(r.tick(1, P, false, false, t += 3000) == AaBtRules.HFP_CONNECT && P.equals(r.phone()), "6 s in, no handsfree: connect handsfree");
        check(r.tick(1, P, false, false, t += 3000) == AaBtRules.NONE, "handsfree only once per session");
        // a second session with handsfree already there: nothing
        r.tick(0, P, true, false, t += 1000);
        r.tick(1, P, true, false, t += 1000);
        check(r.tick(1, P, true, false, t += 6000) == AaBtRules.NONE, "handsfree already up: no top-up");
        // AA ends, phone stays with handsfree, no media
        check(r.tick(0, P, true, false, t += 1000) == AaBtRules.NONE && "down".equals(r.event), "AA down: nothing at once");
        check(r.tick(0, P, true, false, t += 10000) == AaBtRules.NONE, "10 s after: waiting (a dropped session comes back)");
        check(r.tick(0, P, true, false, t += 11000) == AaBtRules.MEDIA_CONNECT, "21 s after: connect media");
        check(r.tick(0, P, true, false, t += 2000) == AaBtRules.NONE, "next try only 4 s later");
        check(r.tick(0, P, true, false, t += 2000) == AaBtRules.MEDIA_CONNECT, "try 2");
        check(r.tick(0, P, true, true, t += 4000) == AaBtRules.NONE && "media back".equals(r.event), "media there: stops");
        check(r.tick(0, P, true, false, t += 4000) == AaBtRules.NONE, "and stays stopped");
        // at most MEDIA_TRIES
        r.tick(1, P, true, false, t += 1000); r.tick(0, P, true, false, t += 1000);
        int n = 0;
        for (int i = 0; i < 20; i++) if (r.tick(0, P, true, false, t += 4000) == AaBtRules.MEDIA_CONNECT) n++;
        check(n == AaBtRules.MEDIA_TRIES, "at most " + AaBtRules.MEDIA_TRIES + " media tries (" + n + ")");
        // AA back while waiting: no media
        r.tick(1, P, true, false, t += 1000); r.tick(0, P, true, false, t += 1000);
        r.tick(1, P, true, false, t += 5000);
        check(r.tick(1, P, true, false, t += 30000) == AaBtRules.NONE, "AA back within the wait: no media connect");
        // phone gone from Bluetooth, or handsfree off: media left alone
        r.tick(0, P, true, false, t += 1000);
        check(r.tick(0, null, false, false, t += 25000) == AaBtRules.NONE, "phone off Bluetooth: nothing");
        r.tick(1, P, true, false, t += 1000); r.tick(0, P, true, false, t += 1000);
        check(r.tick(0, P, false, false, t += 25000) == AaBtRules.NONE, "handsfree off on that phone: media stays off");
        r.tick(1, P, true, false, t += 1000); r.tick(0, P, true, false, t += 1000);
        check(r.tick(0, "11:22:33:44:55:66", true, false, t += 25000) == AaBtRules.NONE, "another phone: nothing");
        // car off clears everything; after car on, nothing until AA reads up again
        r.tick(1, P, true, false, t += 1000); r.tick(0, P, true, false, t += 1000);
        r.carOff();
        check(r.tick(0, P, true, false, t += 25000) == AaBtRules.NONE, "car off: nothing");
        r.carOn();
        check(r.tick(0, P, true, false, t += 25000) == AaBtRules.NONE, "car on again: nothing until AA has been up");
        System.out.println("AaBtRules: " + pass + " ok, " + fail + " failed");
        if (fail > 0) throw new AssertionError("failed");
    }
}
