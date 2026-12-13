package com.hkmc.micom;

/**
 * Compile-only signature of the car's SystemListener (automotive.jar, on the boot classpath):
 * ISystemListener.Stub with every callback empty, for listeners added with the car system
 * service's addListener. Never in hmgapi-hook.jar; the car's own class is used at run time.
 * Only the callbacks HMG-API overrides are here.
 */
public class SystemListener extends android.os.Binder {
    public SystemListener() {}

    /** the parking brake (the service logs it as "Parking Brake status changed") */
    public void onParkingStatus(boolean on) {}

    /** reverse gear */
    public void onReverseStatus(boolean on) {}

    /** gear P: 1 in P, 0 not (on the Creta Electric 0 until the car is READY) */
    public void onGearPStatus(int status) {}

    /** the gear message (SystemProtocol.GearStatus: P 0, D 5, N 6, R 7, none 0xff) */
    public void onGearStatus(int gear) {}

    /** the electronic parking brake (the regulation message) */
    public void onEPBStatus(int status) {}

    /** the parking brake as a number */
    public void onParkingBrakeStatus(int status) {}

    /** the outside temperature, as the car gives it */
    public void onAmbientCelciusTempChanged(int temp) {}

    /** doors, as the car gives them */
    public void onDoorStatus(int status) {}

    /** the range (distance to empty), as the car gives it */
    public void onDTEInfoChanged(int a, int b) {}
}
