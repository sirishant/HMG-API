package hmgapi.engine;

import java.io.File;

/**
 * engine uninstall-hmgapi [--purge] [--gear-unknown-ok]: the app's Uninstall button. Runs the
 * installed uninstaller, /data/hmgapi/uninstall.sh, as the adb and USB routes do, and passes its
 * output on. The uninstaller writes the progress screen's file and removes the app at its last
 * step: the app's connection goes then, and hmgapid lets an engine run finish without its client.
 *
 * Only in P. The uninstaller itself only warns out of P (the stick and adb: someone at the car
 * on purpose, and a wrong gear reading mustn't keep a car from stock), but from the screen it's
 * one tap, maybe while driving: not in P is refused (75). No gear reading is refused too (76)
 * unless --gear-unknown-ok, which the app never passes: an owner whose car gives no reading
 * uses adb (`hmgapid engine uninstall-hmgapi --gear-unknown-ok`, in P) or the USB stick.
 *
 * The uninstaller runs `hmgapid engine recover` and `engine restore` itself, through the
 * daemon, which doesn't pass this run's lock on (HMGAPI_ENGINE_LOCKED): this run lets go
 * of the lock first, or those would wait on it and fail. uninstall.sh's own install lock
 * keeps a second install or uninstall out (exit 77).
 */
final class SelfUninstall {
    private SelfUninstall() {
    }

    static int run(Engine e, String[] args) throws Exception {
        boolean purge = false, unknownOk = false;
        for (int i = 1; i < args.length; i++) {
            if ("--purge".equals(args[i])) purge = true;
            else if (ParkGate.OVERRIDE.equals(args[i])) unknownOk = true;
            else {
                e.out.add("usage: engine uninstall-hmgapi [--purge] [--gear-unknown-ok]");
                return 2;
            }
        }
        File script = new File(e.data, "uninstall.sh");
        if (!script.isFile()) {
            e.out.add("refused: no uninstaller at /data/hmgapi/uninstall.sh. Uninstall with the USB stick instead "
                    + "(an empty file named UNINSTALL in its HMGAPI folder).");
            return 1;
        }
        int g = ParkGate.check(e, "the uninstall", unknownOk);   // never notParkedOk: see above
        if (g != 0) return g;
        // Another engine run can take the lock between here and the uninstaller's own engine
        // recover and restore (the app's plan on resume, say). Those then wait for it as any run
        // does, and uninstall.sh's install lock still keeps a second install or uninstall out.
        Engine.unlock();
        ProcessBuilder pb = purge ? new ProcessBuilder("/system/bin/sh", script.getPath(), "--purge")
                : new ProcessBuilder("/system/bin/sh", script.getPath());
        if (e.host) {
            pb.command().set(0, "sh");
            pb.environment().put("ROOT", e.root);
            pb.environment().put("CAPCHECK", "0");
        }
        pb.environment().remove(Engine.LOCKED_ENV);
        pb.environment().put("HMGAPI_SOURCE", "app");   // the progress screen: the owner restarts
        pb.redirectErrorStream(true);
        Process pr = pb.start();
        pr.getOutputStream().close();
        String text = new String(Engine.readAll(pr.getInputStream()), "UTF-8");
        int rc = pr.waitFor();
        for (String l : text.split("\n")) if (!l.isEmpty()) e.out.add(l);
        return rc;
    }
}
