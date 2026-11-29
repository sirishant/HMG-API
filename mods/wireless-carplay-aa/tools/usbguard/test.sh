#!/bin/sh
# Host test of the Wireless mod's USB reset guard (dipo/UsbGuard): when DiPO's USB power
# cycle (resetUSB) is skipped for the Bluetooth bridge's wireless CarPlay, and when it runs.
set -e
cd "$(dirname "$0")"
CP=$(mktemp -d); trap 'rm -rf "$CP"' EXIT
javac --release 8 -Xlint:-options -nowarn -d "$CP" ../../src/hmgapi/mods/wireless/dipo/UsbGuard.java test/hmgapi/mods/wireless/dipo/UsbGuardTest.java
java -cp "$CP" hmgapi.mods.wireless.dipo.UsbGuardTest
