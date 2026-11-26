#!/bin/sh
# Host tests of the switch rules, the Bluetooth watchdog rules, the reopen-at-car-on rules (timings and choices) and the Bluetooth manager queue (a fake slow call); the hooks need the car.
set -e
cd "$(dirname "$0")"
CP=$(mktemp -d); trap 'rm -rf "$CP"' EXIT
javac --release 8 -Xlint:-options -nowarn -d "$CP" src/hmgapi/mods/projextras/Rules.java src/hmgapi/mods/projextras/BtRules.java src/hmgapi/mods/projextras/ReopenRules.java src/hmgapi/mods/projextras/AaBtRules.java src/hmgapi/mods/projextras/BtcmQueue.java tools/test/hmgapi/mods/projextras/AaBtRulesTest.java tools/test/hmgapi/mods/projextras/BtcmQueueTest.java \
    tools/test/hmgapi/mods/projextras/RulesTest.java tools/test/hmgapi/mods/projextras/BtRulesTest.java tools/test/hmgapi/mods/projextras/ReopenRulesTest.java
java -cp "$CP" hmgapi.mods.projextras.RulesTest
java -cp "$CP" hmgapi.mods.projextras.BtRulesTest
java -cp "$CP" hmgapi.mods.projextras.ReopenRulesTest
java -cp "$CP" hmgapi.mods.projextras.AaBtRulesTest
java -cp "$CP" hmgapi.mods.projextras.BtcmQueueTest
