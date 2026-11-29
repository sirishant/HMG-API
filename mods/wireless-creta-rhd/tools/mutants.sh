#!/bin/sh
# Must-fail mutants: each breaks one rule of the Creta display (CretaRhd.java) or the Android Auto
# compass (AaCompass.java) on purpose, and the host test (test.sh) has to catch it. Run after changing a rule or its checks:
#   sh tools/mutants.sh            every mutant
#   sh tools/mutants.sh latch      only the ones whose name has "latch"
set -e
cd "$(dirname "$0")/.."
A=../wireless-carplay-aa
W=$(mktemp -d); trap 'rm -rf "$W"' EXIT
S=$(find "$A/tools/aaturns/stubs" -name '*.java' ! -path '*/android/content/Context.java' ! -path '*/android/os/Handler.java')
ONLY=${1:-}
python3 - "$W" "$ONLY" <<'PY'
import sys, os
w, only = sys.argv[1], sys.argv[2]
# name: [(old, new), ...]: every old must be in the source exactly once
M = {
    "start ignores the speed": [("if (!(kmh >= 0f && kmh <= SPEED_MAX_KMH)) return", "if (true) return")],
    "no town floor": [("NEAR_TURN_MIN_M = 150", "NEAR_TURN_MIN_M = 0")],
    "no highway ceiling": [("NEAR_ROUNDABOUT_MAX_M = 800", "NEAR_ROUNDABOUT_MAX_M = 5000")],
    "roundabout timed as a turn": [("(roundabout ? NEAR_ROUNDABOUT_S : NEAR_TURN_S)", "NEAR_TURN_S")],
    "no latch (flips back to the card as the car slows)": [("if (key.equals(latchKey) && m <= latchSpan + NEAR_REARM_M) return true;", "")],
    "latch never lets go": [("m <= latchSpan + NEAR_REARM_M", "true")],
    "bar on the car's fixed 400 m": [("latchBySpeed && latchSpan > 0 ?", "false ?")],
    "no glide": [("handler.postDelayed(glideTick, GLIDE_TICK_MS);", "")],
    "glide below 0": [("if (m < 0) return 0;", ""), ("mapsShown(Math.max(0, Math.round(m)))", "mapsShown(Math.round(m))")],
    "glide past 1.5 s": [("Math.min(Math.max(0L, n - at), GLIDE_MAX_MS)", "Math.max(0L, n - at)"),
                         ("n - at >= GLIDE_MAX_MS ||", "")],
    "glide above Maps' value": [("return Math.min(maps, mapsShown(", "return Math.max(maps, mapsShown(")],
    # three guards keep the glide inside a step: stopped on a new step, the tick checks the distance is
    # this step's, and a glide frame goes out only for a near scene; the mutant drops all three
    "glide across a step": [("                staleDistance = true;\n                stopGlide();", "                staleDistance = true;"),
                            ("if (lastType < 0 || !fresh()) return;\n            render(now(), true);", "if (lastType < 0) return;\n            render(now(), true);"),
                            ("if (glide && (!nr || (distance == sentDistance", "if (glide && ((distance == sentDistance")],
    "glide sends unchanged frames": [("(distance == sentDistance && level == sentLevel)", "false")],
    "no hold against a step back up": [("return shownM >= 0 && m > shownM && m - shownM <= BACKSTEP_M ? shownM : m;", "return m;")],
    "new step's frame before its distance (1.3.9)": [("        if (staleDistance) {\n            // the new step", "        if (false) {\n            // the new step")],
    "a route's first step doesn't wait": [("if (!key.equals(stepKey) || e3Value < 0) {", "if (!key.equals(stepKey)) {"),
                                          ("if (stepKey != null || e3Value < 0) {", "if (stepKey != null) {")],
    "no frame when the distance never comes": [("            render(now(), false);\n        }\n    };", "        }\n    };")],
    "no hold sent to the car navigation": [("if (car != null) car.arrivalHold(ARRIVED_HOLD_MS - shown + ARRIVED_HOLD_MARGIN_MS);", "")],
    "hold never ended": [("        holding = false;\n        if (car != null) car.arrivalHold(0);", "        holding = false;")],
    "hold rewrites every frame": [("|| !(args[0] instanceof Integer) || (Integer) args[0] != TYPE_COMPASS) return false;", ") return false;")],
    "hold ignores its end": [("if (nowMs >= holdUntilMs || args == null", "if (args == null")],
    # 1.4.2: the distance beside the lane strip (updateRemainDis)
    "metres from 1000 sent as metres (not drawn)": [("if (m < 1000) return new int[] {m, Cluster.UNIT_M, 0, REMAIN_TG};", "if (m < 100000) return new int[] {m, Cluster.UNIT_M, 0, REMAIN_TG};")],
    "km without its tenths": [("return new int[] {t / 10, unit, t % 10, REMAIN_TG};", "return new int[] {t / 10, unit, REMAIN_NO_DECIMAL, REMAIN_TG};")],
    "tenths cut, not rounded": [("tenths(Math.round(distance * 10f), unit)", "tenths((int) (distance * 10f), unit)"), ("tenths((m + 50) / 100, Cluster.UNIT_KM)", "tenths(m / 100, Cluster.UNIT_KM)")],
    "junction picture (TG 1)": [("REMAIN_TG = 0;", "REMAIN_TG = 1;")],
    "no distance with a lane frame": [("if (lanesSent) remain(true);", "")],
    "distance sent without lanes": [("int[] r = lanesOn && cardIsStep() ?", "int[] r = cardIsStep() ?")],
    "the last step's distance beside new lanes": [("return !staleDistance && sentDistance >= 0f", "return sentDistance >= 0f")],
    "unchanged distance resent every frame": [("if (!force && java.util.Arrays.equals(r, remainSent)) return;", "")],
    "not cleared at guidance end": [("        lanesOn = false;\n        clearRemain();\n        remainSaid = false;", "        remainSaid = false;")],
    "not cleared at session end": [("                lanesOn = false;\n                clearRemain();\n            }", "            }")],
}
# Android Auto's car compass (AaCompass.java), caught by AaCompassTest
C = {
    "compass mirrored like the cluster": [("return heading == 360 ? 0f : heading;", "return heading == 360 ? 0f : 360 - heading;")],
    "360 not north": [("return heading == 360 ? 0f : heading;", "return heading;")],
    "sent before any heading": [("            if (bearingE6 < 0) {\n                        waitQuietly(repeatMs);\n                        continue;\n                    }", "")],
    "stale heading still sent": [("if (staleMs > 0 && ageMs > staleMs) {", "if (false) {")],
    "sent only on a change (no repeat)": [("if (!changed && sent > 0 && since < interval) {", "if (!changed && sent > 0) {")],
    "stop doesn't end the session": [("                sessionGen++;\n                sink = null;\n                worker = null;", "                worker = null;")],
    "first heading logged every time": [("                            firstSaid = true;\n", "")],
    # 1.4.2: slow only, and the heading's log
    "sent at any speed (no pause)": [("} else if (!paused && known && v > PAUSE_KMH) {", "} else if (false) {")],
    "no hysteresis (sending again at 15)": [("if (paused && (!known || v <= RESUME_KMH)) {", "if (paused && (!known || v <= PAUSE_KMH)) {")],
    "unknown speed pauses": [("if (paused && (!known || v <= RESUME_KMH)) {", "if (paused && known && v <= RESUME_KMH) {"),
                             ("} else if (!paused && known && v > PAUSE_KMH) {", "} else if (!paused && !(v <= PAUSE_KMH)) {")],
    "heading changes logged with no limit": [("type != loggedType) && n - loggedAt >= logMs) {", "type != loggedType)) {")],
    "small heading changes logged": [("apartE6(loggedE6, e6) >= LOG_DEG * 1000000", "apartE6(loggedE6, e6) > 0")],
    "heading change not logged while paused (only when sent)": [("                if (sink != null) {\n                    if (loggedE6 < 0) {", "                if (sink != null && lastKmh <= PAUSE_KMH) {\n                    if (loggedE6 < 0) {")],
    "unchanged heading logged every time": [("                        frozenSaid = true;\n", "")],
    "unchanged heading ignores the speed": [("if (known && v >= FROZEN_KMH) {", "if (true) {")],
    "unchanged heading ignores changes": [("&& n - Math.max(fastSince, changedAt) >= frozenMs) {", "&& n - fastSince >= frozenMs) {")],
    "a stop doesn't restart the unchanged count": [("            } else {\n                        fastSince = -1;\n                    }", "            }")],
}
n = 0
for target, test, src_file, muts in (("CretaRhd.java", "hmgapi.mods.wireless.CretaRhdTest", "src/hmgapi/mods/creta/CretaRhd.java", M),
                                     ("AaCompass.java", "hmgapi.mods.creta.AaCompassTest", "src/hmgapi/mods/creta/AaCompass.java", C)):
    src = open(src_file).read()
    for name, edits in muts.items():
        if only and only not in name:
            continue
        s = src
        for old, new in edits:
            if s.count(old) != 1:
                sys.exit("mutant %r: %r found %d times" % (name, old, s.count(old)))
            s = s.replace(old, new)
        d = os.path.join(w, "m%02d" % n)
        os.makedirs(d)
        open(os.path.join(d, target), "w").write(s)
        open(os.path.join(d, "name"), "w").write(name)
        open(os.path.join(d, "target"), "w").write(target)
        open(os.path.join(d, "test"), "w").write(test)
        n += 1
PY
fails=0
for d in "$W"/m*; do
    name=$(cat "$d/name")
    mkdir -p "$d/src/hmgapi/mods/creta" "$d/cp"
    cp src/hmgapi/mods/creta/*.java "$d/src/hmgapi/mods/creta/"
    t=$(cat "$d/target")
    cp "$d/$t" "$d/src/hmgapi/mods/creta/$t"
    if ! javac --release 8 -Xlint:-options -nowarn -d "$d/cp" $S $(find tools/stubs tools/test "$d/src/hmgapi/mods/creta" -name '*.java' ! -name CretaMod.java) \
        "$A/src/hmgapi/mods/wireless/AaTurns.java" "$A/src/hmgapi/mods/wireless/api/TurnDisplay.java" 2>"$d/javac.txt"; then
        echo "BAD   $name: doesn't compile"; sed -n 1,5p "$d/javac.txt"; fails=1; continue
    fi
    if java -cp "$d/cp" "$(cat "$d/test")" >"$d/out.txt" 2>&1; then
        echo "MISS  $name: the test passes with it"; fails=1
    else
        echo "ok    $name: $(grep -c '^FAIL' "$d/out.txt") checks fail"
    fi
done
[ $fails = 0 ] && echo "ok    every mutant caught" || { echo "FAILED"; exit 1; }
