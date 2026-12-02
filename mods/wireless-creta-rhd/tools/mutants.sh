#!/bin/sh
# Must-fail mutants: each breaks one rule of the Creta display (CretaRhd.java), the Android Auto
# compass (AaCompass.java), the GPS location's bearing (AaLocation.java) or the cluster compass's dead band (CompassBand.java) on purpose, and the host test (test.sh) has to catch it. Run after changing a rule or its checks:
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
    "no distance with a lane frame": [("if (step != null && showLanes(now())) remain(true);", "if (step != null) showLanes(now());")],
    "distance sent without lanes": [("int[] r = lanesOn && cardIsStep() ?", "int[] r = cardIsStep() ?")],
    # (1.4.2's "the last step's distance beside new lanes", dropping !staleDistance from cardIsStep, can't fail since 1.4.3:
    # a new step's lanes wait for its window, which waits for its distance; the check stays as a guard)
    "unchanged distance resent every frame": [("if (!force && java.util.Arrays.equals(r, remainSent)) return;", "")],
    "not cleared at guidance end": [("        lanesOn = false;\n        clearRemain();\n        remainSaid = false;", "        remainSaid = false;")],
    "not cleared at session end": [("                lanesOn = false;\n                clearRemain();\n                headEnd(", "                headEnd(")],
    # 1.4.3: when the lanes (and the distance beside them) show
    "lanes: no window (at any distance, as 1.4.2)": [("boolean show = open && cardIsStep()", "boolean show = cardIsStep()")],
    "lanes: shown before the card has a distance (an empty box beside them)": [("boolean show = open && cardIsStep() && remainOf(sentDistance, sentUnit) != null;", "boolean show = open;")],
    "lanes: window ignores the speed": [("if (Float.isNaN(kmh) || kmh < 0f || kmh > SPEED_MAX_KMH) return LANES_M;", "if (true) return LANES_M;")],
    "lanes: no 200 m floor": [("LANES_MIN_M = 200", "LANES_MIN_M = 0")],
    "lanes: no 1000 m ceiling": [("LANES_MAX_M = 1000", "LANES_MAX_M = 5000")],
    "lanes: 15 s ahead like the near scene": [("LANES_S = 25f", "LANES_S = 15f")],
    "lanes: no speed shows them at any distance": [("LANES_M = 500", "LANES_M = 100000")],
    "lanes: a km distance opens the window": [("return unitValue == UNIT_METERS ? glided(n) : -1;", "return exactM;")],
    "lanes: not latched (off as the car slows)": [("if (key.equals(laneOpenKey)) {", "if (false) {")],
    "lanes: the latch never lets go": [("if (m >= 0 && m <= laneOpenSpan + NEAR_REARM_M) return true;", "if (true) return true;")],
    "lanes: the window carries over to the next step": [("if (key.equals(laneOpenKey)) {", "if (laneOpenKey != null) {")],
    "lanes: added lanes wait for Maps' next distance": [("if (step != null && showLanes(now())) remain(true);", "")],
    "lanes: the near scene doesn't keep them": [("boolean nearOn = key.equals(latchKey);", "boolean nearOn = false;")],
    "lanes: the window kept across routes": [("        laneWant = null;\n        laneWantKey = null;\n        laneOpenKey = null;", "        laneWant = null;\n        laneWantKey = null;")],
    "lanes: session end leaves the lanes on": [("if (lanesOn) cluster.laneInfo(NO_LANES);", "")],
    "lanes: held-back line every frame": [("if (key == null || key.equals(laneHeldSaid) || !fresh() || car == null) return;", "if (key == null || !fresh() || car == null) return;")],
    "lanes: on line every time": [("if (key == null || key.equals(laneOnSaid) || car == null) return;", "if (key == null || car == null) return;")],
    # 1.4.2: "head this way" at a route's start
    "head: any step type": [("if (maneuver == MANEUVER_DEPART) {", "if (true) {")],
    "head: cardinal by prefix (northeast read as north)": [("if (CARDINALS[i].equals(w)) return i * 45;", "if (w.startsWith(CARDINALS[i])) return i * 45;")],
    "head: case-sensitive": [("String s = text.trim().toLowerCase(java.util.Locale.ROOT);", "String s = text.trim();")],
    "head: nothing may follow the cardinal": [("while (end < s.length() && !Character.isWhitespace(s.charAt(end))) end++;", "end = s.length();")],
    "head: the cue not read": [("for (int f = 2; f <= 4 && b < 0; f += 2) {", "for (int f = 2; f <= 2 && b < 0; f += 2) {")],
    "head: mirrored like the roundabouts": [("cluster.tbtInfo(TYPE_HEAD, 0, rel, 0f,", "cluster.tbtInfo(TYPE_HEAD, 0, (360f - rel) % 360f, 0f,")],
    "head: heading minus bearing": [("int d = ((bearing - heading) % 360 + 360) % 360;", "int d = ((heading - bearing) % 360 + 360) % 360;")],
    "head: angle cut, not rounded": [("return Math.round(d / COMPASS_STEP) * COMPASS_STEP % 360f;", "return (int) (d / COMPASS_STEP) * COMPASS_STEP % 360f;")],
    "head: 360 not wrapped to 0": [("return Math.round(d / COMPASS_STEP) * COMPASS_STEP % 360f;", "return Math.round(d / COMPASS_STEP) * COMPASS_STEP;")],
    "head: sent with the card's distance": [("cluster.tbtInfo(TYPE_HEAD, 0, rel, 0f,", "cluster.tbtInfo(TYPE_HEAD, 0, rel, lastDistance,")],
    "head: a stale heading starts it": [("boolean headingOk = headingDeg >= 0 && n - headingAt <= HEAD_HEADING_FRESH_MS;", "boolean headingOk = headingDeg >= 0;")],
    "head: 3 s old is stale": [("n - headingAt <= HEAD_HEADING_FRESH_MS", "n - headingAt < HEAD_HEADING_FRESH_MS")],
    "head: no 150 m floor": [("|| exactM < HEAD_MIN_M) return false;", "|| exactM < 0) return false;")],
    "head: starts during a near scene": [("if (nr || dest || !headingOk || !fresh()", "if (dest || !headingOk || !fresh()")],
    "head: a near scene doesn't end it": [("            if (nr) {\n                headEnd(\"a near scene\", true);\n                return false;\n            }\n", "")],
    "head: the destination doesn't end it": [("            if (dest) {\n                headEnd(\"toward the destination\", true);\n                return false;\n            }\n", "")],
    "head: a stale heading ends it for good": [("headEnd(\"the car's heading is stale (back when it's fresh)\", false);", "headEnd(\"the car's heading is stale (back when it's fresh)\", true);")],
    "head: never ends on the distance": [("if (headFirstM >= 0 && exactM >= 0 && exactM <= headFirstM - HEAD_DRIVEN_M) {", "if (false) {")],
    "head: back after a stale heading counts 100 m afresh": [("            if (headFirstM < 0) headFirstM = exactM;\n            headRel = -1f;", "            headFirstM = exactM;\n            headRel = -1f;")],
    "head: pointing ahead ends it at any speed": [("> HEAD_AHEAD_DEG || !(v >= HEAD_MOVING_KMH)) {", "> HEAD_AHEAD_DEG) {")],
    "head: pointing ahead ends it at once": [("if (n - headAheadAt < HEAD_AHEAD_MS) return false;", "")],
    "head: pointing ahead never ends it": [("if (headAheadAt < 0) headAheadAt = n;", "headAheadAt = n;")],
    "head: turning away doesn't restart the 3 s": [("            headAheadAt = -1;\n            return false;\n        }\n        if (headAheadAt < 0)", "            return false;\n        }\n        if (headAheadAt < 0)")],
    "head: a new step doesn't end it": [("            headEnd(\"the step changed\", false);\n            headDone = false;", "            headDone = false;"),
                                         ("        if (b < 0) headEnd(\"the step changed\", false);\n", "")],
    "head: starts again on the same step": [("if (headBearing < 0 || headDone) return false;", "if (headBearing < 0) return false;")],
    "head: a reroute doesn't let it start again": [("        headDone = false;\n        headFirstM = -1;\n        if (rerouting", "        if (rerouting")],
    "head: no new angle on a heading change": [("if (headRel(headBearing, headingDeg) != headRel) headSend(n);", "")],
    "head: heading lines with no limit": [("rel != headRel && n - headLogAt >= HEAD_LOG_MS) {", "rel != headRel) {")],
    "head: heading lines with no change": [("if (headRel >= 0f && rel != headRel && n - headLogAt", "if (headRel >= 0f && n - headLogAt")],
    "head: the bar stays on under it": [("        int t = trapBar(TYPE_HEAD, 0, BAR_OFF, false, n);\n        if (t >= 0 && car != null) car.bar(t);\n", "")],
    "head: not ended at guidance end": [("        headEnd(\"guidance ended\", false);\n", "")],
    # 1.4.2: the compass frames at guidance end keep their direction within the dead band
    "compass after the route: no dead band": [("float deg = CompassBand.keep(kept, headingDeg);", "float deg = clusterDeg(headingDeg);")],
    "compass after the route: the navigation not told": [("                    if (car != null) car.compassShown(deg);\n", "")],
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
# 1.4.2: the cluster compass's dead band (CompassBand.java), caught by CompassBandTest
B = {
    "band: no hold": [("} else if (Math.abs(diff(mirror(heading), shown)) >= releaseDeg) {", "} else if (true) {")],
    "band: a jump of 2 held": [("if (steps != 1) {", "if (steps > 2) {")],
    "band: ahead held (navigation ahead of the heading not passed)": [("<= HALF - holdDeg) {", "< 0f) {")],
    "band: ahead too wide (holds nothing near the boundary)": [("<= HALF - holdDeg) {", "<= HALF + holdDeg) {")],
    "band: ahead by distance from the centre (1.4.4's rule)": [("diff(mirror(heading), shown) * (diff(d, shown) > 0 ? 1 : -1) <= HALF - holdDeg", "Math.abs(diff(mirror(heading), shown)) <= HALF - holdDeg")],
    "band: ahead ignores the change's direction": [("(diff(d, shown) > 0 ? 1 : -1)", "1")],
    "band: a stale heading held": [("boolean fresh = heading >= 0 && now - headingAt <= HEADING_FRESH_MS;", "boolean fresh = heading >= 0;")],
    "band: 3 s old is stale": [("boolean fresh = heading >= 0 && now - headingAt <= HEADING_FRESH_MS;", "boolean fresh = heading >= 0 && now - headingAt < HEADING_FRESH_MS;")],
    "band: a turn held": [("} else if ((turnDegS > 0 && rate >= turnDegS) || pair) {", "} else if (pair) {")],
    "band: same-way changes held": [("} else if ((turnDegS > 0 && rate >= turnDegS) || pair) {", "} else if (turnDegS > 0 && rate >= turnDegS) {")],
    "band: the turn rate over short gaps": [("Math.max(RATE_MIN_MS, now - headingAt)", "(now - headingAt)")],
    "band: a turn while held doesn't release": [("        if (turnDegS > 0 && rate >= turnDegS) return release(now, \"turning, \" + Math.round(rate) + \" deg/s\");\n", "")],
    "band: released at the boundary": [("if (past >= releaseDeg) return release(", "if (past >= HALF) return release(")],
    "band: released the other way too": [("return diff(m, shown) * Math.signum(diff(navi, shown));", "return Math.abs(diff(m, shown));")],
    "band: release sends nothing": [("        float send = headingAt(degrees, now);\n        if (send >= 0) out.send(send);", "        headingAt(degrees, now);")],
    "band: the held frame blanks": [("args[2] = Float.valueOf(o);", "args[0] = Integer.valueOf(0);")],
    "band: holds during a phone's route": [("float o = frame(d, now, shows);", "float o = frame(d, now, true);")],
    "band: a stale heading never releases": [("if (now - headingAt > HEADING_FRESH_MS) return release(now, \"the car's heading is stale\");", "if (false) return -1f;")],
    "band: no longest hold": [("if (holdMaxMs <= 0 || now - pendingAt < holdMaxMs ||", "if (true ||")],
    "band: longest hold ignores the side": [("|| toward(mirror(heading)) <= HALF) return -1f;", ") return -1f;")],
    "band: off keeps the held change": [("        shown = -1f;\n        pending = false;\n    }\n\n    /** our own frame", "        shown = -1f;\n    }\n\n    /** our own frame")],
    "band: our frames never leave a change waiting": [("pending = navi >= 0 && navi != shown && apart(navi, shown) == 1;", "pending = false;")],
    "band: keep with no band": [("RELEASE_DEG ? shown : want;", "HALF ? shown : want;")],
    "band: keep holds with nothing shown": [("        if (shown < 0) return want;\n        return Math.abs", "        return Math.abs")],
    "band: not mirrored": [("return norm(360f - heading);", "return norm(heading);")],
    "band: log lines with no limit": [("if (now - logAt < LOG_MS) {", "if (false) {")],
    "band: no summary": [("if (now - summaryAt < SUMMARY_MS) return;", "if (true) return;")],
    "band: summary with nothing to say": [("if (held + passed + back + released == 0) return;", "")],
    # 1.4.6: a held change while the cluster shows something else (a phone guiding) is dropped without a line
    "band: a held change survives a phone's route (1.4.6)": [("        if (!shows) return drop();\n        if (turnDegS", "        if (turnDegS")],
    "band: the timer releases during a phone's route (1.4.6)": [("        if (!shows) return drop();\n        if (now - headingAt", "        if (now - headingAt")],
    "band: shows() asked on every heading (1.4.6)": [("boolean shows = !pending() || out.shows();   // asked outside", "boolean shows = out.shows();   // asked outside")],
    "band: dropped not counted (1.4.6)": [("        off();\n        dropped++;", "        off();")],
}
# 1.4.6: the GPS location's bearing (AaLocation.java), caught by AaLocationTest
L = {
    "location: no hysteresis (back at 15) (1.4.6)": [("if (kmh <= SLOW_KMH) slow = true;", "if (kmh <= FAST_KMH) slow = true;")],
    "location: replaced at any speed (1.4.6)": [("if (!slow) {\n            moving++;", "if (false) {\n            moving++;")],
    "location: unknown speed replaced (1.4.6)": [("        if (!known) {\n            unknownSpeed++;\n            return Float.NaN;\n        }\n", "")],
    "location: unknown speed counts as slow (1.4.6)": [("        if (known) {\n            if (kmh <= SLOW_KMH)", "        if (!known) slow = true;\n        if (known) {\n            if (kmh <= SLOW_KMH)")],
    "location: stale heading replaced (1.4.6)": [("age > FRESH_MS || ", "")],
    "location: 3 s old is stale (1.4.6)": [("age > FRESH_MS", "age >= FRESH_MS")],
    "location: mirrored like the cluster (1.4.6)": [("% 360 : heading;", "% 360 : (360 - heading) % 360;")],
    "location: stock's rear camera flip not allowed for (1.4.6)": [("boolean flip = state == 1;", "boolean flip = false;")],
    "location: rear camera flip turned the wrong way (stock's 180 kept on top) (1.4.6)": [("float out = flip ? (heading + 360 - REAR_FLIP_DEG) % 360 : heading;", "float out = heading;")],
    "location: rear camera unknown replaced (1.4.6)": [("if (state < 0) {", "if (false) {")],
    "location: front view ignored (1.4.6)": [("return Boolean.TRUE.equals(frontOn.invoke(pgs)) ? 0 : 1;", "return 1;")],
    "location: any reportLocation is stock's (1.4.6)": [("if (m.getReturnType() != void.class || Modifier.isStatic(m.getModifiers())) return null;", "")],
    "location: lines with no limit (1.4.6)": [("if (now - logAt >= LOG_MS) {", "if (true) {")],
    "location: 20 deg apart logged (1.4.6)": [("} else if (d > LOG_DEG) {", "} else if (d >= LOG_DEG) {")],
    "location: first line every time (1.4.6)": [("            firstSaid = true;\n            logAt = now;", "            logAt = now;")],
    "location: no summary (1.4.6)": [("if (!end && now - summaryAt < SUMMARY_MS) return;", "if (true) return;")],
    "location: session end doesn't flush the summary (1.4.6)": [("            if (summaryAt != Long.MIN_VALUE) summary(now, lines, true);\n", "")],
}
n = 0
for target, test, src_file, muts in (("CretaRhd.java", "hmgapi.mods.wireless.CretaRhdTest", "src/hmgapi/mods/creta/CretaRhd.java", M),
                                     ("AaCompass.java", "hmgapi.mods.creta.AaCompassTest", "src/hmgapi/mods/creta/AaCompass.java", C),
                                     ("CompassBand.java", "hmgapi.mods.creta.CompassBandTest", "src/hmgapi/mods/creta/CompassBand.java", B),
                                     ("AaLocation.java", "hmgapi.mods.creta.AaLocationTest", "src/hmgapi/mods/creta/AaLocation.java", L)):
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
    if ! javac --release 8 -Xlint:-options -nowarn -d "$d/cp" $S $(find tools/stubs tools/test tools/replay "$d/src/hmgapi/mods/creta" -name '*.java' ! -name CretaMod.java) \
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
