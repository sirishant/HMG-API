- **Creta Electric India 260902: the whole map from its stock files** (629 of 630 points).
  The map listed 148 points as missing: #551's new points (climate, EV, media, settings,
  voice and more), #293's mode, MICOM audio and camera points, and the 27 ★-key points and
  the split-screen check, which this build obfuscates and #549 now finds by the code around
  them. `map-car.py` on the stock tree finds all of them, so ★ key choices should work on
  this build too (not tried on the car yet). Two entries the map took from `maps/base` were
  wrong here: `rightscreen.AvOffView` is class `q` on this build, not `r` (`r` is the right
  screen's mode listener), and `framework.UsbHostManager.usbDeviceAddedWithoutSerial` isn't
  in this build (as on 260430), so it's now listed missing. The 3 iAP2 methods that waited
  for code signatures have them. Off-car only: the points added since the last check on the
  car (#501) wait for one.
