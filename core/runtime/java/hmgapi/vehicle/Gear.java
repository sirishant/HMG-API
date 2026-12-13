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
     * The gear reading with the car's parking brake and reverse (the system service's
     * onParkingStatus and onReverseStatus, pushed to a listener: CarCallbacks), each 1, 0 or -1
     * (not heard / no reading). Reverse on: not in P, whatever else says. The system service sets
     * gear P only from a status the car sends once it's READY (seen on the Creta Electric:
     * getGearPStatus 0 after a head unit start in ACC, 1 as soon as it was READY), so with gear P
     * reading 0 and the car switched off, ignition 0 and READY 0 (each read from the car; no
     * answer is -1, never off), the parking brake on counts as P: a car that's off can't leave P
     * (on the Creta shifting to P puts the parking brake on, putting it on in D shifts to P, and
     * ignition reads 0 whenever the car isn't READY; an educated guess for other electric cars).
     * Both must say off, so one reading that's wrong isn't enough; a car with no READY reading
     * keeps its gear P reading. Otherwise the gear P reading as it is (no reading stays none).
     */
    static int withBrake(int gearP, int brake, int reverse, int ignition, int ready) {
        if (reverse == 1) return 0;
        if (gearP == 1) return 1;
        if (gearP == 0 && brake == 1 && ignition == 0 && ready == 0) return 1;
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
