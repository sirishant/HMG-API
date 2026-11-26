#!/bin/sh
# This fork's car, the Creta Electric (stock app_process in stock.txt), through tools/zygote-orders.py:
# from what is on it now (fork 1.1.3, installed with the rc.4-era scripts of 5601b29, NEMESIS 1.16.9,
# so no LivePatch) to this tree (core 1.1.0-rc.10, the Creta fork: upstream's version line) and
# NEMESIS 1.17.1. The chosen road is the clean one: 1.1.3's own uninstall with purge on NEMESIS
# 1.16.9, restart, NEMESIS 1.17.1 onto the stock unit, then this tree as a new install. The update
# road (this tree over 1.1.3) stays as a check of the scripts only: the app refuses a lower version,
# so on the car it could only come through NEMESIS. "nemesis" is NEMESIS 1.17 installed or updated
# to (its watchdog wraps app_process at once and at every restart); "install" and "uninstall" are
# this tree's scripts, and "uninstall" always runs the uninstall.sh the last install saved. No build.
cd "$(dirname "$0")/../.."
# test-all.sh exports HMGAPI_TEST_ENGINE as the compiled engine classes (a folder); install.sh would
# take it for its test engine command and refuse a firmware-reset install that should go on
unset HMGAPI_TEST_ENGINE
fail=0
has() { case "$3" in *"$2"*) echo "ok    $1" ;; *) echo "FAIL  $1: wanted [$2] in [$3]"; fail=1 ;; esac; }
F=5601b29   # core 1.1.3 as installed on the car (install/common unchanged since the 1.1.3 merge)
R=v1.0.2,v1.1.0-rc.8,v1.1.0-rc.9,$F
Z() { python3 tools/zygote-orders.py --stock known --releases $R --order "$1" 2>&1; }
starts() { has "$1" "starts  a build stock.txt knows: $(echo "$2" | sed 's/ / > /g')" "$(Z "$2")"; }
dead() { has "$1" "DEAD    a build stock.txt knows: $(echo "$2" | sed 's/ / > /g')" "$(Z "$2")"; }

out=$(python3 tools/zygote-orders.py --releases $R --order restart 2>&1)
if [ $? = 3 ]; then echo "skip  $out"; exit 0; fi

# the clean road (chosen, with purge; plain uninstall checked too): 1.1.3 uninstalled with its own
# scripts on NEMESIS 1.16.9, restart, NEMESIS 1.17.1 onto stock, 1.1.0-rc.10 as a new install under
# LivePatch (.real), two restarts, later uninstalled
for u in purge uninstall; do
    out=$(Z "install@$F $u restart")
    has "clean ($u): after 1.1.3's own $u and a restart, app_process is stock, no .real, no stock copy" "app_process stock, .real none, stock copy none" "$out"
    C="install@$F $u restart nemesis restart install restart restart"
    starts "clean ($u): NEMESIS 1.17.1 onto stock, then 1.1.0-rc.10 new, two restarts" "$C"
    has "... ($u) the wrapper in .real, stock copy and backup stock" "app_process nemesis-script, .real wrapper, stock copy stock, backup stock, NEMESIS" "$(Z "$C")"
    starts "... ($u) later uninstall of 1.1.0-rc.10, two restarts" "$C uninstall restart restart"
    has "... ($u) stock back in .real, NEMESIS's script left alone" "app_process nemesis-script, .real stock, stock copy none" "$(Z "$C uninstall restart restart")"
    starts "... ($u) later NEMESIS uninstall, then 1.1.0-rc.10's" "$C nemesis-uninstall uninstall restart"
done

# the update road (not taken; scripts only): 1.1.0-rc.10 over 1.1.3 on NEMESIS 1.16.9, restarts, then NEMESIS 1.17.1, restarts
U="install@$F restart install restart restart"
starts "update: 1.1.3, then 1.1.0-rc.10 on NEMESIS 1.16.9" "$U"
starts "... then NEMESIS 1.17.1 and two restarts" "$U nemesis restart restart"
out=$(Z "$U nemesis restart restart")
has "... the wrapper in .real, NEMESIS's script at app_process, the stock copy kept" "app_process nemesis-script, .real wrapper, stock copy stock, backup stock, NEMESIS" "$out"
starts "... a later 1.1.0-rc.10 update (or reinstall) under LivePatch" "$U nemesis restart install restart"
starts "... a later uninstall of 1.1.0-rc.10, restarted twice" "$U nemesis restart uninstall restart restart"
starts "... --purge uninstall, restarted twice" "$U nemesis restart purge restart restart"
starts "... NEMESIS uninstalled first, then 1.1.0-rc.10" "$U nemesis restart nemesis-uninstall restart uninstall restart"
starts "... 1.1.0-rc.10 uninstalled, then NEMESIS (Manager wipe order)" "$U nemesis restart uninstall nemesis-uninstall restart"
starts "... a factory reset, 1.1.0-rc.10 again" "$U nemesis restart factory-reset install restart"
starts "... a factory reset, 1.1.0-rc.10 forced over adb (refused: the script isn't stock)" "$U nemesis restart factory-reset force-install restart"
starts "... a firmware reinstall, then 1.1.0-rc.10" "$U nemesis restart firmware restart install restart"

# the orders that go wrong with 1.1.3's own scripts once NEMESIS 1.17 is on (why 1.1.3 comes off
# before NEMESIS 1.17.1): this tree can't change them, they are here so the
# owner's steps say why
dead "hazard: NEMESIS 1.17 over 1.1.3, then 1.1.3's own uninstall" "install@$F nemesis restart uninstall restart"
dead "hazard: NEMESIS 1.17 over 1.1.3, factory reset, 1.1.3 forced (its stick FORCE)" "install@$F nemesis factory-reset force-install@$F restart"
# ... and the ways out of the first, if NEMESIS 1.17 got on before 1.1.0-rc.10
starts "escape: NEMESIS 1.17 over 1.1.3, then 1.1.0-rc.10 before anything else" "install@$F nemesis restart install restart uninstall restart"
starts "escape: NEMESIS 1.17 over 1.1.3, NEMESIS uninstalled first, then 1.1.3's uninstall" "install@$F nemesis restart nemesis-uninstall uninstall restart"
starts "escape: 1.1.3's uninstall under NEMESIS 1.17, then 1.1.0-rc.10 before the restart" "install@$F nemesis restart uninstall install restart"

# every order of 4 events from a stock unit (1.1.3 installed is one of them), 1.1.3's scripts among the events: none ends dead
# by this tree's install or uninstall
out=$(python3 tools/zygote-orders.py --stock known --releases $R --pass orders --depth ${CRETA_DEPTH:-4} 2>&1); rc=$?
has "no order of ${CRETA_DEPTH:-4} events, 1.1.3's scripts among them, ends dead by this tree's scripts" "0 of them by these scripts" "$out"
[ $rc = 0 ] || echo "$out"
exit $fail
