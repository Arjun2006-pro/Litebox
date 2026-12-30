#!/bin/sh
set -eu
wm=0
case "$1" in
  xfce) startxfce4 </dev/null & wm=$! ;;
  lxqt) startlxqt </dev/null & wm=$! ;;
  icewm)
    icewm-session </dev/null & wm=$!
    pcmanfm --desktop </dev/null &
    pcmanfm /root/Documents </dev/null &
    ;;
  *) exit 2 ;;
esac
trap 'kill "$wm" "$2" 2>/dev/null || true' EXIT
while IFS= read -r action; do
    case "$action" in
        files) pcmanfm /root/Documents </dev/null & ;;
        edit) mousepad --disable-server </dev/null & ;;
        web) netsurf </dev/null & ;;
        term) xterm -fa "DejaVu Sans Mono" -fs 12 </dev/null & ;;
        stop) break ;;
    esac
done
