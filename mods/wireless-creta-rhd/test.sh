#!/bin/sh
# Host test of the Creta display through the Wireless mod's real AaTurns, with stand-ins
# for Android and HMG-API's Cluster/Car that record every cluster call; then Android Auto's car
# compass (AaCompass: the heading convention and the sender, on real threads); the GPS location's bearing (AaLocation); the cluster compass's dead band
# (CompassBand). tools/compass-replay.sh replays drive logs through the dead band (not run here: the logs are private).
set -e
cd "$(dirname "$0")"
A=../wireless-carplay-aa
CP=$(mktemp -d); trap 'rm -rf "$CP"' EXIT
S=$(find "$A/tools/aaturns/stubs" -name '*.java' ! -path '*/android/content/Context.java' ! -path '*/android/os/Handler.java')
javac --release 8 -Xlint:-options -nowarn -d "$CP" $S $(find tools/stubs tools/test tools/replay src/hmgapi/mods/creta -name '*.java' ! -name CretaMod.java) \
    "$A/src/hmgapi/mods/wireless/AaTurns.java" "$A/src/hmgapi/mods/wireless/api/TurnDisplay.java"
java -cp "$CP" hmgapi.mods.wireless.CretaRhdTest
java -cp "$CP" hmgapi.mods.creta.AaCompassTest
java -cp "$CP" hmgapi.mods.creta.AaLocationTest
java -cp "$CP" hmgapi.mods.creta.CompassBandTest
