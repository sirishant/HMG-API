# EV routing: the Creta's energy model and how it holds up

Google Maps (through Android Auto) plans battery on arrival and charging stops from an energy model the
car sends it. `ev-routing-creta` (in the [egmp-aa-ev-feat fork](https://github.com/sirishant/egmp-aa-ev-feat/tree/creta-hmgapi),
`hmgapi-mod/ev-routing-creta`, model built by `tools/build_creta_model.py`) sends one for the Hyundai
Creta Electric India 51.4 kWh. This page is the method and what the drive logs say about it.

Built on willemcvu's [egmp-aa-ev-feat](https://github.com/willemcvu/egmp-aa-ev-feat) (shipped for this
car with its author's permission) and AwsomeFox's egmp-aa-ev-hmg-api (sensor 26 battery curve, the mass
field, reconnect fixes).

**Proven** = from the logs or a published schema. **Guess** = reasoned, not proven.

## The model (as sent from ev-routing-creta 1.0.8)

| Part | Value | Source |
|---|---|---|
| Usable capacity | 48 kWh nominal; the head unit sends the capacity it learns from the BMS energy and the cluster % (45.6-48.1 kWh seen, it moves with SOC) | BMS energy in the car's logs |
| Vehicle mass (field 1.2) | 1727 kg = 1577 kg kerb (Excellence LR; Autocar India's spec table, confirmed on the car's registration certificate; Hyundai India publishes no weight) + 150 kg for a driver and some luggage | Google's VEM v1.2 schema names field 1.2 the vehicle's gross mass; 1.0.1-1.0.7 sent 1440, read then as a reserve in Wh |
| Road load | A = 215 N, B = 0, C = 0.43 (upstream's road-load format) | Fitted to the car's logs; no coast-down yet |
| Drivetrain loss | 300 W + 40 W per m/s, plus 6 % of wheel power | Upstream's shape, leaner |
| Battery loss | I²R, 0.1 Ω at 350 V nominal | Assumed |
| Auxiliaries | Table by outside temperature: about 450 W at 18 °C, 800 W at 30 °C, 1.4 kW at 40 °C (A/C) | Hot side raised for Indian A/C use; checked against standstill draw (below) |
| DC charge curve | Ramp-in 46 kW below 8 %, 62-66 kW to 58 %, 56 kW at 65 %, 44 kW at 70 %, 27 kW at 75 %, about 20 kW at 80-85 % | Fitted to seven of the car's own DC sessions (3-88 %, chargers up to about 75 kW): mean error −1 % on charge time, worst −7 / +8 % |
| Charge efficiency | 0.875 | Upstream's, consistent with the car's charger-side vs battery-side energy (0.84-0.89) |

Maps' battery % is matched to the cluster's through Android Auto sensor 26 (after AwsomeFox's
egmp-aa-ev-hmg-api 0.7.0): a line through 1 % at empty and the current pair.

## What the logs say

Data: the mod's own 5 s CSV log (BMS energy, speeds, temperatures) on several drives from mid to late
November 2026, about 1,100 km including two long highway days, plus an aggregate of an earlier hand-kept
trip log (114 legs, about 18,500 km, leg averages only). Speeds are true speeds: the speedometer reads
about 5 % high on the highway and 8 % in town (true km/h ≈ 0.9637 × displayed − 1.13, fitted against the
odometer).

### Road load

- **C = 0.43 is confirmed** (proven): every fit, on every chunking and on two separate highway days,
  gives 0.38-0.47 with the drivetrain and auxiliaries held fixed.
- **A is physically lower** than 215 N: 100-160 N (and lower on the real speed trace). Fed the real 5 s
  speed trace, the model predicts 18-20 % more than the car used.
- **But Maps doesn't feed the model the real trace.** It feeds its own planning speeds, which on these
  highway drives were 25-28 km/h below what was driven. Fed leg-average speeds, the model matches the
  trip log within 0-5 % in every speed band.

Measured, at the speeds driven (3-minute blocks, true speed, A/C on, 25-33 °C, one highway day):

| Block speed | 0-50 | 50-90 | 90-110 | 110-130 | 130+ km/h |
|---|---|---|---|---|---|
| Wh/km used | 129 | 132 | 163 | 196 | 245 |
| Model at block average | 136 (+6 %) | 144 (+10 %) | 183 (+12 %) | 220 (+12 %) | 271 (+10 %) |

Town driving in the logs ran 89-131 Wh/km; the trip log's leg averages 124-126 Wh/km below 60 km/h.

### Against Maps' own arrival %

The head unit never sees Maps' predicted arrival %, so it was noted by hand three times on a highway day
and compared with the cluster % on arrival:

| Maps said | Actual | Maps − actual | Planned vs driven average |
|---|---|---|---|
| 12 % (61 km) | 8.0 % | +4.0 | 72 vs 97 km/h |
| 14 % (212 km) | about −6 % equivalent (route changed; +18 at the same distance) | about +20 | 71 vs 99 km/h |
| 5 % (72 km) | 3.5 % | +1.5 | 73 vs 82 km/h |

- **Maps was optimistic every time, and the error follows the pace gap**, not the model: +25 km/h over
  Maps' plan gave 6.5 points per 100 km, +9 km/h gave 2.1.
- On the one long leg driven at about Maps' pace (104 km, planned 50 km/h, driven 53), our
  reconstruction of Maps' prediction was within a point of the actual arrival.
- A = 170 N would have made every noted prediction worse (+1.8 / +6.0 / +2.2 points).
- Maps budgets about 6-7 % more energy than a simple constant-speed reconstruction of its numbers
  (inferred from the three notes; whether Maps applies the sensor 26 curve is open).

**Decision: keep A = 215 N, C = 0.43.** The remaining optimism comes from driving faster than Maps plans
for; no constant fixes that without making town and normally paced legs 20-30 % pessimistic. Rule of
thumb at 120-150 km/h cruising: expect 5-10 points per 100 km below Maps' figure.

### Other findings

- **Battery % vs energy** (proven): energy is not linear in the cluster %: about 412-433 Wh per % near
  the bottom, 475-478 near the top. The cluster reads about 1 point above raw energy / capacity at
  10-50 % and slightly below it above 70 %. The sensor 26 curve predicts a later cluster % within
  −0.17 ± 0.42 points (worst −2.8, just after a DC charge), so the % mapping isn't where arrival error
  comes from.
- **After a DC fast charge** the BMS energy and the cluster % fell slowly for about 25 minutes, then
  caught up: read short post-charge stretches with care.
- **Car's range (DTE)** fell 1.2-1.6× faster than the distance driven on highway legs; it assumes about
  103-117 Wh/km.
- **Charge times**: before the 1.0.7 refit the model's DC times were 5-15 % short in six sessions. The
  measured plateau was 61-69 kW (peaks up to 75 kW), stepping down from about 65 % depending on how warm
  the pack already was. AC (about 2.8-2.9 kW): the model's time was about 11 % short in the one
  overnight session logged.
- **Standstill draw** (not charging): 0.36-0.48 kW at 20-22 °C, 1.15-1.67 kW at 35-41 °C with the A/C
  working; roughly the auxiliaries table.
- **Columns the car never fills** on this model: 12 V SOC, the car's own DTE frame, trip energy,
  HVAC power, SOH, drive mode, on-board charger AC power. The car's outside-temperature sensor reads high
  for the first 10 minutes or so after parking in the sun (40 °C sent against a 28 °C leg), which makes
  a departure prediction 1.5-3 points pessimistic until it cools (guess on the size).

## Still open

- Maps' speed resolution along a route, which decides how much of the model's high physical A matters.
- Whether Maps uses the mass at all (server-side; the mass change is expected to lower predictions on
  hilly legs, not yet A/B tested on a known route).
- Steady-speed pairs (cruise at 80/100/120 km/h both ways on one stretch) or a coast-down at normal load
  would pin A down; the highway-only fits so far can't separate A and C.
