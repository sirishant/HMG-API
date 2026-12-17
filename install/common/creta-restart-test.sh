#!/bin/bash
set -eu
cd "$(dirname "$0")/../.."
ROOT=$(mktemp -d)
trap 'rm -rf "$ROOT"' EXIT
export ROOT D=$ROOT/data/hmgapi HMGAPI_TEST_SHOW=1 VERSION=2.0.0-alpha.16 HMGAPI_SOURCE=app LOG=$ROOT/log PATH=$ROOT/bin:$PATH
mkdir -p "$D/public" "$ROOT"/{bin,system/bin,system/framework,data/data/hmgapi.app}
# A build outside the direct stock gear allowlist takes the vehicle-service path.
echo unknown >"$ROOT/system/framework/automotive.odex"
cat >"$ROOT/bin/md5" <<'SH'
#!/bin/sh
md5sum "$1"|cut -d' ' -f1
SH
cat >"$ROOT/bin/service" <<'SH'
#!/bin/sh
echo unexpected >> "$ROOT/stock"
SH
cat >"$ROOT/bin/am" <<'SH'
#!/bin/sh
echo "$*" >> "$ROOT/launch"
if [ -f "$ROOT/error" ];then
    rm "$ROOT/error"
    echo 'Error type 3'
fi
if [ -f "$ROOT/reject" ];then exit 1;fi
SH
cat >"$ROOT/system/bin/hmgapid" <<'SH'
#!/bin/sh
[ "$*" = 'vehicle gear.park' ] || exit 1
echo called >> "$ROOT/read"
cat "$ROOT/value"
if [ -f "$ROOT/next" ];then mv "$ROOT/next" "$ROOT/value";fi
[ ! -f "$ROOT/badrc" ]
SH
printf '#!/bin/sh\necho 1\n' >"$ROOT/bin/getprop"
printf '#!/bin/sh\necho slept >> "$ROOT/sleeps"\n' >"$ROOT/bin/sleep"
chmod +x "$ROOT"/bin/* "$ROOT"/system/bin/hmgapid
run() {
    : > "$ROOT/read"; : > "$ROOT/launch"; : > "$ROOT/sleeps"
    echo "gear.park $1" >"$ROOT/value"
    sh -c '. ./install/common/lib.sh; progress_begin update 6; progress_app_installed; progress_end done updated owner'
    test "$(wc -l <"$ROOT/read")" -eq "$2"
    test "$(wc -l <"$ROOT/launch")" -eq "$3"
    test "$(wc -l <"$ROOT/sleeps")" -lt 2
    grep -qx "shown=$4" "$D/public/progress"
    test -s "$D/public/restart-needed"
    test ! -e "$ROOT/stock"
    echo "PASS $5"
}
M=$D/public/restart-needed
sh -c '. ./install/common/lib.sh; progress_begin update 6; progress_app_installed; progress_end failed failed no'
test ! -e "$M"
sh -c '. ./install/common/lib.sh; progress_begin update 6; progress_end done deferred owner'
test ! -e "$M"
run 0 1 0 '' 'out of Park retains restart reminder without launch'
test "$(stat -c %a "$M")" = 644
echo retained >"$M"
run 1 1 1 1 'Park, one launch'
grep -qx retained "$M"
run 10 2 0 '' 'reject substring'
touch "$ROOT/badrc"
run 1 2 0 '' 'reject error with misleading output'
rm "$ROOT/badrc"
echo 'gear.park 1' >"$ROOT/next"
run - 2 1 1 'vehicle service recovers'
touch "$ROOT/error"
run 1 2 2 1 'am startup error despite exit zero'
touch "$ROOT/error"
echo 'gear.park 0' >"$ROOT/next"
run 1 2 1 '' 'shift out of Park on retry'
touch "$ROOT/reject"
run 1 2 2 '' 'bounded failure, reminder survives'
