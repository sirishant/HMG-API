package hmgapi.app;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;

/**
 * Client for hmgapid (abstract socket @hmgapid). Request: "LFD1", u32 argc,
 * then argc x (u32 len, bytes); response frames 'O' u32 len bytes (output) and
 * 'X' u32 exit code; all little-endian. hmgapid decides what this app's uid may do.
 */
final class Hmgapid {
    private Hmgapid() {}

    static final class Result {
        int code = -1;
        String output = "";
    }

    /**
     * What to show when hmgapid can't be reached. With /system/bin/hmgapid gone and
     * /data/hmgapi still there, a firmware update put /system back to stock: HMG-API's
     * own files went with it, and installing HMG-API again brings them back.
     */
    static String unreachable(Exception e) {
        if (!new java.io.File("/system/bin/hmgapid").exists()) {
            return "HMG-API's system files are gone, most likely removed by a firmware update. Install HMG-API again"
                    + " (NEMESIS or the USB stick): it starts again from the new firmware's files. To remove it instead,"
                    + " uninstall it in NEMESIS Manager.";
        }
        return "Can't reach hmgapid: " + e.getMessage();
    }

    /** Runs one op; blocking (call it off the UI thread). */
    static Result call(String... args) throws IOException {
        return call(60000, args);
    }

    /** timeoutMs: how long to wait for output (the engine prints only when it's done). */
    static Result call(int timeoutMs, String... args) throws IOException {
        if (looksOnly(args)) return once(timeoutMs, args);
        changed();   // at the start and at the end: a look started while it ran isn't joined after it
        try {
            return once(timeoutMs, args);
        } finally {
            changed();
        }
    }

    /** bumped by every op that may change something: shared() joins only an op started since */
    private static long generation;

    private static void changed() {
        synchronized (flights) {
            generation++;
        }
    }

    /** ops that only look; anything else (or new) counts as a change */
    static boolean looksOnly(String... a) {
        if (a.length == 0) return true;
        String op = a[0];
        if (op.equals("mods") || op.equals("mod-file") || op.equals("log") || op.equals("service-log") || op.equals("usb")
                || op.equals("vehicle") || op.equals("setting-get") || op.equals("services")) return true;
        if (op.equals("allow") || op.equals("park-rule")) return a.length <= 2 && !(op.equals("park-rule") && a.length == 2);
        if (op.equals("wifi")) return a.length == 2 && (a[1].equals("saved") || a[1].equals("seen") || a[1].equals("status"));
        if (op.equals("engine") && a.length >= 2) {
            String sub = a[1];
            return sub.equals("plan") || sub.equals("usb-scan") || sub.equals("map") || (sub.equals("boot-guard") && a.length == 2);
        }
        return false;
    }

    /** the ops shared() has running, by their arguments */
    private static final java.util.Map<String, Flight> flights = new java.util.HashMap<String, Flight>();

    private static final class Flight {
        long generation;
        Result result;
        IOException error;
        boolean done;
    }

    /**
     * A read-only op that only looks (engine plan, engine usb-scan): when the same one is already
     * running, for any screen, and nothing has changed since it started (no op other than
     * looking ones through call()), this waits for its answer instead of starting another. Each one
     * is a Java process of its own that holds one of hmgapid's workers until it's done, and the
     * engine runs them one at a time, so screens opened again and again (the main screen checks
     * at each return to it) stacked up copies that all waited, slow after a drive, while the mods'
     * own requests waited behind them. Not for anything that changes something.
     */
    static Result shared(int timeoutMs, String... args) throws IOException {
        StringBuilder k = new StringBuilder();
        for (String a : args) k.append(a).append('\0');
        String key = k.toString();
        Flight f;
        boolean mine = false;
        synchronized (flights) {
            f = flights.get(key);
            if (f == null || f.generation != generation) {   // none, or one started before a change: a new one
                f = new Flight();
                f.generation = generation;
                flights.put(key, f);
                mine = true;
            }
        }
        if (mine) {
            Result r = null;
            IOException e = null;
            try {
                r = once(timeoutMs, args);
            } catch (IOException x) {
                e = x;
            } catch (Throwable x) {
                e = new IOException(String.valueOf(x));
            } finally {
                synchronized (flights) {
                    if (flights.get(key) == f) flights.remove(key);
                }
                synchronized (f) {
                    f.result = r;
                    f.error = e != null || r != null ? e : new IOException("no answer");
                    f.done = true;
                    f.notifyAll();
                }
            }
        } else {
            synchronized (f) {
                while (!f.done) {
                    try {
                        f.wait();
                    } catch (InterruptedException x) {
                        Thread.currentThread().interrupt();
                        throw new IOException("interrupted waiting for HMG-API");
                    }
                }
            }
        }
        if (f.error != null) throw f.error;
        return f.result;
    }

    private static Result once(int timeoutMs, String... args) throws IOException {
        LocalSocket s = new LocalSocket();
        try {
            s.connect(new LocalSocketAddress("hmgapid", LocalSocketAddress.Namespace.ABSTRACT));
            s.setSoTimeout(timeoutMs);
            ByteArrayOutputStream req = new ByteArrayOutputStream();
            req.write(new byte[] { 'L', 'F', 'D', '1' });
            u32(req, args.length);
            for (String a : args) {
                byte[] b = a.getBytes("UTF-8");
                u32(req, b.length);
                req.write(b);
            }
            OutputStream out = s.getOutputStream();
            out.write(req.toByteArray());
            out.flush();
            DataInputStream in = new DataInputStream(s.getInputStream());
            Result r = new Result();
            ByteArrayOutputStream text = new ByteArrayOutputStream();
            while (true) {
                int type = in.read();
                if (type < 0) break;
                byte[] n = new byte[4];
                in.readFully(n);
                int len = (n[0] & 0xff) | (n[1] & 0xff) << 8 | (n[2] & 0xff) << 16 | (n[3] & 0xff) << 24;
                byte[] data = new byte[len];
                in.readFully(data);
                if (type == 'O') text.write(data);
                else if (type == 'X' && len == 4) {
                    r.code = (data[0] & 0xff) | (data[1] & 0xff) << 8 | (data[2] & 0xff) << 16 | (data[3] & 0xff) << 24;
                    break;
                }
            }
            r.output = text.toString("UTF-8");
            return r;
        } finally {
            s.close();
        }
    }

    private static void u32(ByteArrayOutputStream o, int v) {
        o.write(v & 0xff);
        o.write(v >> 8 & 0xff);
        o.write(v >> 16 & 0xff);
        o.write(v >> 24 & 0xff);
    }
}
