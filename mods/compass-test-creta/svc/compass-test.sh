#!/system/bin/sh
# One-off compass test: once the car is parked (and Android up 60 s), asks the car navigation's
# process (CompassTest, this mod's hooks there) to step the cluster's compass for about 1.5
# minutes. Runs once (result2; 1.0.0 used result1, and its broadcast never arrived; am -p unsupported here is a guess). Output: the HMG-API tag in the drive log, and what the owner saw.
D=${HMGAPI_DATA:-/data/local/tmp/compass-test-creta}
mkdir -p "$D"
say() {
    echo "$(date) $1"
    log -t HMG-API "[compass-test-creta] $1"
}
toast() {
    am broadcast -a com.hkmc.intent.action.TOAST -e com.hkmc.intent.extra.TOAST_MESSAGE "$1" --ez com.hkmc.intent.extra.TOAST_POPUPSHOWING true >/dev/null 2>&1
}
if [ -f "$D/result2" ]; then
    say "already done: $(cat "$D/result2")"
    exit 0
fi
sleep 60
n=0
while :; do
    p=$(echo $(hmgapid vehicle gear.park))
    [ "$p" = "gear.park 1" ] && break
    n=$((n + 1))
    if [ $n -ge 60 ]; then
        say "not parked for 5 minutes ($p): no test (tried again at the next start)"
        exit 0
    fi
    sleep 5
done
toast "Compass test in 20 s: watch the compass on the cluster (no navigation running). Note which steps move it."
say "parked: starting in 20 s"
sleep 20
r=$(am broadcast -a hmgapi.compasstest.START 2>&1)
say "asked the navigation to start: $(echo $r)"
sleep 110
echo "ran $(date)" > "$D/result2"
say "finished (see the CompassTest lines above)"
