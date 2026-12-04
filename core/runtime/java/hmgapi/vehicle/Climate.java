package hmgapi.vehicle;

/**
 * The front climate as climate control last pushed it: on or off, Sync, Driver Only, and the
 * driver's and front passenger's set temperatures.
 *
 * The state comes with each climate status (onDatcStatus: operation status, Sync and Driver
 * Only shown, 1 on). The set temperatures come with their own report (onTemperatureInformation):
 * on the Creta Electric a status that follows a temperature change can still carry the old ones,
 * so once a temperature report has come, the status's own temperatures are no longer taken.
 * Until then (or on a car whose map lacks the report's code) the status's are used.
 *
 * Nothing is a reading until the first status. Climate control sends its status when the
 * listener registers and on every change, so the last one stays true across a QuickBoot
 * suspend (it isn't cleared on wake). Pure Java, so the rules are tested off the car
 * (core/runtime/commands-test.sh).
 */
final class Climate {
    /** DatcOperationState: 1 normal (on); 0 off, 2 system off, 3 self-diagnosis, 4 AQS, 7 invalid */
    static final int ON = 1;

    private int op = Integer.MIN_VALUE, sync, driverOnly;
    private float driverTemp = Float.NaN, passengerTemp = Float.NaN;
    private boolean temperatureReports;

    /** a climate status; returns true for the first one (worth a log line) */
    synchronized boolean status(int op, int sync, int driverOnly, float driverTemp, float passengerTemp) {
        boolean first = this.op == Integer.MIN_VALUE;
        this.op = op;
        this.sync = sync;
        this.driverOnly = driverOnly;
        if (!temperatureReports) {
            this.driverTemp = driverTemp;
            this.passengerTemp = passengerTemp;
        }
        return first;
    }

    /** a temperature report: from now on the set temperatures come only from these */
    synchronized void temperatures(float driver, float passenger) {
        temperatureReports = true;
        driverTemp = driver;
        passengerTemp = passenger;
    }

    /** a climate.* reading ("on", "sync", "driver_only", "driver_temp", "passenger_temp"), or null: not heard yet */
    synchronized String read(String what) {
        if (op == Integer.MIN_VALUE) return null;
        if ("on".equals(what)) return op == ON ? "1" : "0";
        if ("sync".equals(what)) return sync == 1 ? "1" : "0";
        if ("driver_only".equals(what)) return driverOnly == 1 ? "1" : "0";
        float t = "driver_temp".equals(what) ? driverTemp : "passenger_temp".equals(what) ? passengerTemp : Float.NaN;
        if (Float.isNaN(t) || Float.isInfinite(t)) return null;
        float r = Math.round(t * 10) / 10f;   // as Hub.dec: tenths, no ".0"
        return r == Math.round(r) ? String.valueOf(Math.round(r)) : String.valueOf(r);
    }

    /** the operation status as last pushed (1 on), or -1: not heard yet (the climate command's guard) */
    synchronized int op() {
        return op == Integer.MIN_VALUE ? -1 : op;
    }

    /** for the log */
    synchronized String describe() {
        return "operation " + op + ", sync " + sync + ", driver only " + driverOnly + ", " + driverTemp + " / " + passengerTemp;
    }
}
