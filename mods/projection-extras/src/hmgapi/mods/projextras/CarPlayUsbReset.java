package hmgapi.mods.projextras;

import hmgapi.hook.LoadedApp;
import hmgapi.hook.MethodHook;
import hmgapi.hook.ModContext;

/**
 * No USB power cycle during a wireless CarPlay start. DiPO checks a new iAP2 link about 6 s
 * after it starts CarPlay on it (message 15, displayConnectionError); with no CarPlay session
 * by then, its first try is resetUSB (dipo.service.reset_usb): USB power off and on, for a
 * wired iPhone. The Wireless mod's Bluetooth start reaches DiPO as a wired link, so a slow
 * wireless start power-cycled the port: the USB drive dropped and the car's media player went
 * through its videos (drive logs 23 Nov 22:01:53, 29 Nov 01:40:51).
 *
 * The Wireless mod (2.5.7 and newer) says when the link is its own Bluetooth or wireless
 * CarPlay session with no wired iPhone (its "usb_reset" API, hmgapi.mods.wireless.api.UsbReset,
 * called by reflection: this mod builds before the Wireless mod's classes); then resetUSB is
 * skipped. Every other case, a wired iPhone first, runs DiPO's own: an older Wireless mod, the
 * bridge off, an error asking. DiPO's error count and its error message on a second failure in
 * a row stay stock. The point is mapped on the Creta only, so this mod carries the hook, not
 * the Wireless mod (a point a car lacks turns off every hook of the mod that declares it).
 */
final class CarPlayUsbReset {
    static final String WIRELESS = "wireless-carplay-aa", API = "usb_reset";

    private CarPlayUsbReset() {}

    static void dipo(final ModContext mod, LoadedApp app) {
        mod.hook(app.classLoader, "dipo.service.reset_usb", new MethodHook() {
            @Override
            protected void beforeHookedMethod(Param p) {
                String why;
                try {
                    Object api = mod.use(WIRELESS, API);
                    if (api == null) {
                        mod.log("DiPO: USB reset left to DiPO (the Wireless mod has no USB reset check here: 2.5.7 or newer, bridge on)");
                        return;
                    }
                    why = UsbResetApi.skipReason(api);
                } catch (Throwable t) {
                    mod.error("DiPO: USB reset check (left to DiPO)", t);
                    return;
                }
                if (why == null) {
                    mod.log("DiPO: USB reset left to DiPO (a wired iPhone, or no wireless CarPlay link)");
                    return;
                }
                p.setResult(null);
                mod.log("DiPO: USB reset skipped: " + why);
            }
        });
        mod.log("DiPO: no USB reset during a wireless CarPlay start");
    }
}
