#!/bin/sh
# Debian 12 lightweight desktop launcher for Linux on Android.
#
# The first start installs IceWM — a real X11 desktop with a task bar, window
# manager and application menu — plus a terminal and a file manager from
# Debian's official repositories inside the rootfs. The package set is kept
# deliberately small: on phones with aggressive memory management a full
# LXDE/GNOME installation makes dpkg run out of memory while unpacking.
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
LOG=/var/log/desktop
MARK=/var/lib/lm-desktop-ready

mkdir -p "$LOG" /tmp/.X11-unix "$XDG_RUNTIME_DIR" /var/lib /root/.config /root/.icewm
chmod 1777 /tmp/.X11-unix 2>/dev/null || true
chmod 700 "$XDG_RUNTIME_DIR" 2>/dev/null || true

# IceWM reads Android's /proc for its taskbar monitors, but proot hides those
# entries, so IceWM would warn about them every second and grow its log by
# megabytes. Disable the monitors once, unless the user already edited the file.
if [ ! -f /root/.icewm/preferences ]; then
    cat > /root/.icewm/preferences <<'EOF'
TaskBarShowAPMStatus=0
TaskBarShowCPUStatus=0
TaskBarShowMEMStatus=0
TaskBarShowMailboxStatus=0
TaskBarShowNetStatus=0
EOF
fi

# TigerVNC names its server binary differently across releases.
XVNC_BIN=""
find_xvnc() {
    for candidate in /usr/bin/Xvnc /usr/bin/Xtigervnc /usr/bin/Xvnc4; do
        if [ -x "$candidate" ]; then
            XVNC_BIN="$candidate"
            return 0
        fi
    done
    XVNC_BIN=""
    return 1
}
find_xvnc

if [ ! -f "$MARK" ] || [ -z "$XVNC_BIN" ] || [ ! -d /usr/share/novnc ] \
    || [ ! -x /usr/bin/icewm ] || [ ! -x /usr/bin/websockify ]; then
    echo "[debian] first start: installing the desktop"
    # A dangling/relative resolv.conf from the rootfs image must not swallow
    # the write; replace it with a regular file inside the rootfs.
    rm -f /etc/resolv.conf
    printf 'nameserver 1.1.1.1\nnameserver 8.8.8.8\n' > /etc/resolv.conf
    if [ ! -s /etc/machine-id ]; then
        cat /proc/sys/kernel/random/uuid 2>/dev/null | tr -d '-' | tr -d '\n' \
            > /etc/machine-id 2>/dev/null || true
    fi
    # Container policy: package maintainer scripts must never try to start a
    # real init service (there is no systemd inside proot).
    mkdir -p /usr/sbin
    printf '#!/bin/sh\nexit 101\n' > /usr/sbin/policy-rc.d
    chmod 755 /usr/sbin/policy-rc.d
    export DEBIAN_FRONTEND=noninteractive
    # Mobile networks in the region drop connections often; make apt retry
    # patiently instead of aborting the whole first start.
    APT_OPTS="-o DPkg::Lock::Timeout=300 -o APT::Sandbox::User=root \
-o Acquire::Retries=20 -o Acquire::http::Timeout=60 -o Acquire::https::Timeout=60 \
-o Acquire::ForceIPv4=true"
    # A previous attempt may have been killed in the middle of dpkg.
    dpkg --configure -a >/dev/null 2>&1 || true
    i=0
    until apt-get $APT_OPTS update; do
        i=$((i + 1))
        [ "$i" -ge 5 ] && { echo "[debian] apt update failed"; exit 10; }
        echo "[debian] apt update retry $i"
        sleep 5 2>/dev/null || true
    done
    apt-get $APT_OPTS install -y --no-install-recommends \
        icewm xterm x11-xserver-utils xfonts-base xkb-data fonts-dejavu-core \
        tigervnc-standalone-server novnc websockify \
        || exit 11
    # Optional extras: the desktop already works if this step fails.
    apt-get $APT_OPTS install -y --no-install-recommends pcmanfm lxterminal \
        || echo "[debian] optional applications were not installed"
    # Never mark the desktop ready unless every piece it needs really exists.
    find_xvnc
    if [ -z "$XVNC_BIN" ] || [ ! -d /usr/share/novnc ] \
        || [ ! -x /usr/bin/icewm ] || [ ! -x /usr/bin/websockify ]; then
        echo "[debian] desktop packages are incomplete"
        exit 11
    fi
    apt-get clean >/dev/null 2>&1 || true
    touch "$MARK"
fi

# The app binds its slim noVNC page here. It must end up inside the document
# root that websockify serves.
if [ -f /usr/local/share/lm.html ] && [ -d /usr/share/novnc ]; then
    cp -f /usr/local/share/lm.html /usr/share/novnc/lm.html
fi

[ -n "$XVNC_BIN" ] || { echo "[debian] Xvnc is missing"; exit 12; }
[ -d /usr/share/novnc ] || { echo "[debian] noVNC is missing"; exit 13; }
[ -x /usr/bin/icewm ] || { echo "[debian] IceWM is missing"; exit 14; }
[ -x /usr/bin/websockify ] || { echo "[debian] websockify is missing"; exit 15; }

# Remove leftovers from a previous session that did not shut down cleanly.
if command -v pkill >/dev/null 2>&1; then
    pkill -f ":$DNUM -geometry" 2>/dev/null || true
    pkill -f "icewm" 2>/dev/null || true
    pkill -f "pcmanfm" 2>/dev/null || true
    pkill -f "lxterminal" 2>/dev/null || true
    pkill -f "websockify.*$WEB_PORT" 2>/dev/null || true
fi
rm -f "/tmp/.X$DNUM-lock" "/tmp/.X11-unix/X$DNUM" 2>/dev/null || true

"$XVNC_BIN" ":$DNUM" -geometry "$GEOM" -depth 24 -dpi "$DPI" \
    -SecurityTypes None -localhost -AlwaysShared -rfbport "$RFB_PORT" \
    >"$LOG/debian-xvnc.log" 2>&1 &

# Wait for the X socket instead of a blind sleep: slow phones take longer.
i=0
while [ ! -S "/tmp/.X11-unix/X$DNUM" ] && [ "$i" -lt 40 ]; do
    i=$((i + 1))
    sleep 0.5 2>/dev/null || true
done
if [ ! -S "/tmp/.X11-unix/X$DNUM" ]; then
    echo "[debian] Xvnc did not start"
    tail -n 20 "$LOG/debian-xvnc.log" 2>/dev/null
    exit 16
fi

# A calm dark background behind the task bar and windows.
xsetroot -solid "#111827" >/dev/null 2>&1 || true

# IceWM brings the window manager, task bar and application menu.
icewm >"$LOG/debian-icewm.log" 2>&1 &

websockify --web=/usr/share/novnc "$WEB_PORT" "127.0.0.1:$RFB_PORT" \
    >"$LOG/debian-websockify.log" 2>&1 &

echo "READY http://127.0.0.1:$WEB_PORT/lm.html"
exit 0
