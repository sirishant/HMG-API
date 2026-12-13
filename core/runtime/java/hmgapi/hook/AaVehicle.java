package hmgapi.hook;

import android.os.IBinder;
import java.lang.reflect.Method;

/**
 * Gear and parking brake for Android Auto, from the car. GPM hears the parking brake from
 * the car (VehicleInfoListener.onParkingStatus: the car system service's "Parking Brake
 * status") but only logs it, and never offers the phone the parking brake (7) or gear (8)
 * sensor, though Android Auto's library has both senders (SensorSource.reportParkingBrakeData,
 * reportGearData). HMG-API offers them in every Android Auto session, USB or wireless (both
 * start at SensorSource.init), and reports what the car says (AaMessages.gear and brake):
 *
 * - parking brake: the car system service's parking brake, heard through a listener of its
 *   own (framework.SystemService.addListener, a SystemListener: the service hands a new
 *   listener the current values at once, then each change)
 * - gear: reverse from the same service's reverse status; park in P or with the parking brake
 *   on; drive otherwise. P is the service's gear-P status (pushed, and read as each session
 *   starts: framework.SystemService.gearParkStatus), which on the Creta Electric reads 0 until
 *   the car is READY; its parking brake is on by then. These units' gear message says only P or
 *   nothing, so neutral is sent as drive.
 *
 * Sent when a value changes and as each session starts, never after the session's sensor
 * source shuts down (stop(), from SensorSource.shutdown, waits for a send under way). Every
 * point must be in HMG-API's map (none mapped by the unit itself), shutdown included. The
 * car's values are logged when they change, with a few the phone isn't told (the gear message's
 * codes, the EPB and parking brake numbers, outside temperature, doors, range) to learn how each
 * car gives them. Read only: the listener only hears.
 */
final class AaVehicle {
    private AaVehicle() {}

    static final String[] POINTS = { "androidauto.SensorSource", "androidauto.SensorSource.reportGearData",
            "androidauto.SensorSource.reportParkingBrakeData", "androidauto.SensorSource.shutdown", "framework.CarServices.system",
            "framework.ServiceManager.getService", "framework.SystemServiceStub.asInterface", "framework.SystemService.addListener",
            "framework.SystemService.gearParkStatus" };

    private static final Object lock = new Object();
    /** the session's SensorSource while gear and parking brake are offered (null otherwise) */
    private static Object source;
    /** what the phone was last told this session (-1: nothing yet); under lock */
    private static int sentGear = -1, sentBrake = -1;
    private static Method gearSend, brakeSend;
    private static int typeGear, typeBrake, gearPark, gearDrive, gearReverse;
    static volatile boolean ready;
    private static volatile boolean listening, listenFailLogged, noReadingLogged;
    /** the car's values: 1 on, 0 off, -1 not heard */
    private static volatile int parking = -1, reverse = -1, gearP = -1;
    /** this session offered the two sensors (set before SensorSource.init, taken after it) */
    private static volatile boolean offered;

    /** hears the car system service; callbacks come on binder threads */
    static final class Listener extends com.hkmc.micom.SystemListener {
        @Override
        public void onParkingStatus(boolean on) {
            parking = on ? 1 : 0;
            changed("parking brake " + (on ? "on" : "off"));
        }

        @Override
        public void onReverseStatus(boolean on) {
            reverse = on ? 1 : 0;
            changed("reverse " + (on ? "on" : "off"));
        }

        @Override
        public void onGearPStatus(int status) {
            gearP = status == 1 ? 1 : status == 0 ? 0 : -1;
            changed("gear P status " + status);
        }

        // logged only, to learn how each car gives them (not sent to the phone): the gear
        // message's codes, the EPB and parking brake numbers, outside temperature, doors, range
        private int lastGear = Integer.MIN_VALUE, lastEpb = Integer.MIN_VALUE, lastBrake = Integer.MIN_VALUE,
                lastTemp = Integer.MIN_VALUE, lastDoors = Integer.MIN_VALUE;
        private String lastDte = "";

        @Override
        public void onGearStatus(int gear) {
            if (gear != lastGear) HmgApi.i("projection: car gear message " + gear + " (logged only)");
            lastGear = gear;
        }

        @Override
        public void onEPBStatus(int status) {
            if (status != lastEpb) HmgApi.i("projection: car EPB status " + status + " (logged only)");
            lastEpb = status;
        }

        @Override
        public void onParkingBrakeStatus(int status) {
            if (status != lastBrake) HmgApi.i("projection: car parking brake number " + status + " (logged only)");
            lastBrake = status;
        }

        @Override
        public void onAmbientCelciusTempChanged(int temp) {
            if (temp != lastTemp) HmgApi.i("projection: car outside temperature " + temp + " (logged only)");
            lastTemp = temp;
        }

        @Override
        public void onDoorStatus(int status) {
            if (status != lastDoors) HmgApi.i("projection: car doors " + status + " (logged only)");
            lastDoors = status;
        }

        @Override
        public void onDTEInfoChanged(int a, int b) {
            String v = a + " " + b;
            if (!v.equals(lastDte)) HmgApi.i("projection: car range " + v + " (logged only)");
            lastDte = v;
        }
    }

    /** GPM's process: Android Auto's senders and numbers, and the car's service, all in HMG-API's map */
    static void setup(ClassLoader cl) {
        StringBuilder missing = new StringBuilder();
        for (String p : POINTS) if (!Points.has(p) || Points.localOnly(p)) missing.append(' ').append(p);
        if (missing.length() > 0) {
            HmgApi.i("projection: gear and parking brake not sent to Android Auto, not in HMG-API's map for this car:" + missing);
            return;
        }
        try {
            Class<?> ss = Points.cls(cl, "androidauto.SensorSource");
            typeGear = ss.getField("SENSOR_TYPE_GEAR").getInt(null);
            typeBrake = ss.getField("SENSOR_TYPE_PARKING_BRAKE").getInt(null);
            gearPark = ss.getField("GEAR_PARK").getInt(null);
            gearDrive = ss.getField("GEAR_DRIVE").getInt(null);
            gearReverse = ss.getField("GEAR_REVERSE").getInt(null);
            gearSend = Points.method(cl, "androidauto.SensorSource.reportGearData");
            brakeSend = Points.method(cl, "androidauto.SensorSource.reportParkingBrakeData");
            ready = true;
        } catch (Throwable t) {
            HmgApi.e("projection: gear and parking brake not sent to Android Auto", t);
            return;
        }
        listen();
    }

    /** adds the listener once (tried again as each session starts until it's in) */
    static synchronized void listen() {
        if (listening) return;
        try {
            Object s = system();
            if (s == null) throw new IllegalStateException("no car system service");
            Points.call(s.getClass().getClassLoader(), "framework.SystemService.addListener", s, new Listener());
            listening = true;
            HmgApi.i("projection: listening to the car's parking brake, reverse and gear P");
        } catch (Throwable t) {
            if (!listenFailLogged) HmgApi.e("projection: the car's parking brake and reverse not heard (gear P read at each session start)", t);
            listenFailLogged = true;
        }
    }

    /** SensorSource.init, before: the offered sensor list with gear and parking brake, if the car answers */
    static int[] offer(int[] sensors) {
        offered = false;
        if (!ready || sensors == null) return sensors;
        listen();
        int g = readGearP();
        if (g >= 0) gearP = g;
        if (parking < 0 && reverse < 0 && gearP < 0) {
            if (!noReadingLogged) HmgApi.i("projection: gear and parking brake not offered to Android Auto: nothing heard from the car");
            noReadingLogged = true;
            return sensors;
        }
        offered = true;
        return AaMessages.sensors(sensors, -1, new int[] { typeBrake, typeGear });
    }

    /** SensorSource.init returned true: this session's values, if it offered them */
    static void start(Object sensorSource) {
        boolean o = offered;
        offered = false;
        if (!o || sensorSource == null) return;
        synchronized (lock) {
            source = sensorSource;
            sentGear = -1;
            sentBrake = -1;
            sendLocked();
        }
    }

    /** sensorSource is shutting down: returns once no send to it is running, and none starts after */
    static void stop(Object sensorSource) {
        synchronized (lock) {
            if (source == sensorSource) source = null;
        }
    }

    static void changed(String what) {
        HmgApi.i("projection: car " + what);
        synchronized (lock) {
            sendLocked();
        }
    }

    private static void sendLocked() {
        if (source == null) return;
        int g = AaMessages.gear(reverse, gearP, parking, gearPark, gearDrive, gearReverse);
        int b = AaMessages.brake(parking, gearP);
        try {
            if (g >= 0 && g != sentGear) {
                gearSend.invoke(source, g);
                sentGear = g;
                HmgApi.i("projection: Android Auto told gear " + (g == gearPark ? "park" : g == gearReverse ? "reverse" : "drive"));
            }
            if (b >= 0 && b != sentBrake) {
                brakeSend.invoke(source, b == 1);
                sentBrake = b;
                HmgApi.i("projection: Android Auto told parking brake " + (b == 1 ? "on" : "off"));
            }
        } catch (Throwable t) {
            HmgApi.e("projection: gear or parking brake send failed; none more this session", t);
            source = null;
        }
    }

    /** the gear-P status read directly: 1 P, 0 not P, -1 none */
    static int readGearP() {
        try {
            Object s = system();
            if (s == null) return -1;
            Object v = Points.call(s.getClass().getClassLoader(), "framework.SystemService.gearParkStatus", s);
            int raw = v instanceof Number ? ((Number) v).intValue() : -1;
            return raw == 1 ? 1 : raw == 0 ? 0 : -1;
        } catch (Throwable t) {
            return -1;
        }
    }

    static Object system() {
        String name = (String) Points.get(null, "framework.CarServices.system", null);
        IBinder b = (IBinder) Points.call(null, "framework.ServiceManager.getService", null, name);
        return b == null ? null : Points.call(null, "framework.SystemServiceStub.asInterface", null, b);
    }
}
