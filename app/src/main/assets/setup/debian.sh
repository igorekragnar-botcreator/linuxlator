#!/bin/sh
# Linuxlator first-boot provisioning for Debian 13 (trixie).
# Runs as fake root inside proot via /bin/sh. Must be idempotent.
set -eu
export DEBIAN_FRONTEND=noninteractive
export LANG=C.UTF-8
export LC_ALL=C.UTF-8
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

echo "[linuxlator] Debian provisioning started"
apt-get update

apt-get install -y --no-install-recommends \
  xfce4 xfce4-terminal xfce4-goodies \
  x11vnc xvfb dbus-x11 dbus \
  pulseaudio pulseaudio-utils sudo passwd ca-certificates curl \
  fonts-dejavu-core xdg-utils

if apt-cache show firefox-esr >/dev/null 2>&1; then
  apt-get install -y --no-install-recommends firefox-esr
else
  apt-get install -y --no-install-recommends chromium || true
fi

if ! id linuxlator >/dev/null 2>&1; then
  uid=1000
  while id -u "$uid" >/dev/null 2>&1 && [ "$uid" -lt 1100 ]; do uid=$((uid + 1)); done
  useradd -u "$uid" -U -m -s /bin/bash linuxlator
fi
uid=$(id -u linuxlator)
gid=$(id -g linuxlator)
mkdir -p /etc/linuxlator
printf '%s:%s\n' "$uid" "$gid" > /etc/linuxlator/uid
chown -R linuxlator:linuxlator /home/linuxlator 2>/dev/null || true

mkdir -p /etc/sudoers.d
printf 'linuxlator ALL=(ALL) NOPASSWD:ALL\n' > /etc/sudoers.d/linuxlator
chmod 0440 /etc/sudoers.d/linuxlator

mkdir -p /etc/pulse/default.pa.d
cat > /etc/pulse/default.pa.d/linuxlator.pa <<'PULSE'
load-module module-native-protocol-tcp auth-anonymous=1 listen=127.0.0.1 port=4713
load-module module-pipe-sink file=/tmp/pulse-sink.raw sink_name=android rate=44100 format=s16le channels=2
set-default-sink android
PULSE
if ! grep -q 'default.pa.d' /etc/pulse/default.pa 2>/dev/null; then
  printf '\n.include /etc/pulse/default.pa.d\n' >> /etc/pulse/default.pa
fi

mkdir -p /var/lib/dbus
[ -s /var/lib/dbus/machine-id ] || dbus-uuidgen > /var/lib/dbus/machine-id

mkdir -p /etc/linuxlator
touch /etc/linuxlator/provisioned
echo "[linuxlator] Debian provisioning finished"
