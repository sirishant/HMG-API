- **New vehicle readings: the ignition, the front seat belts and the front climate** (#505):
  `ignition` (body control, `framework.BcmService.isIgnitionOn`), `belt.driver` and
  `belt.passenger` (telematics CAN service, `framework.HscanService.driverSeatBelt` and
  `passengerSeatBelt`), and from climate control's pushes `climate.on`, `climate.sync`,
  `climate.driver_only`, `climate.driver_temp` and `climate.passenger_temp` (`vehicle/Climate`,
  tested off the car in `commands-test.sh`; points `framework.DatcListenerStub.temperature`
  and `framework.DatcStatus.operation`, `sync`, `driverOnly`, `driverTempCelsius` and
  `passengerTempCelsius`). Read on a Creta Electric through a fork since November; this code
  is tested off the car only.
- **`can_db_generation`** (new reading and hook point `framework.HevService.canDbGeneration`,
  `IHEVService.getCanDBGenerationInfo`): the car's CAN database generation. The stock EV,
  navigation, launcher and settings apps pick which signals to read by it; 2 on E-GMP, 0 on
  the Creta Electric (read on the car). The HEV service answers -1 until MICOM's first car
  information arrives, so it's read again every minute. HMG-API now goes by it too (below),
  mods can, and Car Reports show it per car. Until a car's map has it, the car reads as E-GMP.
- **EV readings below CAN database generation 2** (the Creta Electric India, `SU2IEV`):
  `hv.capacity_nominal` counts `BMS_EVENERGYCAPA` in 1 Wh steps (the Creta read 102,800 Wh on a
  51.4 kWh car; the step is the one that agrees with the size `hv.energy` and `hv.soc` imply,
  and the generation only decides when they can't be read); `range`, when the cluster battery
  info doesn't carry one (the Creta's never does), comes from HEV `ADDED_DIST_DATC_OFF` (bits
  8-23, as its EV app reads it); and a new reading, `aux.compressor_power` (HEV
  `PWR_E_COMPRESSOR`, 10 W steps), the "Climate" of the Creta's consumption screen, since it
  doesn't send `aux.climate_power`. Three framework hook points
  (`framework.HevFlag.compressorPower`, `addedRangeClimateOff` and `rangeHidden`); E-GMP cars
  are unchanged.
- **Where the 13 new points are mapped:** from the Creta Electric India 260430 and 260902 stock
  files. 260902 takes them from `maps/base`, and 260430 from its framework name set, which all
  three Indian 260430 maps share. Every other map lists them as newer than the map, so those
  readings are `-` there until its stock tree (`map-car.py`) or a newer Car Report maps them.
