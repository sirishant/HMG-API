#!/bin/sh
# Offline replay of the cluster compass's dead band (CompassBand) over drive logs: flips before and
# after, the lag added to genuine changes. Reads only the logcat files or folders given (drive logs
# stay out of the repo). See tools/replay/hmgapi/mods/creta/CompassReplay.java.
#   sh tools/compass-replay.sh [--hold DEG] [--turn DEG_S] [--pair MS] [--lead MS] [--cap MS] [--sweep] [-v] PATH...
set -e
D=$(cd "$(dirname "$0")/.." && pwd)
CP=$(mktemp -d); trap 'rm -rf "$CP"' EXIT
javac --release 8 -Xlint:-options -nowarn -d "$CP" "$D/src/hmgapi/mods/creta/CompassBand.java" \
    "$D/tools/replay/hmgapi/mods/creta/CompassReplay.java"
java -cp "$CP" hmgapi.mods.creta.CompassReplay "$@"
