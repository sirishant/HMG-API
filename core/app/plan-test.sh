#!/bin/sh
# Off-car test of how the app's Apply dialog groups an engine plan (core/app/java/hmgapi/app/PlanLines.java):
# each kind of line Engine writes lands under its heading, without md5s, and what the owner doesn't
# need (same, wrote, ok, the built-in safety list) is left out.
set -e
cd "$(dirname "$0")/../.."
CP=$(mktemp -d); trap 'rm -rf "$CP"' EXIT
javac -encoding UTF-8 --release 8 -Xlint:-options -nowarn -d "$CP" core/app/java/hmgapi/app/PlanLines.java core/app/java/hmgapi/app/ModFacts.java core/app/java/hmgapi/app/MapLine.java
got=$(java -cp "$CP" hmgapi.app.PlanLines --mods <<'P'
change   /system/app/GPM.apk wireless-carplay-aa -> 0123456789abcdef0123456789abcdef
update   /system/framework/framework.jar hello,adb -> 0123456789abcdef0123456789abcdef
restore  /system/etc/x.cfg (stock)
same     /system/app/Y.apk
wrote    /system/app/GPM.apk
setting  persist.service.adb.tcp.enable = 0 [adb], stock 1
update   kilowatch 1.0.0 -> 1.1.0 (staged by the automatic check)
hooks    watchdog: framework.HevService.x capped to observe
hooks    foo won't load: point x refused
optional kilowatch runs without hmgapi.vehicle
network  wlan0 allows 5000-5001
note     GPM keeps running while /system/app/GPM.apk changes
warning  /system/etc/audio_effects.conf: eq: crashed
WARNING: the car's ADB TCP switch is on: phones get no address on the hotspot
problem  /system/app/GPM.apk wireless
left out: foo: app com.x is already bar's
hooks are off on this car (no map): mods apply without their hooks
safe mode is on (owner): the mods' files change as planned, but none of them runs until it's off
held     GPM stay off: an apply didn't finish
safety   process com.hkmc.system.app.rearcamera: the rear camera (no mod, built in)
nothing changed: 1 problem(s)
  eq needs foo
P
)
want="Warnings: /system/etc/audio_effects.conf: eq: crashed
Warnings: the car's ADB TCP switch is on: phones get no address on the hotspot
Warnings: /system/app/GPM.apk wireless
Warnings: foo: app com.x is already bar's
Warnings: hooks are off on this car (no map): mods apply without their hooks
Warnings: safe mode is on (owner): the mods' files change as planned, but none of them runs until it's off
Warnings: GPM stay off: an apply didn't finish
Warnings: nothing changed: 1 problem(s)
Warnings: eq needs foo
Mod updates: kilowatch 1.0.0 -> 1.1.0 (staged by the automatic check)
System files: /system/app/GPM.apk wireless-carplay-aa
System files: /system/framework/framework.jar hello,adb
System files: back to stock: /system/etc/x.cfg (stock)
Settings: persist.service.adb.tcp.enable = 0 [adb], stock 1
Hook limits: watchdog: framework.HevService.x capped to observe
Hook limits: foo won't load: point x refused
Hook limits: kilowatch runs without hmgapi.vehicle
Network: wlan0 allows 5000-5001
Notes: GPM keeps running while /system/app/GPM.apk changes
mods: [adb, hello, kilowatch, wireless-carplay-aa]"
if [ "$got" = "$want" ]; then
    echo "ok    an engine plan's $(echo "$want" | wc -l) lines for the owner under their headings, md5s and same/wrote/safety left out; the header counts 4 mods, not lines"
else
    echo "FAIL  the Apply dialog's groups"
    printf 'want:\n%s\ngot:\n%s\n' "$want" "$got"
    exit 1
fi

# one mod's facts on the Mods screen (ModFacts): its lines (not another mod's, not a path holding its
# id), its files and settings, and a row per hook point it asks for with its state from the hooks lines
got=$(ALIASES=core/hookpoints-aliases.json java -cp "$CP" hmgapi.app.ModFacts dmm framework.Gear.state=change framework.ModeManager.currentMode=observe \
    framework.HevService.batteryConditioningSetting=observe launcher.Home.show=observe gpm.receiver.destroy=observe \
    gpm.navigation_status.status=observe btsettings.projection_helper.open_wireless_page=observe \
    bluetoothsettings.ProjectionHelper.deviceConnectionsAvailable=observe command:seat_heat command:hazard=allowed <<'P'
change   /system/app/GPM.apk dmm,wireless -> 0123456789abcdef0123456789abcdef
same     /system/framework/framework.jar hello,dmm
change   /system/app/Other.apk wireless -> 0123456789abcdef0123456789abcdef
change   /data/hmgapi/mods/dmm/x.cfg other -> 0123456789abcdef0123456789abcdef
setting  persist.dmm.mode = 1 [dmm]
same     setting persist.dmm.x = 2 [dmm]
hooks    dmm: optional hook point bluetoothsettings.ProjectionHelper.deviceConnectionsAvailable isn't mapped on this car (no match): the mod loads without that hook
hooks    dmm: hook point bluetoothsettings.ProjectionHelper.openWirelessPage never runs here: its app is not installed on this car; the mod's other hooks load
hooks    dmm: hook point framework.Gear.state allows observe hooks only (other parts of the car act on what it returns): this mod's change hook on it is off, its other hooks load
hooks    dmm: hook point launcher.Home.show never runs here: its app is not installed on this car; the mod's other hooks load
hooks    framework.ModeManager.currentMode: dmm (observe), other (change) share it
P
)
want="hooks: 4 of 8 here
changes: 2 files, 2 settings, hotspot
file: /system/app/GPM.apk  (with the next apply)
file: /system/framework/framework.jar
row: Gear | framework.Gear.state | Change | Off here (watch only)
row: Current mode | framework.ModeManager.currentMode | Watch | Loaded | Shared
row: Battery conditioning setting | framework.HevService.batteryConditioningSetting | Watch | Loaded
row: Home | launcher.Home.show | Watch | Never runs here
row: Receiver destroy | androidauto.Receiver.destroy | Watch | Loaded
row: Navigation status | androidauto.NavigationStatus.status | Watch | Loaded
row: Open wireless page | bluetoothsettings.ProjectionHelper.openWirelessPage | Watch | Never runs here
row: Device connections available | bluetoothsettings.ProjectionHelper.deviceConnectionsAvailable | Watch | Never runs here (optional)
row: Seat heat | command seat_heat | Command | Asks once
row: Hazard | command hazard | Command | Allowed"
if [ "$got" = "$want" ]; then
    echo "ok    a mod's facts from the plan: its own lines only, 4 of 8 hook points (old ids renamed, #566's optional ones), files and settings, a row per point and command with its answer"
else
    echo "FAIL  ModFacts"
    printf 'want:\n%s\ngot:\n%s\n' "$want" "$got"
    exit 1
fi

# a line is a mod's only with its id as a whole word among the mods, never inside a path or another id
got=$(java -cp "$CP" hmgapi.app.ModFacts --mine <<'P'
dmm|change   /system/app/GPM.apk dmm -> 1a2b
dmm|update   /system/framework/framework2.jar hello,dmm -> 9f
dmm|setting  persist.dmm.mode = 1 [dmm]
dmm|setting  persist.x = 1 [hello, dmm]
dmm|hooks    dmm: hook point framework.Gear.state never runs here
dmm|change   /system/app/dmm.apk hello -> 1a2b
dmm|change   /system/app/X.apk dmm2,hello -> 1a2b
dmm|change   /system/app/X.apk mydmm -> 1a2b
dmm|setting  persist.dmm.mode = 1 [hello]
P
)
want="yes
yes
yes
yes
no
no
no
no
no"
if [ "$got" = "$want" ]; then
    echo "ok    a plan line is a mod's only with its id as a whole word among the mods (4 that are; 5 that aren't: a path, a longer id, a setting's name, a hooks line, which rows() reads by its prefix)"
else
    echo "FAIL  ModFacts.mine"
    printf 'want:\n%s\ngot:\n%s\n' "$want" "$got"
    exit 1
fi

# no anonymous Drawable where Android 4.4 may copy it: a state list or LayerDrawable being mutated
# (a CheckBox ticked) calls getConstantState().newDrawable() on each one, and an anonymous Drawable
# has none (NullPointerException, Settings > Wi-Fi). Only glow(), a plain background, may be one.
anon=$(grep -n 'new Drawable() {' core/app/java/hmgapi/app/*.java | grep -v 'Ui.java:.*' || true)
glow=$(grep -c 'new Drawable() {' core/app/java/hmgapi/app/Ui.java || true)
if [ -z "$anon" ] && [ "$glow" = 1 ] && grep -q 'static Drawable glow() {' core/app/java/hmgapi/app/Ui.java; then
    echo "ok    no anonymous Drawable but glow() (a background): drawables in state lists and layers have a ConstantState"
else
    echo "FAIL  an anonymous Drawable besides glow(): give it a ConstantState (see Ui.TickBox)"
    printf '%s\n' "$anon"
    exit 1
fi

# before the first plan: nothing claims Loaded
got=$(echo none | java -Dfile.encoding=UTF-8 -Dsun.stdout.encoding=UTF-8 -cp "$CP" hmgapi.app.ModFacts dmm framework.Gear.state=change)
want="hooks: Checking…
changes: Checking…
row: Gear | framework.Gear.state | Change | Checking…"
if [ "$got" = "$want" ]; then
    echo "ok    before the first plan a mod's points say Checking…, not Loaded"
else
    echo "FAIL  a mod's facts before the first plan"
    printf 'want:\n%s\ngot:\n%s\n' "$want" "$got"
    exit 1
fi

# Settings, Hook map: engine map's line (CarMap.describe) as facts (MapLine)
got=$(java -cp "$CP" hmgapi.app.MapLine \
    "hook map: verified for Test (usa 260507), hooks on, 3 point(s) not mapped (their features and mods are off)" \
    "hook map: probed for Test (usa 260507, mapped on this car), hooks on, 2 point(s) mapped on this car (reads and observe hooks)" \
    "hook map: mismatch, hooks off (framework.jar isn't the map's build)")
want="Hook map: Checked on a car
HMG-API's hooks: On
Points not mapped: 3 points (their features and mods are off)
Hook map: Mapped on this car, checked here
HMG-API's hooks: On
Points mapped on this car: 2 points
Hook map: Doesn't fit this car's software
HMG-API's hooks: Off
Why: framework.jar isn't the map's build"
if [ "$got" = "$want" ]; then
    echo "ok    engine map's line as Hook map facts: the map's state in words, hooks, points mapped here and not, why"
else
    echo "FAIL  MapLine"
    printf 'want:\n%s\ngot:\n%s\n' "$want" "$got"
    exit 1
fi

# a full-screen panel with action buttons (ProgressActivity, AskActivity) and a dialog (Ui.Ask)
# keep the buttons out of the scrolling middle, so a panel taller than the screen can't push the
# restart/allow buttons off it.
# Ui.FitColumn caps the column at the screen height and its weighted child (the scroll) gives up
# the room; the buttons are added to the FitColumn after it, not into the ScrollView's page.
fit=$(grep -c 'class FitColumn' core/app/java/hmgapi/app/Ui.java || true)
if [ "$fit" = 1 ] \
    && grep -q 'new Ui.FitColumn' core/app/java/hmgapi/app/ProgressActivity.java \
    && grep -q 'side.addView(buttons' core/app/java/hmgapi/app/ProgressActivity.java \
    && grep -q 'new Ui.FitColumn' core/app/java/hmgapi/app/AskActivity.java \
    && grep -q 'side.addView(buttons' core/app/java/hmgapi/app/AskActivity.java \
    && grep -q 'new FitColumn' core/app/java/hmgapi/app/Ui.java; then
    echo "ok    the panel/dialog buttons are pinned below a FitColumn scroll, not inside it"
else
    echo "FAIL  a full-screen panel's buttons must sit below a Ui.FitColumn scroll (see ProgressActivity), so a tall panel can't clip them"
    exit 1
fi
