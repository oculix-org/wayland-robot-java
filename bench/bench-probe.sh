#!/bin/sh
# Reproducible measurement of wayland-robot-java on the current Wayland desktop.
#
# Usage:  sh bench/bench-probe.sh [runs] [warmup] [opens] [pause-ms]
#         (defaults: 20 runs, 3 warm-up colours, 5 engine openings, no pause
#         between capture attempts)
# Needs:  Java 17+, wev, and the -cli jar built by `mvn package`;
#         mesa-utils and pciutils to record the renderer and the display adapter.
# Env:    JAR  path of the -cli jar (default: target/wayland-robot-java-*-cli.jar)
#         OUT  folder for the results (default: bench/results)
# Output: OUT/<desktop>-<date>.log (environment, summary, verdict),
#         .csv (raw values, one line per action and capture attempt), .wev.log
#
# Do not touch the mouse or the keyboard while it runs: wev would record your
# own events next to the robot's.
set -e
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(dirname "$HERE")
JAR=${JAR:-$(ls "$ROOT"/target/wayland-robot-java-*-cli.jar 2>/dev/null | head -n 1)}
OUT=${OUT:-$HERE/results}
RUNS=${1:-20}
WARMUP=${2:-3}
OPENS=${3:-5}
PAUSE=${4:-0}

if [ -z "$JAR" ] || [ ! -f "$JAR" ]; then
    echo "No -cli jar found: run 'mvn package' first, or set JAR=/path/to/wayland-robot-java-<version>-cli.jar"
    exit 1
fi
command -v wev >/dev/null || { echo "wev is not installed"; exit 1; }

STAMP=$(date +%Y%m%d-%H%M%S)
NAME=$(echo "${XDG_CURRENT_DESKTOP:-unknown}" | tr ':A-Z' '-a-z')-$STAMP
WORK=$(mktemp -d)
mkdir -p "$OUT"
cp "$HERE/BenchProbe.java" "$WORK/"
cd "$WORK"

# wev, a native Wayland window, opens in the middle of the screen and receives the clicks and keys
stdbuf -oL wev > wev.log 2>&1 &
WEV=$!
sleep 4
TOKEN=${XDG_STATE_HOME:-$HOME/.local/state}/wayland-robot-java/portal-restore-token
{
    echo "== Run =="
    echo "jar        = $(basename "$JAR"), sha256 $(sha256sum "$JAR" | cut -d' ' -f1)"
    echo "token      = $( [ -s "$TOKEN" ] && echo "portal restore token present" || echo "no portal restore token" )"
    echo "command    = bench-probe.sh $RUNS $WARMUP $OPENS $PAUSE"
    echo
} > bench.log
java --enable-native-access=ALL-UNNAMED -Dslf4j.internal.verbosity=ERROR \
    -cp "$JAR" BenchProbe.java "$RUNS" "$WARMUP" "$OPENS" "$PAUSE" >> bench.log 2>&1 || true
sleep 2
kill "$WEV" 2>/dev/null || true

# wev prints each event once per wl_pointer or wl_keyboard object: count distinct serials
CLICKS=$(grep -o "serial: [0-9]*; time: [0-9]*; button: 272 (left), state: 1" wev.log | sort -u | wc -l)
# A key is counted by the symbol it types, not by its key code: "a" is code 38 on
# a real keyboard, and whatever the engine's own layout gives it on a virtual one
# (9 with CosmicRobot, whose 20 keys this script used to report as 0). wev prints
# the symbol on the line after the event.
KEYS=$(awk '
    /wl_keyboard\] key: serial:/ {
        pressed = /state: 1/
        serial = $0; sub(/.*serial: /, "", serial); sub(/;.*/, "", serial)
        fresh = pressed && !(serial in seen)
        if (pressed) seen[serial] = 1
        next
    }
    fresh && /sym: a +\(97\)/ { n++ }
    { fresh = 0 }
    END { print n + 0 }' wev.log)
CAPTURES=$(grep -o "captures passed = [0-9]*" bench.log | grep -o "[0-9]*$" || echo 0)

{
    echo
    echo "== Received by wev =="
    echo "clicks received = $CLICKS/$RUNS"
    echo "keys received   = $KEYS/$RUNS"
    if [ "$CLICKS" = "$RUNS" ] && [ "$KEYS" = "$RUNS" ] && [ "$CAPTURES" = "$RUNS" ]; then
        echo "VERDICT         = PASS (all captures, clicks and keys)"
    else
        echo "VERDICT         = FAIL (captures $CAPTURES/$RUNS, clicks $CLICKS/$RUNS, keys $KEYS/$RUNS)"
    fi
} >> bench.log

cp bench.log "$OUT/$NAME.log"
cp bench.csv "$OUT/$NAME.csv" 2>/dev/null || true
cp wev.log "$OUT/$NAME.wev.log"
for f in fail-*.png; do
    [ -f "$f" ] && cp "$f" "$OUT/$NAME-$f"
done
cat bench.log
echo "results: $OUT/$NAME.log"
