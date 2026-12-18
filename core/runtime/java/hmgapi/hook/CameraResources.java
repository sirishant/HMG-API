package hmgapi.hook;

import android.content.res.Resources;

/** Read-only resource identity check. Matching names confer no authority to draw. */
final class CameraResources {
    private CameraResources() {}
    private static final String PACKAGE = "com.hkmc.system.app.rearcamera";

    static boolean matchesProcess(boolean modsOff, String pkg, String process, String application) {
        return modsOff && PACKAGE.equals(pkg) && PACKAGE.equals(process) && PACKAGE.equals(application);
    }

    // Only resolve existing IDs. Never inflate layouts, load a provider, or retain the Context.
    static String describe(Resources resources) {
        if (resources == null) return "unavailable";
        try {
            if (name(resources, 0x7f03000a, "layout/button_group_layout")
                    && name(resources, 0x7f050097, "id/button_main_01")
                    && name(resources, 0x7f050098, "id/button_main_ico_01")
                    && name(resources, 0x7f050099, "id/button_main_arrow_01")
                    && name(resources, 0x7f05009f, "id/button_main_04")
                    && name(resources, 0x7f0500a0, "id/button_main_ico_04")
                    && name(resources, 0x7f02012b, "drawable/cam_ico_setting_selector"))
                return "grouped IDs match";
            return "different IDs";
        } catch (RuntimeException unavailable) {
            return "unavailable";
        }
    }

    private static boolean name(Resources resources, int id, String suffix) {
        return (PACKAGE + ":" + suffix).equals(resources.getResourceName(id));
    }
}
