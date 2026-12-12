#!/bin/sh
# Off-car test of the vehicle commands' guards (vehicle/Commands) against a fake car,
# of what the MICOM watch never writes (vehicle/Scrub), and of the outside
# temperature's -40 rules (vehicle/Ambient), of the front climate's readings (vehicle/Climate), of when the car
# counts as parked and how a car event runs (vehicle/Parking, vehicle/EventRun), of the cluster battery-info cache, and of which 12V source wins (vehicle/Battery12v).
set -e
cd "$(dirname "$0")/../.."
CP=$(mktemp -d)
trap 'rm -rf "$CP"' EXIT
javac --release 8 -Xlint:-options -nowarn -d "$CP" core/runtime/java/hmgapi/vehicle/Commands.java core/runtime/java/hmgapi/vehicle/Scrub.java core/runtime/java/hmgapi/vehicle/Ambient.java core/runtime/java/hmgapi/vehicle/Climate.java core/runtime/java/hmgapi/vehicle/Parking.java core/runtime/java/hmgapi/vehicle/EventRun.java core/runtime/java/hmgapi/vehicle/Gear.java core/runtime/test/hmgapi/vehicle/GearTest.java core/runtime/test/hmgapi/vehicle/CommandsTest.java core/runtime/test/hmgapi/vehicle/AmbientTest.java core/runtime/test/hmgapi/vehicle/ClimateTest.java core/runtime/test/hmgapi/vehicle/ParkingTest.java
javac --release 8 -Xlint:-options -nowarn -d "$CP" core/runtime/java/hmgapi/vehicle/BatteryInfo.java core/runtime/test/hmgapi/vehicle/BatteryInfoTest.java core/runtime/java/hmgapi/vehicle/Battery12v.java core/runtime/test/hmgapi/vehicle/Battery12vTest.java
java -cp "$CP" hmgapi.vehicle.CommandsTest
java -cp "$CP" hmgapi.vehicle.AmbientTest
java -cp "$CP" hmgapi.vehicle.ClimateTest
java -cp "$CP" hmgapi.vehicle.ParkingTest
java -cp "$CP" hmgapi.vehicle.BatteryInfoTest
java -cp "$CP" hmgapi.vehicle.GearTest
java -cp "$CP" hmgapi.vehicle.Battery12vTest
