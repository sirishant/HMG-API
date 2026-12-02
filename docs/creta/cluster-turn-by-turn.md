# Cluster turn-by-turn: what we measured on a Gen5W cluster

Findings from the Hyundai Creta Electric India (`SU2IEV.IND`, 260430, right-hand drive,
left-hand traffic), for anyone sending Android Auto or CarPlay turn-by-turn to a Gen5W
cluster. The code is in this repository (AGPL-3.0):

- [`CretaRhd.java`](../../mods/wireless-creta-rhd/src/hmgapi/mods/creta/CretaRhd.java):
  everything below, with its host test
  ([`CretaRhdTest.java`](../../mods/wireless-creta-rhd/tools/test/hmgapi/mods/wireless/CretaRhdTest.java),
  704 checks, replays of logged drives, and must-fail mutants in `tools/mutants.sh`).
- [`TurnDisplay.java`](../../mods/wireless-carplay-aa/src/hmgapi/mods/wireless/api/TurnDisplay.java):
  the hook a car-specific display plugs into;
  [`AaTurns.java`](../../mods/wireless-carplay-aa/src/hmgapi/mods/wireless/AaTurns.java) and
  [`CpTurns.java`](../../mods/wireless-carplay-aa/src/hmgapi/mods/wireless/dipo/CpTurns.java)
  feed it (the same Leafia-era turn-by-turn lineage as other Gen5W projects).

## How we measured

1. **A parked symbol sweep:** every turn-frame type and angle sent to the cluster, filmed and
   lined up with the MicomD log (`send_data: c => m : ff 8f 0d 01 0d 04 …`).
2. **The car's own navigation, logged on real drives:** its turn frames, turn lists
   (`ff c3 4d 80 4d 8e … f2 …`), trap frames and lane frames, compared with ours on the same
   roads.

Everything here is measured on this one cluster. Other clusters need the same sweep; the
first part takes about 20 minutes parked.

## What the cluster does (likely the same on other Gen5W clusters, not verified)

| Finding | Detail |
|---|---|
| Far card comes from the turn list | Far from a turn the cluster draws its card from the turn list (`f2`), whatever type the turn frame says. A turn-frame type of 0x40 or more doesn't change the card. |
| Near views are types under 0x40 | 0x0d turn arrow, 0x21/0x20 roundabout, 0x13/0x14 take right/left branch, 0x1f U-turn, 0x11/0x12 straight with a side road right/left (the car uses 0x12 with far code 0x94 near what is probably a left exit). |
| Only near views have a bar | The countdown bar shows on near views only (0x0d, 0x21, 0x11-0x14 seen). |
| The bar follows the trap frame | The bar level is the trap frame's (`update_tbt_trap_info`), not the turn frame's bar field. The car's own navigation keeps sending trap frames with level 0, which empties the bar; re-sending ours every 2 s keeps it. The trap frame also carries the speed-limit sign, so the car's limit and cameras can be passed along with the bar. |
| Bar table | Level by distance, read from the car's own frames: ≤60 m 10%, ≤100 m 20%, ≤130 m 30%, ≤170 m 40%, ≤200 m 50%, ≤240 m 60%, ≤270 m 70%, ≤300 m 80%, ≤350 m 90%, ≤400 m 100%. |
| Near-view distances | The car's navigation switches from the card to the near view at a fixed 300 m for a turn and 400 m for a roundabout (some turns too), whatever the speed: 23-120 s ahead in town, 10 s at 100 km/h. Its frames come once a second, with 10 m steps (50 m above 300 m). |
| Our near view (rhd 1.4.0) | Starts 15 s ahead of a turn and 20 s ahead of a roundabout at the car's speed (telematics CAN service), within 150-600 m and 200-800 m: the car's own 300/400 m at 72 km/h. Once on, it stays on for that step (the car slows down for the turn). Its bar runs the car's table over the distance it started at. Between Maps' distance messages (one a second) the distance glides with the speed, at most 4 frames a second, only on a change. Speed unknown: the car's own distances and table. |
| Angles | Near arrows (0x0d) and near roundabouts (0x21) draw only on exact 22.5° steps; anything between shows no arrow. 0x0d doesn't draw at 180°. Slight turns: 45°/315°; the near U-turn: 90°. |
| No-direction step | Maps' "no direction" type 64 (0x40), e.g. straight out of a roundabout, draws the cluster's loading spinner, in the turn frame and as the far card from the list. Send straight (0x41) in both. Inside a roundabout (Maps' exit step with no side), keep the roundabout's own exit icon until the next maneuver, as upstream's wireless mod now does. |
| Distance beside the lanes | `NavigationCluster.updateRemainDis(distance, unit, decimal, TG)` (IClusterService transaction 0x49, parked lane test, 29 Nov 2026). The cluster draws the number right of the lane strip, and only while a lane strip shows. Units as the turn frame's (0 m, 1 km, 2 mi, 3 ft, 4 yd); for km and mi `decimal` is the tenths digit (15: none), for m it's ignored. Metres from 1000 aren't drawn (send km). `65535 15 15 0` clears it. TG 1 swaps the turn card for a junction picture (TG 2 and 3 changed nothing visible). The car's own navigation skips it during a phone's route. rhd 1.4.2 sends the turn card's distance with each lane frame and on each change of it (TG 0), and clears it with the lanes. |
| When lanes show | The car's own navigation draws its lane strip, with the distance to the lane junction beside it, only for the last few hundred metres: from 700 m in its one logged guided case and from 280-300 m with no route, in 100 m steps above 300 m, then 10 m, then 5 m, and clears both at the junction. Android Auto adds a step's lanes about 30 s ahead (195-312 m in town, 421-1,413 m on highways in our drives) and keeps them to the manoeuvre. rhd 1.4.3 times the strip like its near view: from 25 s ahead at the car's speed, within 200-1000 m (500 m with no speed, the 25 s at 72 km/h, as the car's own 300 m near view is 15 s at 72 km/h), and only once Maps' distance is in metres (from 975 m), so the number beside the lanes is never in km. Once open it stays open for the step, through the near view and as the car slows, until the step changes or Maps' distance jumps up more than 50 m past where it opened. Lanes Maps adds later show at once. The strip goes out only while the turn card carries the step's own distance, so the strip and its distance always come and go together (lanes without it leave an empty box beside them). |
| Head this way (rhd 1.4.2) | At a route's start the car's own navigation sends 0x02 with distance 0 and the route's direction relative to the car's nose, clockwise, on 22.5° steps, sent on each change (drive1, 31 Oct). Android Auto gives no bearing, but about a quarter of its route starts are a DEPART step whose road and cue text is "Head <north…northwest>" (only that exact form seen, all eight words). rhd 1.4.2 then sends `0x02, 0, rel, 0` with rel = the word's bearing minus the car's heading (NAVI_GPS_CHANGED, at most 3 s old), rounded to 22.5°, not mirrored, from 150 m or more to the first manoeuvre, never during a near scene or toward the destination; again with each of Maps' messages and at once when the heading moves it. It ends when the step changes, when it has pointed ahead (within 22.5°) for 3 s at 10 km/h or more, or once the step's distance has dropped 100 m; a reroute may start it again, a stale heading takes it off until fresh. Road-name starts: no arrow. Which way 90° points on 0x02 is a guess from drive1 until a parked test. |
| Compass dead band (rhd 1.4.2) | With no route the car's own navigation draws the compass (letters N, NNE, … on this cluster) with turn-frame type 0x08, 16 positions 22.5° apart, mirrored (the frame gets 360° − heading), checked every 0.67 s, a frame only when the heading enters another sector, with no hysteresis; its sub frame (0d 03) repeats the same 16 positions 7.5° lower every 0.67 s, and moved nothing in the parked test. In the drives of 15-29 Nov 2026, 362 of 1830 compass changes went straight back within 30 s, the heading sitting on a boundary. rhd 1.4.2, in the navigation's process: a change to the next sector keeps the shown direction in the frame (it still goes out, nothing blanks) while the car's heading (NAVI_GPS_CHANGED, about 1 Hz, about 1 s behind the navigation's own) is less than 4° past the boundary; once it is 4° past (15.25° from the shown centre), or after 10 s with it past the boundary, our own frame in the navigation's form sends the new sector, since the navigation won't send it again. Straight through: a jump of two sectors or more, no heading in the last 3 s, a turn (the heading moving 10°/s or more, or the navigation's last change the same way within 3 s), and anything during a phone's route or the arrival screen. The three compass frames sent at a phone route's end keep the first one's direction the same way and tell the navigation's side what is shown. The sub frame is left alone. One log line per held change and per release (at most one a second) and a 5-minute summary. The 4°, 10°/s, 3 s and 10 s are guesses; `tools/compass-replay.sh` replays drive logs through the same code (drive1, 31 Oct, the only drive logged with the heading: flips within 30 s 5 → 2). |
| Other useful codes | 0x02 head-for-route arrow (the car's own start of a route and reroute), 0x08 compass (with the car's heading when not navigating), 0x09 "Calculating…", 0x0a "Recalculating…". |
| Road line | The cluster cuts long names: Maps' "At the roundabout, take the 2nd exit" fits once "At the roundabout, " is dropped. |
| Don't claim the cluster | Sending navigation-alive / operation status from the phone side can leave a spinner after projection ends on these cars. |

## Left-hand traffic only (right-hand-drive cars)

| Finding | Detail |
|---|---|
| Roundabout family | Traffic goes clockwise: Maps' right-hand-traffic codes 0x6N become the car's 0xcN. The car's own codes by exit angle: 0xc0 0°, 0xc1 45°, 0xc3 90°, 0xc4 135°, 0xc6 180°, 0xc9 270°, 0xcb 315°. 0xca (the table's slight left) draws the spinner: use 0xcb. 225°: 0xc8, a guess (the car's own navigation on other cars uses one icon per 45° with 0x68/0x6b, not 0x67/0x6a; 0xc7 and 0xc8 both unseen here). |
| Angles | Mirrored: 360° − the right-hand-traffic angle. |
| Near roundabout | 0x21 (left half lit) instead of 0x20. |

So a left/right-hand-traffic option is a small switch: the roundabout family, mirrored
angles and 0x20/0x21. The rest (near views, bar, trap frame, angle steps, 0x40) depends on
the cluster, not the traffic side.

## Near views: how the timing was chosen and how it held up

Android Auto's step data (maneuver, road, lanes, distance and seconds to go) reaches the head unit
through the Android Auto library patch from NEMESIS's `projection.tbt` (the `aa-tbt` recipes, see
`NOTICE.md`). The speed-timed near view and the countdown glide take ideas (no code) from
ch0iiih's HMG_Phone_Projection_TBT (AGPL-3.0: speed thresholds, a bar relative to the start, a
distance guard) and KSubedi's ultimate-wireless-projection (GPL-3.0: a time-ahead window, a capped
glide, a latch).

### Evidence behind the 1.4.0 rule

| Source | Rule |
|---|---|
| The car's own navigation (14 near-view starts on one logged drive) | Fixed 300 m for turns (some 350-400 m), 400 m for roundabouts, at 9-46 km/h: 23-120 s ahead |
| ch0iiih's HMG_Phone_Projection_TBT | Speed bands: 100 m under 20 km/h, 400 m under 60, 500 m above |
| KSubedi's ultimate-wireless-projection | Time ahead: 15 s at the speed, within 200-457 m, then stays on |
| Our Android Auto drives, 21-26 Nov (215 turn and roundabout approaches) | Speed 250-450 m before the turn: quartiles 18 / 28 / 39 km/h, p90 58; highway runs at 100-170 km/h |

Replayed over those 215 approaches, the 1.4.0 rule (15 s / 20 s ahead, see the table above) moved
turns from 10 / 36 / 66 s ahead (p10 / median / p90) to 13 / 25 / 55 s: later in town, earlier on the
highway. Without the latch, 71 of the 215 would have flipped back to the far card as the car slowed.

### On the car (Android Auto, 26-28 Nov, 67 near-view entries)

| | Turns | Roundabouts |
|---|---|---|
| Entries | 47 (12 of them steps that began inside the window) | 20 (5) |
| Speed at entry | 5-59 km/h, median 35 | 18-54, median 41 |
| Distance at entry | 150-230 m, median 150 | 200-280 m, median 210 |
| Seconds ahead at the speed of entry | median 15 (p90 32) | median 19 (p90 36) |
| Real seconds on screen | median 29 (p10 18, p90 43) | median 29 |
| Saved from flipping back by the latch | 15 of 35 | 9 of 15 |
| Started under 8 s ahead (steps that began inside the window aside) | 0 | 0 |

No late starts. Town views stay up a median 29 s because the car slows for the turn after entering,
not because of the constants: lowering the 150 m floor to 100 m would only take the median from 28 to
25 s and make quick turns tight. No highway drive since 1.4.0, so the 600/800 m ceilings are checked only
by replays. Constants unchanged.

CarPlay (one drive): entries 11-15 s ahead at the speed; CarPlay's distances come in 50 m steps. CarPlay
has no step key, so the latch is keyed on the turn type, and CarPlay's route-list updates at a junction
can start a new latch (inferred effect: the bar briefly restarts full). Not yet looked at further.

### Countdown glide (Android Auto)

Between Maps' distance messages (one a second) the shown distance glides with the car's speed:

- Maps' rounding reproduced: 10 m steps below 295 m, 50 m steps up to 975 m (matches every logged pair).
- Predicting Maps' next value from the speed over 11,683 logged pairs: median error 0.5 m, p90 2.0 m,
  over 10 m in 0.1 %. Maps evidently dead-reckons with the speed the car gives Android Auto, so the gain
  is 1.0 (KSubedi uses 0.8).
- At most a frame every 250 ms, only on a change, stopping 1.5 s after Maps' last distance, never below
  0 or above Maps' value; a step back up of up to 50 m is held (about 2 % of messages).
- Cost: about +0.5 turn frames a second inside near views (about +9 % of all head-unit-to-MICOM
  frames during guidance, which run about 12 a second).
- Implausible distance drops: 3 in 21,280 pairs, so no guard. No glide on CarPlay (no exact metres).

### Two fixes from the same review (rhd 1.4.0)

- **A brief 0 m card between two turns.** The library's turn callback fired on a new step before Maps'
  distance for it arrived (10-30 ms), so a frame went out with the previous step's 0 m. Now a step's frame
  waits for its distance (at most 1 s, then it goes anyway, logged).
- **The arrival screen cut short.** Once Maps ends guidance, the car's navigation is no longer held back,
  and its compass frames (sent on every heading change while parking) replaced the 8 s arrival screen.
  During the hold, a hook in the navigation's process rewrites those compass frames into the arrival
  frame (capped at 10 s).

## Lanes: the car's navigation, Android Auto and rhd

### The car's own navigation (proven, all logs to 29 Nov)

- It drew a lane strip in one guided episode and five with no route. The **distance beside the lanes
  is to the lane junction, not to the next turn**: in the guided case the turn card said 12.1 km while
  the lane distance counted 700 m down to 5 m.
- Start: 700 m in the guided case, 280-300 m with no route. Steps: 100 m above 300 m, then 10 m, then
  a last 5 m; a frame only on a change, every 0.6-2 s. The lane frame and its distance go out within
  20 ms of each other and clear together at the junction.
- Never seen together with a near view (about 70 near views on stock-guided drives had no lane strip),
  so whether it keeps lanes through its own near view is not observed.
- The navigation lets its own lane frames through even during a phone's route (without their distance):
  on two early drives its no-route lanes appeared during Android Auto. The Wireless mod now holds back
  the navigation's `update_lane_info` and `update_remain_dis` while a phone guides.

### What Android Auto sends (proven)

- 1,049 logged step instances, 40 with lanes (3.8 %). In 27 of the 40 Maps added the lanes later in the
  step, about 30 s ahead of the maneuver at the current speed: 195-312 m in town (19-38 km/h),
  421-1,413 m on highways (44-164 km/h). Once added, they stay until the maneuver (40 of 40).
- Whether the phone's own screen shows its lane row at the same moment isn't known (the projected video
  isn't logged); probably (guess).

### 1.4.2 against 1.4.3 (replay of the 40 lane steps)

| | 1.4.2 (as Maps sends them) | 1.4.3 (window timed like the near view) |
|---|---|---|
| On screen per step (min / median / max) | 15 / 33 / 203 s | 0 / 28 / 188 s |
| Highway steps (19) | 17 / 30 / 40 s | 0 / 24 / 40 s |
| Town steps (21) | 15 / 44 / 203 s | 15 / 36 / 188 s |
| Lanes before the near view | median 14 s, up to 123 s | 4-17 s, median 8 s |
| A km distance beside the lanes | 7 of 40 steps | none |

- 26 of 40 steps change (13 of the 19 highway ones). In 7, Maps' lanes came after the window opened and
  show at once.
- One step never shows its lanes: lanes added at 350 m while crawling at 8-15 km/h (window 200 m) and a
  reroute 17 s later. Expected from the rule: a slow start right before a junction may show no lanes
  until 200 m.
- Guesses to check on the road: the 25 s, the 500 m with no speed, the 200 m floor.

## Open questions

- Whether 0x12 (not 0x14) is the car's near view for a left highway exit; one sighting.
- The 225° roundabout exit (0xc8 sent, a guess).
- Whether the cluster loses the turn list after a popup or call (some other projection mods
  resend it at every update; ours resends an unchanged list every 2 s).

- **Google Maps alerts on the cluster: not possible from Android Auto's data.** Every field of the
  NavigationState and NavigationCurrentPosition messages in the logs (about 1,200 distinct steps) was decoded: no
  alert, incident, speed camera, speed limit or bearing; a keyword search of all road and cue text
  (camera, accident, hazard, construction, police, slippery and others) found nothing. Maps draws its
  incidents only in the projected video. The car's own navigation has hazard options (accident-prone
  area, school zone, railway crossing and others, all off on this car) whose data comes from its own
  map, not Google's; turning them on may make it send hazard distances (guess).
- **Which field picks the cluster's warning text.** A parked test popped up "Slippery road ahead" from
  a warning distance alone ([micom-frames.md](micom-frames.md)); the code table behind it is in the
  cluster and unknown.
- **Toll plaza view.** Distance-beside-the-lanes TG 1 (or the trap frame's own TG field) draws a
  toll-gate style junction picture. No road or cue text in about 1,200 logged Maps step messages mentioned a toll, and Android Auto has
  no toll maneuver type, so there is no trigger yet. Ending it: TG back to 0 or the clear restored the
  normal card in the parked test.
- **Head this way (0x02):** whether 90° points right on this arrow, and whether a distance on it is
  drawn, need a short parked test. It is drawn at all sixteen 22.5° angles (symbol sweep).
