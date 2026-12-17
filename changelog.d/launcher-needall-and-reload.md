- **Home screen tiles update when a mod is turned on or off.** The home screen redraws once
  the next time you return to it, instead of after a restart. Mods' hooks in the launcher
  can ask for the same with `ModContext.reloadLauncher()`. New hook point
  `launcher.MenuList.new` (#304). Tested on a US Hyundai Ioniq 5 (260507).
