- **Vehicle command `climate`** (#505, `docs/vehicle-commands.md` section 9): `climate sync
  on|off`, `climate driver_only on|off`, `climate driver_temp up|down`, the climate screen's
  own presses through `setFrontClimateControl` (new hook point
  `framework.DatcService.setFrontClimateControl`, mapped from the Creta Electric India stock
  files like #525's points; newer than the map elsewhere). Refused unless the ignition and
  the climate are on; 3 a second at most. Guards tested off the car (`commands-test.sh`); the
  same command ran on a Creta Electric through a fork.
