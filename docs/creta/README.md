# Hyundai Creta Electric India: getting started

Wireless Android Auto and CarPlay, turn-by-turn on the cluster, and EV routing with battery on
arrival in Google Maps (Android Auto) and Apple Maps (CarPlay, where iOS offers it).

**Creta-specific, right-hand drive.** This is for the Creta Electric sold in India, product
`SU2IEV.IND`, head unit software `260430`, and nothing else. The mods refuse any other car, region
or software. There is no guarantee, and you use it at your own risk.

## What runs on our car (December 2026)

Everything on the head unit, and whether it is stock, someone else's work used as is, our fork of
someone else's work, or our own.

**4 December 2026:** our car is now on head unit software **260902** (`V103.001.260902`), stock, with
only HMG-API 1.1.0 installed (hooks off until there is a 260902 map). Everything in the table was
removed for the update; it is the 260430 setup, and the mods come back once they are ported to
260902. Why the update needed a factory reflash first: [firmware-260902.md](firmware-260902.md).

| Part | Version | Status | Source |
|---|---|---|---|
| Head unit software | SU2IEV.IND.0000.V102.001.260430 | **Stock.** No OTA updates taken; MICOM, bootloader and modem never touched | Hyundai |
| NEMESIS (USB handler, LivePatch) | 1.17.2 | **Upstream, unmodified** | [xwtk/hmg_nemesis](https://github.com/xwtk/hmg_nemesis) |
| HMG-API core | 1.1.0-rc.10 | **Forked**: Creta fixes (installer, vehicle service, crash fixes) and extra hook points | this branch |
| Creta hook map (`maps/hyundai/su2iev/ind/260430`) | 521 points | **Forked**: upstream has the 351-point map from our earlier PR; the extra points are here | this branch |
| Wireless CarPlay + Android Auto | 2.5.8 | **Forked** from HMG-API's Wireless mod: Creta car entry, USB-reset skip on a slow wireless CarPlay start, other fixes | this branch (`mods/wireless-carplay-aa`) |
| Creta cluster display (`wireless-creta-rhd`) | 1.4.5 | **Ours**: turn-by-turn on the right-hand-drive cluster, lanes with distance, near scenes, head-this-way arrow, compass. Android Auto recipes credit NEMESIS `projection.tbt` | this branch |
| Projection extras | 1.1.14 | **Ours**: Android Auto drop fix (Bluetooth manager off GPM's reader thread), Bluetooth watchdog, keys, USB-reset hook | this branch |
| Climate (Creta) | 1.0.7 | **Ours**: climate buttons and readings | this branch |
| Drive log (Creta) | 1.1.3 | **Ours**: logs to a USB drive for testing | this branch |
| aa-dpi | 0.3.0 | **Third-party, unmodified** (eliotwass, AwsomeFox; GPL-3.0) | HMG-API catalogue |
| EV routing for Google Maps (`ev-routing-creta`) | 1.0.8 | **Forked** from egmp-aa-ev-feat (via AwsomeFox's HMG-API port): Creta energy model, mass, charge curve | [sirishant/egmp-aa-ev-feat](https://github.com/sirishant/egmp-aa-ev-feat/tree/creta-hmgapi) |
| EV routing for Apple Maps (`carplay-ev-routing-creta`) | 1.0.4 | **Forked** from isaacwisdom's egmp-carplay-ev-routing | [sirishant/egmp-carplay-ev-routing](https://github.com/sirishant/egmp-carplay-ev-routing/tree/creta) |
| ccNC (home screen and apps) | 2.0.6.1 | **Forked** from ccNC 2.0.6: Creta climate encodings, right-hand drive, EV range and energy, start-up screen follows ACC, install gate | [sirishant/ccnc-gen5w](https://github.com/sirishant/ccnc-gen5w/tree/creta-206) |
| EQ Engine | 0.7.8 | **Third-party, unmodified** NEMESIS package (no licence, so not redistributed here) | its author's repo |
| Engine Sound (Creta) | 1.0.3 | **Forked** from NEMESIS's Engine Sound: same-mix alert on the Creta, quicker pedal response | not published yet |

Also in this branch but not run day to day: small test mods used for investigations
(`battery-test-creta`, `belt-test-creta`, `compass-test-creta`, `lamp-test-creta`, `stock-copy-creta`).

## Before you start

- Download everything from the [latest release](https://github.com/sirishant/HMG-API/releases/latest).
- Use a blank FAT32 or exFAT USB drive.
- Stay parked with the car in Ready.
- **Leave Android running for 2 minutes after every start before you restart.** Quick restarts turn
  HMG-API's hooks off.

Already have HMG Leafia Plus, the AA EV package, or NEMESIS's own wireless projection or
turn-by-turn packages? Uninstall them first in NEMESIS Manager > My Packages, newest first, with a real
restart after each: car off, driver's door open, wait for the screen to go dark. NEMESIS won't install
HMG-API next to them.

## 1. Install NEMESIS

1. Copy `ota_package.tar` from [hmg_nemesis](https://github.com/xwtk/hmg_nemesis) to the drive. Don't
   unpack it.
2. Plug it in. "No Supported Files" messages are expected.
3. Engineering Mode > USB Copy > Update DSP > Update OTA. Wait for it to finish and restart.

NEMESIS Manager now shows My Packages, Package Store, Android Apps and Settings. Clear the drive.

**Already have NEMESIS?** Update it to 1.16.7 or later (older versions can't install from the
HMG-API drive): turn on Bluetooth tethering on your phone,
connect it to the car, then NEMESIS Manager > Settings > **Check for updates**. The head unit's Wi-Fi
can't join a phone's Wi-Fi hotspot while it runs wireless projection.

## 2. Install HMG-API and the mods

1. Unzip `hmgapi-1.0.11-nemesis.zip` to the top level of the drive.
2. Plug it in. NEMESIS's Package Store opens with the drive's packages. Install them in this order:
   1. **HMG-API**
   2. **Wireless CarPlay + Android Auto**
   3. **Creta cluster display (RHD)**, **Projection extras**, **EV routing (Creta)**, **CarPlay EV
      routing (Creta)**, **Climate (Creta)** and **Drive log (Creta)**

**Climate (Creta)** sets Driver Only each time the car is turned on with the climate on, until
the front passenger buckles up; then it's back to Sync. When the passenger's knob drops Sync, the
driver's side follows it and Sync comes back on. Sync turned off by hand stays off. The first
time, HMG-API asks on screen whether the mod may press the climate's buttons: tap **Allow**.

**Projection extras** brings back a phone that drops off Bluetooth during a drive, with the car's own
auto-connect (15 s apart at first, then less often). A phone you disconnect on the car's Bluetooth
screen stays off. An iPhone you connect there for phone only or audio only doesn't start CarPlay by
itself for 25 s (with Wireless CarPlay + Android Auto 2.5.3). After a short stop, when the car comes
back on with Android Auto still connected, Android Auto's screen comes back if it was on screen
when the car went off (not over the camera, and not if you've already opened another screen).
About 2 minutes into each wireless Android Auto session the phone asks the car about Bluetooth
pairing; the car's Bluetooth manager can take several seconds to answer while it looks for absent
phones, and Android Auto no longer drops while it waits (1.1.13).

**Creta cluster display (RHD)** also tells Android Auto which way the car faces (the car's own
compass), so Google Maps points the right way while parked or pulling out (1.4.1); from 1.4.2 only
up to walking pace (paused above 15 km/h, back at 10 km/h), where the phone's GPS takes over. 1.4.2
also shows the distance to the turn beside Android Auto's lane picture on the cluster, as the car's
own navigation does, and, when Google Maps starts a route with "Head west" (or another of the eight
directions), an arrow on the cluster pointing that way from the car's nose, as the car's own
navigation does at a route's start, until the car is on its way (a guess at the arrow's convention
until a parked test). With no route, the cluster's compass letters (N, NNE, ...) no longer flick back
and forth when the car points right between two of them: the next letter waits until the car's
heading is 4° past the halfway point (as the car's own compass, it moves at once in a turn, on a
jump of two letters or more, and when the car's heading isn't fresh; at most 10 s otherwise), and
each held letter is in the log.

From 1.4.3 Android Auto's lane picture, and the distance beside it, come on the cluster only as the
turn gets close, timed like the arrow scene: about 25 s before the turn at the car's speed (5-10 s
before the arrow scene), never closer than 200 m nor farther than 1 km, and from 500 m when the speed
can't be read. Google Maps sends lanes about 30 s ahead, on highways from more than 1 km, and they
used to come on as soon as it did. Once on, they stay until the turn is done, through the arrow
scene, also when the car slows down; lanes Maps adds later come on at once. The distance beside them
is always in metres, and the two always come and go together.

From 1.4.4 the compass dead band holds a change only while the car's heading is near the sector
boundary. With the heading still well inside the shown sector (more than 4 degrees before the boundary) the
car navigation, which runs about a second ahead of the broadcast heading, has simply moved first, and its
change goes through at once (1.4.3 held such changes 1.2-7.6 s on the 30 Nov drive). 1.4.5 measures that towards the new
sector, so a heading on the far side of the shown sector's centre counts too (1.4.4 still held one such change
for 1.1 s on 30 Nov at 20:23).

1.4.6 (Android Auto): Google Maps' arrow pointed the wrong way after the car stopped, and did not
move when the phone was turned, so Maps goes by the car's data there. Stock GPM sends the car's GPS
location to the phone with the GPS course as its bearing, which means nothing at a standstill. Now,
while the car is at 10 km/h or less (back above 15) and its heading is fresh, that bearing is the
car's heading; with the rear camera on, the phone still gets the way the car's nose points. Moving,
or with no speed, the stock bearing goes. The log says when the two differ by more than 20 degrees,
with a summary every 5 minutes, so the next drive shows whether this was the cause. Also, a compass
change held when a phone starts guiding is dropped quietly instead of logged later as shown.

With **Wireless CarPlay + Android Auto** 2.5.7, **Projection extras** 1.1.14 and HMG-API's map with
DiPO's USB reset (`dipo.service.reset_usb`), a slow wireless CarPlay start no longer power-cycles the
USB port: a USB drive stays mounted and the car's media player doesn't start on its videos. A wired
iPhone keeps DiPO's own reset.

**EV routing (Creta)** also gives Android Auto apps that read the car's battery, such as ABRP, the
live battery %, range and odometer.
3. **Remove the drive.**
4. Open the app: NEMESIS Manager > My Packages > HMG-API > **Launch**. Tap **Restart unit**.
5. Open the app the same way. Settings > Hook map > **Check the map on this car**. It takes about a
   minute.
6. Tap **Restart unit**.

The app's title bar now says "Hooks on (map checked)", and HMG-API has a tile in the app menu.

## 3. Connect your phone

- **Android:** connect wireless Android Auto from the car's phone connection screen.
- **iPhone:** pair it from the same screen and allow CarPlay. For Apple Maps EV routing, after
  installing or updating CarPlay EV routing, delete the pairing on both the car and the iPhone and
  pair again (iOS keeps what the car offered at the first pairing), then add the car in Apple Maps
  (your picture, then Vehicles).

Keep USB drives out of the port unless you're logging.

## Logs

Use a drive without the install files: with `NEMESIS.data` on it, NEMESIS opens the Package Store
at every start.

- **Drive log:** make a folder `creta-drive-logs` on a drive and leave it plugged in. A log starts
  at every car start. Turn the car off before removing the drive. With no such drive, it logs to the
  head unit instead (at most 40 MB, the oldest part deleted first, and only while the unit has 300
  MB free); the next time the drive is in, those logs move to it as the next `logN` folders, each
  with a `FROM-SYSTEM.txt`, and each file is deleted from the unit only once its copy on the drive
  has the same size and bytes (md5, or a byte compare). With the ignition off for 2 minutes
  (charging with the screen on), the cluster frames aren't logged until it's on again.
- **EV log:** make a folder `egmp-aa-ev-logs` on a drive. Logs copy over whenever it's plugged in.

## Updating

Only use updates from this project's releases. The official HMG-API download doesn't include the
Creta map or the fixes this setup needs. If NEMESIS Manager offers an "HMG-API" update from the
Package Store, decline it.

From HMG-API 1.0.3, update from the app: make a folder `HMGAPI/updates` on a drive and copy the
release's `hmgapi-<version>.zip` and the mod zips into it (only the ones you want). Plug it in, then
in the app **Check USB updates**. Install HMG-API first if it's listed, then the mods. Your settings
stay. Then **Apply changes** and **Restart unit**. NEMESIS Manager's My Packages follows by itself:
HMG-API lists what it installed there at the new versions.

On HMG-API 1.0.1 or 1.0.2 (the 1.3.0 release or earlier), HMG-API only takes updates signed with the
official key, so update once through the Package Store: unzip the new `hmgapi-<version>-nemesis.zip`
to a drive, plug it in, update HMG-API first, then the mods, remove the drive, **Apply changes** and
**Restart unit**. After that, use the app as above.

## If something goes wrong

| What you see | What to do |
|---|---|
| A mod misbehaves | Turn it off in the app, then **Apply changes** |
| "Hooks not running" and no HMG-API tile | Reinstall HMG-API from the drive (section 2, steps 1 and 2), then **Apply changes** and **Restart unit** |
| The app won't open | NEMESIS Manager > My Packages > HMG-API > Uninstall, then restart |
| Android won't start | Use a drive with the `nemesis.zip` contents and an empty file named `NEMESIS.emergency` at its top level |

Uninstalling HMG-API puts every changed file and setting back to stock.

## Findings

What we measured on this car while building the mods, for anyone porting to another Gen5W car:

- [Cluster turn-by-turn](cluster-turn-by-turn.md): turn symbols, near views, the countdown bar, lanes
  and their distance, the head-this-way arrow, and what's still open.
- [Compass](compass.md): the cluster compass with no route, the car's heading to Google Maps and to
  CarPlay.
- [EV routing energy model](ev-model.md): the model sent to Google Maps and how it compares with the
  car's logs and Maps' own arrival %.
- [Android Auto drops about 2 minutes in](bluetooth-aa-drops.md): a stock GPM wait on the car's
  Bluetooth manager, and the fix.
- [Known issues](known-issues.md): the rear camera's slow return, the TUNE knob, the USB reset on a
  slow CarPlay start, and smaller items.
- [MICOM frames](micom-frames.md): only the frames these mods send or decoded.
- [Head unit software 260902](firmware-260902.md): why the OTA update fails safely on a car that
  was ever modded, getting back to factory with the full USB update, and HMG-API's first look at 260902.
