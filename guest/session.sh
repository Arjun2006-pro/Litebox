#!/bin/sh
set -eu
geometry=$1
desktop=$2
export HOME=/root USER=root LOGNAME=root SHELL=/bin/sh LANG=C.UTF-8
export XDG_RUNTIME_DIR=/run/user/0 XDG_SESSION_TYPE=x11 GTK_USE_PORTAL=0
export QT_X11_NO_MITSHM=1 GDK_BACKEND=x11 LIBGL_ALWAYS_SOFTWARE=1 NO_AT_BRIDGE=1
export XAUTHORITY=/tmp/.Xauthority DISPLAY=:$3
umask 077
mkdir -p "$XDG_RUNTIME_DIR" /tmp/.X11-unix /root/Desktop /root/Documents
chmod 700 "$XDG_RUNTIME_DIR"
if [ "$desktop" = xfce ] && ! command -v startxfce4 >/dev/null; then
    apk add --no-cache xfce4
elif [ "$desktop" = lxqt ] && ! command -v startlxqt >/dev/null; then
    apk add --no-cache lxqt-session lxqt-panel pcmanfm-qt openbox lxqt-config
fi
rm -f /tmp/litebox.rfb "$XAUTHORITY" "/tmp/.X$3-lock" "/tmp/.X11-unix/X$3"
touch "$XAUTHORITY"
xauth add "$DISPLAY" . "$(od -An -N16 -tx1 /dev/urandom | tr -d ' \n')"
Xvnc "$DISPLAY" -geometry "$geometry" -depth 24 -auth "$XAUTHORITY" -nolisten tcp \
    -rfbport -1 -rfbunixpath /tmp/litebox.rfb -rfbunixmode 0600 -SecurityTypes None \
    -AlwaysShared -FrameRate 24 -extension MIT-SHM -extension GLX </dev/null &
server=$!
trap 'kill "$server" 2>/dev/null || true; rm -f /tmp/litebox.rfb' EXIT
i=0
until xdpyinfo >/dev/null 2>&1; do
    kill -0 "$server" || exit 1
    i=$((i + 1))
    [ "$i" -lt 300 ] || exit 1
    sleep 0.1
done
echo LITEBOX_READY
exec dbus-run-session -- /bin/sh /usr/local/bin/litebox-desktop "$desktop" "$server"
