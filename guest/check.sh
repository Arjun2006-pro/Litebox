#!/bin/sh
set -eu
mkfifo /tmp/control
exec 3<>/tmp/control
sh /usr/local/bin/litebox 1280x720 icewm 42 </tmp/control &
session=$!
trap 'echo stop >&3; kill "$session" 2>/dev/null || true' EXIT
export DISPLAY=:42 XAUTHORITY=/tmp/.Xauthority
i=0
until [ -S /tmp/litebox.rfb ] && xdpyinfo >/dev/null 2>&1; do
    kill -0 "$session"
    i=$((i+1)); [ "$i" -lt 90 ] || exit 1
    sleep 1
done
echo edit >&3
i=0
until xwininfo -root -tree > /tmp/windows && grep -qi pcmanfm /tmp/windows && grep -qi mousepad /tmp/windows; do
   i=$((i+1))
   if [ "$i" -gt 90 ]; then cat /tmp/windows; exit 1; fi
   sleep 1
done
grep -Ei 'pcmanfm|mousepad' /tmp/windows
