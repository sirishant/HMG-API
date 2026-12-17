#!/bin/sh
# Off-car test of the progress screen's step list (core/app/java/hmgapi/app/Steps.java): its
# names must be the installers' own `progress N "..."` lines, in order, so the list on the
# screen is the steps install.sh (also an update) and uninstall.sh really run.
set -e
cd "$(dirname "$0")/../.."
CP=$(mktemp -d); trap 'rm -rf "$CP"' EXIT
javac -encoding UTF-8 --release 8 -Xlint:-options -nowarn -d "$CP" core/app/java/hmgapi/app/Steps.java
fail=0
for s in install uninstall; do
    want=$(sed -n 's/^progress [0-9][0-9]* "\(.*\)"$/\1/p' install/common/$s.sh)
    got=$(java -cp "$CP" hmgapi.app.Steps $s)
    if [ "$want" = "$got" ]; then
        echo "ok    $s.sh: $(echo "$got" | wc -l) steps, the same names and order as the progress screen"
    else
        echo "FAIL  $s.sh: the progress screen's steps (Steps.java) aren't the script's"
        printf 'script:\n%s\nscreen:\n%s\n' "$want" "$got"
        fail=1
    fi
done
exit $fail
