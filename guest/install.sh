#!/bin/sh
set -eu
apk add --no-cache tigervnc icewm pcmanfm mousepad netsurf xterm dbus dbus-x11 \
  xauth xdpyinfo xwininfo xkeyboard-config xkbcomp font-dejavu adwaita-icon-theme ca-certificates
dbus-uuidgen --ensure
mkdir -p /root/.icewm /root/Documents /root/Desktop /usr/local/bin
cp /opt/setup/session.sh /usr/local/bin/litebox
cp /opt/setup/desktop.sh /usr/local/bin/litebox-desktop
chmod 755 /usr/local/bin/litebox*
cat >/root/.icewm/menu <<'EOF'
prog "Files" folder pcmanfm /root/Documents
prog "Text Editor" accessories-text-editor mousepad --disable-server
prog "NetSurf" web-browser netsurf
prog "Terminal" utilities-terminal xterm
EOF
cat >/root/.icewm/preferences <<'EOF'
TaskBarShowCPUStatus=0
TaskBarShowNetStatus=0
TaskBarShowMailboxStatus=0
DesktopBackgroundColor="rgb:13/27/38"
ShowProgramsMenu=0
ShowHelp=0
ShowLogoutMenu=0
EOF
printf '%s\n' 'Welcome to LiteBox' '' 'Save your files in Documents. They stay here between sessions.' 'Resetting Alpine deletes everything in this desktop.' > /root/Documents/Welcome.txt
for bin in Xvnc pcmanfm mousepad netsurf icewm-session xauth dbus-run-session xterm; do command -v "$bin"; done
