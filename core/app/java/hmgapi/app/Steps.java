package hmgapi.app;

/**
 * The installers' step names, for the progress screen's step list (install.sh: 6 steps, also
 * for an update; uninstall.sh: 4). core/app/steps-test.sh checks them against the scripts'
 * `progress N "..."` lines, so a step renamed there fails the test until it's renamed here too.
 * A run whose step count doesn't match (an older installer) shows only its current step.
 */
final class Steps {
    private Steps() {}

    static final String[] INSTALL = {
        "Checking the download and this head unit",
        "Saving stock copies of the files HMG-API changes",
        "Putting HMG-API's files on /system",
        "Adding HMG-API's boot step",
        "Copying the hook maps",
        "Installing the HMG-API app",
    };

    static final String[] UNINSTALL = {
        "Putting back the files and settings your mods changed",
        "Putting back the star keys and update settings",
        "Putting back the stock /system files",
        "Removing the HMG-API app (this screen closes)",
    };

    /**
     * the names for op (install, update, uninstall) with this many steps, or null; text: the
     * running step's own name from the file (an update's new installer can rename its steps
     * while this app, the old one, draws them: a name that differs means another list)
     */
    static String[] of(String op, int steps, int step, String text) {
        String[] s = "uninstall".equals(op) ? UNINSTALL : INSTALL;
        if (s.length != steps) return null;
        if (text != null && !text.isEmpty() && step >= 1 && step <= s.length && !s[step - 1].equals(text)) return null;
        return s;
    }

    /** for the test: one script's names, one per line */
    public static void main(String[] a) {
        for (String s : "uninstall".equals(a[0]) ? UNINSTALL : INSTALL) System.out.println(s);
    }
}
