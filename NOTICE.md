# Notices

## NEMESIS

HMG-API builds on [NEMESIS](https://github.com/xwtk/hmg_nemesis) by xwtk (AGPL-3.0), which opened these head units to the community: HMG-API installs as a NEMESIS package and runs alongside it. Parts derived from NEMESIS keep its copyright:

- `core/hmgapid/hmgapid.c`: the root daemon design (socket service, the `/system` remount that keeps the mount's flags) comes from NEMESIS's `native/su.c` and `native/util.c`.
- The DSP OTA install path (`install/usb`) uses the same entry point NEMESIS documented.
- `mods/wireless-carplay-aa/recipes/aa-tbt-48ee793a.recipe` and `aa-tbt-a0bea1c4.recipe` (Android Auto library: protocol 1.6, navigation status 3, the turn-by-turn extras in the NavigationStatus callbacks) are byte differences generated from NEMESIS `projection.tbt`'s patched `libautoreceiver_infobank.so` (stock 48ee793a -> patched c08410a8), the second one hand-ported to build a0bea1c4. The later road-name fix (9ee603d) and our changes on top keep NEMESIS's copyright for the parts derived from it.

## Xposed

The Dalvik hook mechanism (`core/loader`) follows what Xposed (rovo89, Apache-2.0) did on Android 4.x; no Xposed code is included.

## HMG Leafia Plus

`tools/lpatch`, `tools/mkrecipe.py` and `tools/mkdelta.py` come from HMG Leafia Plus 1.x (same author and licence).

## lemoyneiv's wireless fork

`mods/wireless-creta-rhd/src/hmgapi/mods/creta/AaCompass.java` (Android Auto's car compass: the compass sensor offered to Android Auto, the bearing in millionths of a degree and the per-session sender) is ported from lemoyneiv's fork of the Wireless mod (`lemoyneiv/hmgapi-wireless-cp-aa`, commit 5997f7e, 28 Nov 2026, `AaCompass.java`, AGPL-3.0) and keeps that copyright for the parts derived from it. The Creta's heading source, the stale-heading rule and the logs are ours.
