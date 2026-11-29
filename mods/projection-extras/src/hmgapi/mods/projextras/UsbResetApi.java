package hmgapi.mods.projextras;

import java.lang.reflect.Method;

/**
 * The Wireless mod's "usb_reset" API (hmgapi.mods.wireless.api.UsbReset) by reflection: this
 * mod builds before the Wireless mod's classes, so it can't name the interface. No Android
 * here, for the host test.
 */
final class UsbResetApi {
    static final String API_CLASS = "hmgapi.mods.wireless.api.UsbReset";

    private UsbResetApi() {}

    /** api.skipReason(): why DiPO's USB reset is skipped now, or null to let it run */
    static String skipReason(Object api) throws Exception {
        try {
            return (String) method(api).invoke(api);
        } catch (java.lang.reflect.InvocationTargetException e) {
            Throwable c = e.getCause();
            throw c instanceof Exception ? (Exception) c : e;
        }
    }

    /** skipReason through its interface (public), whatever class implements it */
    static Method method(Object api) throws NoSuchMethodException {
        for (Class<?> c = api.getClass(); c != null; c = c.getSuperclass()) {
            for (Class<?> i : c.getInterfaces()) {
                if (API_CLASS.equals(i.getName())) return i.getMethod("skipReason");
            }
        }
        throw new NoSuchMethodException(API_CLASS + ".skipReason on " + api.getClass().getName());
    }
}
