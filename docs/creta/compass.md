# The car's compass: on the cluster, to Android Auto, to CarPlay

Findings from the Hyundai Creta Electric India (`SU2IEV.IND`, head unit 260430, right-hand drive),
November and December 2026. The code is `wireless-creta-rhd` in this repository (`CompassBand.java`,
`AaCompass.java`, `CretaMod.java`).

**Proven** = seen in drive logs or in the car's framework at the interface level. **Observed** = seen
on the car, not logged. **Guess** = reasoned, not proven.

## 1. The cluster compass with no route

### Who draws it

| State | Who sends the compass | Evidence |
|---|---|---|
| No phone, no route | The car's own navigation (`com.mnsoft.navi`) | Proven (drive logs) |
| Android Auto connected, no route | The same navigation frames, passed through unchanged | Proven |
| Android Auto route | No compass. The far card comes from the turn list, near scenes from `wireless-creta-rhd`. The navigation's compass frames are dropped while the phone guides | Proven (code and logs) |
| CarPlay, idle or guiding | As Android Auto | Code only; no CarPlay idle log yet |

At the end of a phone's route our mod sends three compass frames, one second apart, with the car's
heading, then leaves the compass to the navigation again. During the 8 s arrival screen it rewrites the
navigation's compass frames into the arrival frame so the arrival screen isn't cut short.

### What the frames carry (proven)

- Compass = turn frame type `0x08` through `NavigationCluster.updateTBTInfo` (IClusterService
  transaction 19), MICOM `0d 04`. The angle byte is in 7.5° units and **mirrored**: the cluster gets
  360° − heading.
- The navigation also sends a sub frame (`updateTBTSubInfo`, transaction 18, MICOM `0d 03`) every
  0.67 s whose compass byte sits 7.5° below the turn frame's grid. In a parked test it moved nothing
  (guess: the cluster doesn't draw it).
- The wire carries 48 positions (7.5°), but the navigation only ever sends **16** (22.5° apart), and
  the cluster draws 22.5° steps only (observed: in a parked sweep in 7.5° steps the compass moved on
  every third step).
- The navigation checks the heading every 0.67 s and sends a frame only when the heading enters
  another 22.5° sector. It has **no hysteresis**.

### Logged behaviour, 15-29 Nov (proven)

- 1830 compass changes. Step size: 22.5° in 1812, never finer.
- Time between changes: p10 0.7 s, median 3.3 s, p90 30.6 s.
- 362 changes (about 20 %) went straight back to the previous position within 30 s: the heading
  sitting on a sector boundary. The middle value lasted 2-30 s in most of them, so a time debounce
  wouldn't help; a heading dead band would.
- The navigation's own heading runs about 1 s ahead of the `NAVI_GPS_CHANGED` broadcast (whole
  degrees, about 1 Hz) that apps can read. Proven on one turn only (the only log with both streams).

### What we tried

- **A finer or faster compass: no.** A 7.5°, 1 Hz feed built on the broadcast heading (31 Oct, an
  older EV build) fought the navigation's frames, two of its three values were off the cluster's grid,
  and it looked worse than stock (observed). The cluster draws 16 positions whatever it is sent, and
  the broadcast is a second behind the navigation.
- None of the other Gen5W projects we read (upstream Wireless, lemoyneiv's wireless fork, ch0iiih's
  HMG_Phone_Projection_TBT, KSubedi's ultimate-wireless-projection, egmp-aa-ev-feat) feeds a finer or
  smoothed cluster compass either.
- **A dead band at sector boundaries: yes** (rhd 1.4.2, refined in 1.4.4 and 1.4.5). In the
  navigation's process, a change to the next sector keeps the shown direction in the frame (the frame
  still goes out, so nothing blanks) while the car's heading is less than 4° past the boundary. Once
  it is 4° past, or after 10 s past the boundary, our own frame in the navigation's form sends the new
  sector. Straight through, with no hold: a jump of two sectors or more, no heading in the last 3 s, a
  turn (heading moving 10°/s or more, or the navigation's previous change the same way within 3 s), a
  phone's route, the arrival screen, and (1.4.4/1.4.5) a change where the broadcast heading is still
  more than 4° before the boundary towards the new sector: there the navigation has simply moved first,
  and holding it would only add lag. The sub frame is left alone.
- `tools/compass-replay.sh` replays logs through the same code: on the one log with both heading
  streams, flip-backs within 30 s went from 5 to 2.
- First drives with the dead band (30 Nov to 2 Dec): held changes were shown on average 0.4-2.2 s
  later (longest 7.6 s, before 1.4.4); a held change was dropped unshown once. Too little data yet to
  size the benefit. The 4°, 10°/s, 3 s and 10 s are guesses; each hold and release is logged, with a
  5-minute summary.

**Bottom line:** the 22.5° jumps are the car's own compass and the cluster's resolution, the same with
no phone at all. The only improvement available is fewer back-and-forth jumps.

## 2. The car's heading to Google Maps (Android Auto)

`AaCompass` (rhd 1.4.1, after lemoyneiv's wireless fork, commit 5997f7e) sends the car's heading
(`NAVI_GPS_CHANGED`, clockwise from north, **not** mirrored) as Android Auto sensor 2
(`SENSOR_COMPASS`), through the receiver library's `reportCompassData` path that stock GPM uses for its
own sensors: two warm-up sends 250 ms apart, then once a second and at once on a change. From 1.4.2 it
sends only while slow: paused above 15 km/h, sending again at 10 km/h or less. Above that the phone's
GPS course is better, and Maps drops a compass reading after about 1.5 s.

What we know about delivery:

- **Proven:** the library returns 0 from the report call whether or not anything reached the phone.
  It forwards a compass reading only after the phone has asked for sensor 2 (a SensorRequest); before
  that it keeps only the latest reading. So "rc 0" in our log means "handed to the library", not
  "delivered".
- **Proven:** the car's heading is sane at stops. 1065 heading changes over three days of logs (30 Nov
  to 2 Dec): no stale values, no resets to a default, and at a stop it carries on from the moving
  heading.
- **Observed:** with Android Auto, Maps' arrow sometimes points the wrong way after the car stops;
  pulling away is fine.
- **Guess (most likely):** the phone never asks for sensor 2, our readings stay in the library, and at
  a standstill Maps falls back to the phone's own magnetometer, which in a car (steel body, magnetic
  mounts) is often wrong. Stock Android Auto would do the same. A second suspect: stock GPM also offers
  the car's own GNSS location (sensor 1), whose course is stale or noisy at a standstill (and turned
  180° while the rear camera is on).
- **Next step (planned, log only):** read, once per session, which sensors the phone actually requested,
  and log it. That separates "never asked" from "asked, but Maps prefers the phone".

If the phone never asks for sensor 2, nothing on the head unit can make Maps use it; forcing the
library to send unasked is possible but a protocol risk, and Maps would most likely ignore it (guess).

## 3. The car's heading to CarPlay (idea, not built)

Stock already sends location to the iPhone over iAP2: NMEA `$GPGGA`, `$GPRMC` and `$PASCD` from the
head unit's GNSS, only as the iPhone requests them. The identification declares `GPHDT` (true heading)
**off**, so the only direction the iPhone gets is RMC's course over ground. A heading could be added as
`$GPHDT,<deg>,T*<checksum>` after each RMC, declared in the identification and sent only when the
iPhone asks for it. Apple doesn't document whether iOS uses an accessory's heading for the arrow at a
standstill (guess: unknown), so the first test would be the same park-and-compare as for Android Auto.

## Not yet confirmed

- Whether the cluster draws the compass from the turn frame only (the sub frame seems unused).
- What an off-grid angle on type `0x08` looks like (hold, round or blank), and whether the dial animates.
- That the broadcast heading lags the navigation by about 1 s in general (one turn measured).
- CarPlay idle compass behaviour on the car (code only).
- Which sensors the phone requests from the car during Android Auto.
