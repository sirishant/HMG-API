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

## Not yet confirmed

- Whether 0x12 (not 0x14) is the car's near view for a left highway exit; one sighting.
- The 225° roundabout exit (0xc8 sent, a guess).
- Whether the cluster loses the turn list after a popup or call (Enhanced Phone Projection 2.1
  resends it at every update; ours resends an unchanged list every 2 s).
