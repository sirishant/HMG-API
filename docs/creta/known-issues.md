# Known issues on the Creta Electric India

What we know about problems seen on the Hyundai Creta Electric India (`SU2IEV.IND`, 260430) with this
fork's mods, whether they are ours or the car's, and what is done about them. November-December 2026.

**Proven** = seen in drive logs or at the interface level of the stock software. **Observed** = seen on
the car, not logged. **Guess** = not proven.

| Issue | Status | Details |
|---|---|---|
| Wireless Android Auto drops about 2 minutes in | Fixed (projection-extras 1.1.13) | Stock GPM waits on the car's Bluetooth manager on the thread that reads the phone's pings. [bluetooth-aa-drops.md](bluetooth-aa-drops.md) |
| Slow return from the rear camera | Open; stock camera | Below |
| Maps' arrow points the wrong way after stopping (Android Auto) | Open; a diagnostic is planned | [compass.md](compass.md), section 2 |
| Cluster compass jumps back and forth with no route | The car's own behaviour; reduced by a dead band (rhd 1.4.2-1.4.5) | [compass.md](compass.md), section 1 |
| A slow wireless CarPlay start power-cycled the USB port | Fixed (Wireless 2.5.7, projection-extras 1.1.14, map point `dipo.service.reset_usb`) | Below |
| TUNE knob says "Feature Currently Unavailable." in Android Auto | Fixed for Android Auto (projection-extras 1.1.9: TUNE turns the volume) | Below |
| Android Auto ends when the user profile is switched | Stock, by design | GPM sends Android Auto's ByeBye on a profile switch (also from ccNC's Profile app) |
| Plugging a USB drive in mid-drive opened NEMESIS Manager's Package Store over Android Auto | NEMESIS behaviour (guess: the drive still had the install files) | Use a log drive without the install files ([README](README.md#logs)); press NAV to get Android Auto back |
| Maps' arrival % optimistic on fast highway legs | Expected; not a model error | [ev-model.md](ev-model.md) |

## Rear camera: slow return to the screen underneath

**Observed:** after reversing, the camera picture stays up for seconds; the car seems to dismiss it at
"about 20 km/h".

**Proven:**

- The stock rear-camera app (`com.hkmc.system.app.rearcamera`) keeps its window on top until it has
  released the camera. In the slow cases its main thread is blocked for 0.8-10.9 s from the moment the
  rear view goes off.
- Stack snapshots taken one second after camera-off (drive-log-creta 1.1.3) show where: inside
  `RearCamera::stopPreview()` (`librearcamera_client.so`), in a binder call waiting on the camera HAL in
  `mediaserver`. The camera app's own "CameraClosing Time" read 1.2-2.8 s in the slow cases against
  83-174 ms in the fast ones and on stock.
- So the wait is in the stock camera HAL's stop path, outside every app process: not ccNC, not
  HMG-API's hooks (the hook library is preloaded only into zygote children; `mediaserver` isn't one),
  not the camera app's Java code. CPU, garbage collection and memory pressure were ruled out.
- The car dismisses the camera on speed at 5-7 km/h, not 20. The picture just comes back seconds later,
  when the car is already doing 10-15 km/h.

**Not known:** why only sometimes. In drives with Android Auto on screen most dismissals stalled (20 of
22, median 2.2 s) and almost none with another screen underneath (1 of 13), but a later parked test saw
no stall with Android Auto (0 of 5) and short stalls with NEMESIS Manager (3 of 5), so "Android Auto
causes it" isn't supported either. On 31 Oct, before HMG-API and ccNC were installed, two dismissals
with Android Auto underneath were fast; nothing logged between then and 26 Nov can date the change.

**What could be done:** making the camera app drop its window before `stopPreview` returns would mean
hooking a safety-relevant stock app; not done.

## Slow wireless CarPlay start: USB power cycle

**Proven:** when a wireless CarPlay session doesn't start within about 6 s, stock DiPO treats it as a
wired connection error and power-cycles the USB port (`requestVBusOffOn`). A USB drive in the port then
unmounts and remounts, and the car's media player starts playing videos from it. Stock has a separate
Bluetooth-transport timer that doesn't reset USB, but a wireless start through the wired path gets the
wired one. Seen twice in a month.

**Fix:** HMG-API's map gained the point `dipo.service.reset_usb`, and Wireless 2.5.7 with projection-extras
1.1.14 skip that reset during a wireless start (logged). A wired iPhone keeps DiPO's own reset.

## TUNE knob in Android Auto

**Proven (interface level):** both knobs arrive from the MICOM as the same key frame type, TUNE as
keycodes 223/224 and VOLUME as 239/240, with the number of detents in the event's flags. The car's key
dispatcher hands a TUNE turn that no screen used to the listener of the current audio source. For
Android Auto that is GPM, which answers with the on-screen message "Feature Currently Unavailable."
(when Android Auto has audio focus or its assistant runs). CarPlay's DiPO answers with its own "not
supported" message.

**Fix (projection-extras 1.1.9, Android Auto only):** in exactly the case where GPM would show that
message, the turn instead makes the volume knob's own call in the car's audio service
(`MicomAudioService.adjustStreamVolume(3, ±1, detents, 9)`): the car picks the stream that is playing,
steps it one level per detent, sends the MICOM volume command and shows its own volume panel. TUNE keeps
its normal use everywhere else (radio, USB and Bluetooth lists, car screens). During a call the car
blocks TUNE before GPM hears it, so TUNE doesn't change call volume.

Not done: CarPlay (DiPO's path, read in code only, no iPhone test), and TUNE as list scrolling inside
Android Auto: GPM registers no rotary controller with the phone, so that would change how the phone
treats the car.

## Smaller items

- **One CarPlay session dropped 44 s after starting** (iAP2 link timeouts, the iPhone left the car's
  Wi-Fi), right after a USB/hotspot reset; back in 10 s. Seen once; watch for it.
- **The head unit stays awake through an overnight AC charge**, logging the whole time (guess: normal
  for this car while charging). drive-log-creta's storage cap and quiet mode cover it.
- **The car's own navigation sends railway-crossing and speed-limit data during Android Auto** (its
  trap frames); rhd passes the speed limit along with the countdown bar. It never sent a hazard
  distance, so no hazard pop-up was seen.
