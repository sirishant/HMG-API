# Head unit software 260902 on the Creta Electric India

What we learned taking our Creta Electric India (`SU2IEV.IND`) from `V102.001.260430` to
`V103.001.260902` over the air, with a car that had run NEMESIS and HMG-API, in December 2026.

**Proven** = seen in the car's own update logs or files. **Observed** = seen on the car, not logged.
**Guess** = not proven.

## In short

- **The OTA update only installs on a factory-exact system partition.** On a car that ever had its
  system partition changed, it stops before writing anything and the car starts again on the old
  software (error 175). Uninstalling every mod, HMG-API and NEMESIS does not help. **Proven.**
- **The way back is Hyundai's full USB update for the version already on the car.** It was
  accepted, rewrote the system partition, and kept profiles, Bluetooth pairings and the Digital Key.
  After that the OTA update installed. **Proven.**
- **260902 can still be modded the same way:** HMG-API 1.1.0 installed from a USB drive through
  Engineering Mode > USB Copy > DSP > Update OTA, after the update. **Proven.**
- **HMG-API's hook map needs only small changes** from 260430: 361 of the points HMG-API found are
  unchanged, 3 are renamed, 29 were not found by the car's own mapper (below). **Proven.**

## 1. What the update contains

The OTA package (`HMC.IND.0000.V103.001.260902`, 1.15 GB, downloaded to
`/storage/upgrade/ota/ota_package.tar`) holds:

| Part | Contents |
|---|---|
| System | `gen5_avn_delta.up`, 11.7 MB: a Red Bend binary delta of the whole system partition, not a set of files |
| Voice recognition | `gen5_vr1_delta.up`, `gen5_vr2_delta.up` (deltas) |
| Boot | lk, boot, recovery, dtb, splash images |
| Navigation maps | 10 map deltas (`in_gen5_map_delta.up`, `in_gen5_map_delta_0.up` to `_8`), about 1 GB |
| MICOM | `v302_20260529` images for 9 India models |
| eMMC | a firmware update for the Micron eMMC |

The map deltas are applied in the background **before** the install is offered, while the car shows
"Preparing to install the infotainment system software". On our car the steps took 4 to 17 minutes
each, about 2 hours in all with the car on, not in proportion to their size. **Proven** (update
logs). The download itself shows no size. **Observed.**

## 2. Why it failed on a modded car

The recovery runs, in order: battery check, modem and MICOM copies, decryption, sha224 checks of the
package, **the system delta's "scout"**, the voice deltas' scouts, then the system delta, its verify,
the voice deltas, boot images, navigation, modem and GPS, and a restart.

The scout reads the **whole system partition, block by block** (Red Bend `RB_ReadImage64`, 64 KB at a
time) and compares one signature for it. Any change ever made to the partition fails it, even when
every changed file has been put back: remounting it read-write and writing to it changes ext4
metadata and block placement, which file-level checks don't see.

On our car, after removing every mod, HMG-API (which restores the files it changed) and NEMESIS
(Settings > Remove NEMESIS and all packages), the files we could check matched stock, and the scout
still failed:

```
SYSTEM_DELTA_SCOUT START
E_RB_SOURCE_SIG_MISMATCH[0x8000013e]
SYSTEM_DELTA_SCOUT END,time[42]
RB_UA(SCOUT_ONLY) failed,ret[1]
result_buf[fail:175]
```

(`REC_RBTrace_0.txt` has the signature itself: `Source signature ... mismatch`.) **Proven.**

The failure is **safe**: the scout runs before anything is written, so the car restarted on 260430
with everything as before, and the update history recorded a failed OTA (`.../F/0`). **Proven.**

So "an OTA update brings the car back to stock" does not hold for these updates: on a modded car they
don't install at all.

## 3. Getting back to factory: the full USB update

Hyundai publishes full USB update packages (the Navigation Updater's downloads; we used
[chenxiaolong/nudl](https://github.com/chenxiaolong/nudl), `nudl download` and `nudl verify`). The
260430 package for this car is 27.1 GB with maps; its `enc_system.ext4` is a full 2.1 GB image of the
system partition.

- A package for **the same version** as the car's was accepted. **Proven.**
- It took about 20 minutes, and carries on with the car switched off as long as the drive stays in.
  **Observed.**
- After it, the car showed "Restoring data" and restarted once. User profiles, Bluetooth pairings,
  the Digital Key and the clock were kept. **Observed.**
- The update history recorded it as a USB update (`S/...`). **Proven.**

The OTA update then downloaded again and installed. Whether an **older** USB package is accepted over
newer software (a downgrade) we haven't tried. **Guess:** it's refused.

## 4. The download

- A failed download is retried 11 times, then stops with no message and no update icon; the car's
  state still says the download is in progress. **Proven** (OTA client logs). Ours failed while
  parked with poor mobile signal. **Observed.**
- **A head-unit restart starts the version check again**, and with it the download. Switching the car
  off and on is not enough: Android has to restart. **Proven.**
- NEMESIS's "Disable OTA system updates" deletes a downloaded update (`/storage/upgrade/ota`).
  NEMESIS's "Remove NEMESIS and all packages" does not, and turns OTA checks back on. **Proven**
  (NEMESIS source).

## 5. HMG-API on 260902

HMG-API 1.1.0 installed from a USB drive (DSP > Update OTA) right after the update. Its install log:

- `app_process: stock`: 260902's `app_process` is the one HMG-API already knows from the US and
  Canada 260903 and Korean 260902 builds.
- `hook map: none, hooks off`: there is no 260902 map for this car yet, so HMG-API runs with its hooks
  off, and the HMG-API tile isn't in the app menu (open it from NEMESIS Manager or adb).

Its Car Report mapped the car from its own files: **364 points found, 29 not found.** Compared with
the 260430 map:

| | Points |
|---|---|
| Same as 260430 | 361 |
| Renamed by the obfuscator, same signature | 3: `homesetting.edit_list.items` (`cs` to `cr`), `panel.test_gate.on` (`pz` to `pD`), `themesettings.split_item.type` (`gl` to `gk`) |
| Not found | 29: the 27 `buttonsettings.*` points (★ key settings), `panel.home.test_page`, `settings.split_screen.supported` |

17 of the 18 app and framework files the map uses changed between the two versions.

The 29 not found are in every other 260902 and 260903 map upstream, all made from stock files. **Guess:**
the car's own mapper misses them, and a map made from a stock copy of 260902 with `tools/map-car.py`
has all of them. That map and its on-car check come next; until then only mods that need those
points (★ key choices, split-screen tweaks) are affected.

## 6. Reading the car's update logs

Engineering Mode > USB Copy > **Copy Logs to USB** writes `log-<date>.<time>.tar` to the drive.
**It holds personal data** (phone contacts, user profiles, phone databases): don't share it. The
update files are:

| File | What it says |
|---|---|
| `recovery/logRecovery1` to `5` | each install attempt, step by step, newest by date |
| `update/REC_RBTrace_0.txt` | the Red Bend agent's trace (signature mismatches) |
| `history/updatehistory.log` | one line per update: `O` (OTA) or `S` (USB), date, old and new version, then `S/<n>` (success) or `F/0` (failed) |
