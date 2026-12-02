# MICOM frames this fork uses or measured (Creta Electric India)

Only the frames the Creta mods send, or that we decoded on the Hyundai Creta Electric India
(`SU2IEV.IND`, 260430) while building them. For what MICOM frames are and how to record them, see
[../micom-map.md](../micom-map.md). Nothing here is sent on a CAN bus by us: the mods call the car's own
framework services, which build these frames.

Frames are as the car's `MicomD` logs them (`send_data: c => m : …` head unit to MICOM,
`m => c` the other way). Our reading of the layout of head-unit-to-MICOM frames:

    ff <category> <device> 01 <function hi> <function lo> <length hi> <length lo> <data …> <check>

where the length counts the data plus the trailing check byte. (On the cluster list frames below the
fourth byte is `80`, not `01`.) "Tx" is the binder transaction number of
`IClusterService` on this firmware (from the car's own logs and parked tests; numbers can differ on
other builds).

## Cluster turn-by-turn (category `8f`, device `0d`)

| Function | Framework call (tx) | Data we use | Notes |
|---|---|---|---|
| `0d 04` turn frame | `NavigationCluster.updateTBTInfo` / `updateNavigationTBTInfo` (19) | byte 0 = display type, byte 3 = angle in 7.5° units, bytes 4-5 = distance | Types and angles: [cluster-turn-by-turn.md](cluster-turn-by-turn.md). Compass = type `0x08`, angle mirrored (360° − heading). Arrival frame `03 ff ff 00 ff ff f0 ff` |
| `0d 03` sub frame | `updateTBTSubInfo` / `updateNavigationTBTSubInfo` (18): distance, distance error, unit, hours, minutes, time type, time format, compass, compass error, estimated point | byte 3 = compass in 7.5° units, `0x3f` when the compass error is set | The car's navigation sends it every 0.67 s, 7.5° below the turn frame's grid; it changed nothing visible in parked tests |
| `0d 01` trap frame | `updateTBTTrapInfo` (15, 17 ints) / `updateTBTTrapInfoNew` (16, a parcel) | the bar level (byte 8) and the speed limit (byte 9) | The countdown bar on near views follows this frame, not the turn frame. The car's navigation sends it about once a second, also during Android Auto; rhd re-sends its own every 2 s, carrying the navigation's speed limit along |
| `0d 02` head-up display distance | sent by the car's navigation together with every turn frame | the distance to the turn | The Wireless mod sends it with each of its turn frames, as the car does |
| `0d 2c` distance beside the lanes | `updateRemainDis` / `updateNavigationRemainDis(distance, unit, decimal, TG)` (73, `0x49`) | data `<distance hi> <distance lo> <unit<<4 \| decimal> <TG> …`; clear = distance 65535, unit 15, decimal 15 (`ff ff ff 00`) | Lane test below |

## Cluster lists (category `c3`, device `4d`)

| Frame | Framework call (tx) | Notes |
|---|---|---|
| `4d 8e … f2 …` turn list | `updateTPTurnList` | The far card is drawn from this list, whatever the turn frame's type says (types under `0x40` switch to a near view) |
| `4d 9a`, length `00 52`, data `f1 <n> 00 <status per lane> …` lanes | `updateLaneInfo` (96) | `n` lanes, then a status per lane. The car's navigation sent `05 01` for a plain (white) lane and `0d 01` for the recommended one in its guided case |

## Distance beside the lanes: parked test (29 Nov 2026)

Each row: what transaction 73 was sent, and what the cluster drew right of the lane strip.

| Sent (distance, unit, decimal, TG) | Shown |
|---|---|
| 65535, 15, 15, 0 | nothing (clear) |
| 280, 0, 0, 0 | "280 m" (decimal ignored for metres) |
| 1, 1, 2, 0 | "1.2 km" (unit 1 = km, decimal = tenths) |
| 5, 1, 15, 0 | "5 km" (decimal 15 = none) |
| 0, 2, 8, 0 / 900, 3, 0, 0 / 500, 4, 0, 0 | "0.8 mi" / "900 ft" / "500 yd" |
| 1500, 0, 0, 0 | nothing: metres from 1000 aren't drawn, send km |
| 350 with no lane strip | nothing: the distance shows only beside a lane strip |
| 410, 0, 0, **1** | the turn card is replaced by a junction picture (a road with a gantry) with a vertical bar; TG 2 and 3 changed nothing visible |

Without a distance, the cluster leaves an empty box to the right of the lanes, so the lanes and their
distance must come and go together.

## Warning distance (category `8f`, `0d 15`): tested, not used

`updateNaviWarnDist(distance, under, scale)` (44, 3-byte form) with 330 m popped up the cluster's
"Slippery road ahead. Drive carefully" message in a parked test; the 8-byte form
`updateNaviWarnDist2(…)` (45), which the car's navigation uses, showed nothing in the one try. Which
field picks the text is not known (the strings live in the cluster). The car's navigation only ever
sent clears here on this car.

## Volume (category `85`, device `02`)

`ff 85 02 01 02 03 00 02 <level> <check>`: the car's audio service sets the main volume (function
`0x203`); `<level>` is from the car's own 45-step table. projection-extras' TUNE-as-volume doesn't
send this itself: it calls the car's audio service the way the volume knob does, and the service sends
this frame.

## Knobs (MICOM to head unit, as logged)

`ff 07 84 01 87 01 00 04 <knob> <direction<<4 | detents> 00 <check>`: knob `08` = TUNE, `09` = VOLUME;
direction 1 = clockwise; 1-3 detents per frame. The framework turns them into one key event each
(keycodes 223/224 for TUNE, 239/240 for VOLUME) with the detent count in the event's flags.

## Not used, seen only as "none"

`updateNavigationRoadEventInfo` (103, function `0x42`): the car's navigation only ever sent
`00 0f ff ff 0f 00` ("no event") on this car.
