#!/bin/sh
# Linuxlator first-boot provisioning for Alpine Linux (minirootfs).
set -eu
export LANG=C.UTF-8
export LC_ALL=C.UTF-8
export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin

echo "[linuxlator] Alpine provisioning started"

if ! grep -q '/community' /etc/apk/repositories; then
  ver=$(cut -d. -f1,2 /etc/alpine-release)
  echo "https://dl-cdn.alpinelinux.org/alpine/v${ver}/community" >> /etc/apk/repositories
fi
apk update
apk add --no-cache \
  xfce4 xfce4-terminal xfce4-panel xfce4-session xfce4-settings thunar \
  x11vnc xvfb dbus-x11 dbus \
  pulseaudio pulseaudio-utils sudo shadow bash ca-certificates curl \
  font-dejavu xdg-utils firefox

if ! id linuxlator >/dev/null 2>&1; then
  uid=1000
  while id -u "$uid" >/dev/null 2>&1 && [ "$uid" -lt 1100 ]; do uid=$((uid + 1)); done
  adduser -D -u "$uid" -s /bin/bash linuxlator
fi
uid=$(id -u linuxlator)
gid=$(id -g linuxlator)
mkdir -p /etc/linuxlator
printf '%s:%s\n' "$uid" "$gid" > /etc/linuxlator/uid
chown -R linuxlator:linuxlator /home/linuxlator 2>/dev/null || true

mkdir -p /etc/sudoers.d
printf 'linuxlator ALL=(ALL) NOPASSWD:ALL\n' > /etc/sudoers.d/linuxlator
chmod 0440 /etc/sudoers.d/linuxlator

mkdir -p /etc/pulse
if ! grep -q 'Linuxlator' /etc/pulse/default.pa 2>/dev/null; then
  cat >> /etc/pulse/default.pa <<'PULSE'

### Linuxlator
load-module module-native-protocol-tcp auth-anonymous=1 listen=127.0.0.1 port=4713
load-module module-pipe-sink file=/tmp/pulse-sink.raw sink_name=android rate=44100 format=s16le channels=2
set-default-sink android
PULSE
fi

[ -s /etc/machine-id ] || dbus-uuidgen > /etc/machine-id

mkdir -p /etc/linuxlator
touch /etc/linuxlator/provisioned
echo "[linuxlator] Alpine provisioning finished"
