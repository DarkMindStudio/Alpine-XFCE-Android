#!/bin/sh
# Debian 12 lightweight desktop launcher for Linux on Android.
#
# The first start installs the desktop packages from Debian's official
# repositories inside the rootfs. Later starts skip provisioning entirely.
# Everything is served on loopback only.

DNUM=1
GEOM="${DESKTOP_GEOMETRY:-720x1600}"
DPI="${DESKTOP_DPI:-108}"
RFB_PORT="${DESKTOP_RFB_PORT:-5901}"
WEB_PORT="${DESKTOP_WEB_PORT:-6080}"
export LANG="${DESKTOP_LANG:-C.UTF-8}"
export DISPLAY=":$DNUM"
export XDG_RUNTIME_DIR=/tmp/xdg-runtime
export XDG_SESSION_TYPE=x11
export SAL_USE_VCLPLUGIN=gen
LOG=/var/log/desktop
MARK=/var/lib/lm-desktop-ready

mkdir -p "$LOG" /tmp/.X11-unix "$XDG_RUNTIME_DIR" /var/lib /root/.config
chmod 1777 /tmp/.X11-unix 2>/dev/null || true
chmod 700 "$XDG_RUNTIME_DIR" 2>/dev/null || true

if [ ! -f "$MARK" ]; then
    echo "[debian] first start: installing desktop packages"
    # A dangling/relative resolv.conf from the rootfs image must not swallow
    # the write; replace it with a regular file inside the rootfs.
    rm -f /etc/resolv.conf
    printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > /etc/resolv.conf
    [ -s /etc/machine-id ] || cat /proc/sys/kernel/random/uuid | tr -d '-\n' > /etc/machine-id
    # Container policy: package maintainer scripts must never try to start a
    # real init service (there is no systemd inside proot).
    mkdir -p /usr/sbin
    printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d
    chmod 755 /usr/sbin/policy-rc.d
    export DEBIAN_FRONTEND=noninteractive
    APT_OPTS="-o DPkg::Lock::Timeout=180 -o APT::Sandbox::User=root"
    apt-get $APT_OPTS update || exit 10
    apt-get $APT_OPTS install -y --no-install-recommends \
        lxde-core lxterminal tigervnc-standalone-server novnc websockify \
        dbus-x11 xterm xauth xkb-data xfonts-base \
        fonts-dejavu-core fonts-noto-core || exit 11
    touch "$MARK"
fi

# The app binds its slim noVNC page here. It must end up inside the document
# root that websockify serves.
if [ -f /usr/local/share/lm.html ] && [ -d /usr/share/novnc ]; then
    cp -f /usr/local/share/lm.html /usr/share/novnc/lm.html
fi

[ -x /usr/bin/Xvnc ] || { echo "[debian] Xvnc is missing"; exit 12; }
[ -d /usr/share/novnc ] || { echo "[debian] noVNC is missing"; exit 13; }
[ -x /usr/bin/startlxde ] || { echo "[debian] startlxde is missing"; exit 14; }
[ -x /usr/bin/websockify ] || { echo "[debian] websockify is missing"; exit 15; }

# Remove leftovers from a previous session that did not shut down cleanly.
if command -v pkill >/dev/null 2>&1; then
    pkill -f "Xvnc :$DNUM" 2>/dev/null || true
    pkill -f "startlxde" 2>/dev/null || true
    pkill -f "lxpanel" 2>/dev/null || true
    pkill -f "openbox" 2>/dev/null || true
    pkill -f "websockify.*$WEB_PORT" 2>/dev/null || true
fi
rm -f "/tmp/.X$DNUM-lock" "/tmp/.X11-unix/X$DNUM" 2>/dev/null || true

Xvnc ":$DNUM" -geometry "$GEOM" -depth 24 -dpi "$DPI" \
    -SecurityTypes None -localhost -AlwaysShared -rfbport "$RFB_PORT" \
    >"$LOG/debian-xvnc.log" 2>&1 &

# Wait for the X socket instead of a blind sleep: slow phones take longer.
i=0
while [ ! -S "/tmp/.X11-unix/X$DNUM" ] && [ "$i" -lt 40 ]; do
    i=$((i + 1))
    sleep 0.5
done

if command -v dbus-launch >/dev/null 2>&1; then
    eval "$(dbus-launch --sh-syntax 2>/dev/null)"
fi
startlxde >"$LOG/debian-lxde.log" 2>&1 &

websockify --web=/usr/share/novnc "$WEB_PORT" "127.0.0.1:$RFB_PORT" \
    >"$LOG/debian-websockify.log" 2>&1 &

echo "READY http://127.0.0.1:$WEB_PORT/lm.html"
exit 0
