- **Hook points for turn-by-turn's distance bar and AR HUD check.** The car navigation's
  warning frame, in both its forms (`framework.NavigationCluster.updateTbtTrapInfo`, 17
  ints, and `updateTbtTrapInfoNew` with `framework.NaviTbtTrapInfo`, its Parcel constructor
  `.new` and `.barGraphLevel`), and the owner's AR HUD view
  (`framework.UsmManager.getHudArView`). Phone Turn-by-Turn reaches them by name today
  (projection-tbt #7); with these it goes through the maps like every other point. The names
  aren't obfuscated. They're found in the Creta Electric India 260430 and 260902 stock files
  and in the stock trees of 23 other builds; with the builds that share a framework name set
  with those, 46 of the 54 maps have them. The other 8 maps list them as missing until
  `map-car.py` on the car's stock tree or a Car Report from a newer HMG-API maps them, so a
  build without one of them doesn't fail its map. Tested off-car only.
