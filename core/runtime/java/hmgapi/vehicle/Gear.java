package hmgapi.vehicle;

/**
 * The gear reading's rules, with no Android in them (tested off-car: GearTest). 1 in P, 0 not in
 * P, -1 no reading; every caller treats -1 as not in P.
 *
 * The map's point when the map has it and it answers; else the stock service (Hub.stockGearP),
 * whose transaction number comes from the car's own framework (ISystemService.Stub's
 * TRANSACTION_getGearPStatus), never a number written here: on a build where that field is
 * missing there is no reading, so no other method of the MICOM system service is ever called.
 */
final class Gear {
    private Gear() {}

    static final String STUB = "com.hkmc.micom.ISystemService$Stub";
    static final String FIELD = "TRANSACTION_getGearPStatus";

    /** a source of the raw reading; throws when it can't be read */
    interface Source {
        int read() throws Exception;
    }

    /** the map's reading when the map has the point and it answers 0 or 1, else the stock one */
    static int pick(boolean mapHas, Source map, Source stock) {
        if (mapHas) {
            try {
                int g = of(map.read());
                if (g >= 0) return g;
            } catch (Throwable t) {
                // the stock service below
            }
        }
        try {
            return of(stock.read());
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * Some Creta starts lack the dedicated P indication. Require the separate
     * SystemProtocol.GearStatus P message AND the stock UI allowing interaction.
     * The brake alone or a cleared driving restriction cannot establish P.
     */
    static int confirm(int gearP, int brake, int reverse, int message, int restriction, boolean stopped) {
        if (reverse == 1) return 0;
        if (gearP == 0 && brake == 1 && reverse == 0 && message == 0
                && restriction == 0 && stopped) return 1;
        return gearP;
    }

    /** 1 and 0 as they are; anything else (an error, a value getGearPStatus never gives) none */
    static int of(int raw) {
        return raw == 1 ? 1 : raw == 0 ? 0 : -1;
    }

    /** the transaction number from the framework's stub class, or -1 if it isn't there */
    static int transaction(String stub, ClassLoader loader) {
        try {
            Class<?> c = Class.forName(stub, false, loader);
            java.lang.reflect.Field f = c.getDeclaredField(FIELD);
            if (f.getType() != int.class || !java.lang.reflect.Modifier.isStatic(f.getModifiers())) return -1;
            f.setAccessible(true);
            int code = f.getInt(null);
            return code > 0 ? code : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** the interface name the stub checks (its DESCRIPTOR), or null */
    static String descriptor(String stub, ClassLoader loader) {
        try {
            java.lang.reflect.Field f = Class.forName(stub, false, loader).getDeclaredField("DESCRIPTOR");
            f.setAccessible(true);
            Object v = f.get(null);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
