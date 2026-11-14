#!/bin/bash
# Convierte una Raspberry Pi con Raspberry Pi OS Lite (Bookworm o más nuevo) en una SlimBox.
#
#   git clone https://github.com/mlinescode/slimtv && cd slimtv
#   sudo box/setup.sh                    # TV con HDMI
#   sudo box/setup.sh --video ntsc       # TV de tubo por la salida de video compuesto (RCA amarillo)
#   sudo box/setup.sh --video pal        # ...en países con PAL (para PAL-M / PAL-N ver box/README.md)
#
# Qué hace (todo se deshace con  sudo box/setup.sh --uninstall):
#   1. Instala Chromium, cage (kiosko Wayland), v4l-utils (cec-ctl), ir-keytable, alsa-utils y fuentes.
#   2. Habilita el teclado virtual (/dev/uinput) para el grupo input.
#   3. Crea slimbox.service (servidor) y slimbox-keys.service (mapa de teclas del control por CEC).
#   4. Inicia sesión sola en tty1 y abre el kiosko (box/kiosk.sh).
#   5. Opcional: salida de video compuesto para TVs sin HDMI.
set -euo pipefail

BOX="$(cd "$(dirname "$0")" && pwd)"
USER_NAME="${SUDO_USER:-${USER}}"
HOME_DIR="$(getent passwd "$USER_NAME" | cut -d: -f6)"
VIDEO="hdmi"
UNINSTALL=0
while [ $# -gt 0 ]; do
  case "$1" in
    --video) VIDEO="$2"; shift 2 ;;
    --uninstall) UNINSTALL=1; shift ;;
    *) echo "Opción desconocida: $1"; exit 1 ;;
  esac
done
[ "$(id -u)" = 0 ] || { echo "Córrelo con sudo."; exit 1; }
[ "$USER_NAME" != root ] || { echo "Córrelo con sudo desde tu usuario normal, no como root."; exit 1; }

BOOT=/boot/firmware; [ -d "$BOOT" ] || BOOT=/boot
MARK="# slimbox"

# config.txt no admite comentarios al final de una línea: lo nuestro va entre dos marcas.
video_reset() {
  sed -i '/^# slimbox-begin$/,/^# slimbox-end$/d' "$BOOT/config.txt"
  sed -i 's/^dtoverlay=vc4-kms-v3d,composite$/dtoverlay=vc4-kms-v3d/' "$BOOT/config.txt"
  sed -i 's/ video=Composite-1:[^ ]*//; s/ vc4.tv_norm=[^ ]*//' "$BOOT/cmdline.txt"
}

if [ "$UNINSTALL" = 1 ]; then
  systemctl disable --now slimbox.service slimbox-keys.service 2>/dev/null || true
  rm -f /etc/systemd/system/slimbox.service /etc/systemd/system/slimbox-keys.service \
        /etc/udev/rules.d/60-slimbox-uinput.rules /etc/modules-load.d/slimbox.conf \
        /etc/chromium/policies/managed/slimbox.json \
        /etc/systemd/system/getty@tty1.service.d/slimbox-autologin.conf
  sed -i "/$MARK/d" "$HOME_DIR/.bash_profile" 2>/dev/null || true
  video_reset
  systemctl daemon-reload
  echo "SlimBox desinstalado. Tus celulares vinculados siguen en $HOME_DIR/.config/slimbox (bórralo si quieres)."
  exit 0
fi

echo "==> Paquetes"
apt-get update -q
BROWSER_PKG=chromium; apt-cache show chromium >/dev/null 2>&1 || BROWSER_PKG=chromium-browser
apt-get install -y -q --no-install-recommends "$BROWSER_PKG" cage python3 v4l-utils ir-keytable alsa-utils \
  fonts-roboto wget
# DRM para Netflix/Spotify/Disney+ (Widevine). Raspberry Pi lo publica para sus placas; en otras puede no existir.
apt-get install -y -q libwidevinecdm0 2>/dev/null || echo "   (sin libwidevinecdm0: las apps con DRM no van a reproducir)"

echo "==> Teclado virtual (/dev/uinput)"
echo "uinput $MARK" > /etc/modules-load.d/slimbox.conf
echo 'KERNEL=="uinput", GROUP="input", MODE="0660"' > /etc/udev/rules.d/60-slimbox-uinput.rules
modprobe uinput || true
udevadm control --reload-rules && udevadm trigger --subsystem-match=misc || true
usermod -aG input,video,render,audio "$USER_NAME"

echo "==> Chromium: Inicio = SlimBox, sin avisos ni traductor"
mkdir -p /etc/chromium/policies/managed
cat > /etc/chromium/policies/managed/slimbox.json <<'EOF'
{
  "HomepageLocation": "http://127.0.0.1:8765/tv/",
  "HomepageIsNewTabPage": false,
  "RestoreOnStartup": 4,
  "RestoreOnStartupURLs": ["http://127.0.0.1:8765/tv/"],
  "PasswordManagerEnabled": false,
  "TranslateEnabled": false,
  "BrowserSignin": 0,
  "PromotionalTabsEnabled": false,
  "DefaultBrowserSettingEnabled": false,
  "AutofillAddressEnabled": false,
  "AutofillCreditCardEnabled": false
}
EOF

echo "==> Servicios"
cat > /etc/systemd/system/slimbox.service <<EOF
[Unit]
Description=SlimBox: inicio de la TV y control remoto desde el celular
After=network.target sound.target

[Service]
User=$USER_NAME
ExecStart=/usr/bin/python3 $BOX/slimbox.py
Restart=always
RestartSec=3
Nice=-2

[Install]
WantedBy=multi-user.target
EOF
cat > /etc/systemd/system/slimbox-keys.service <<EOF
[Unit]
Description=SlimBox: teclas del control de la TV por HDMI-CEC
After=systemd-udev-settle.service

[Service]
Type=oneshot
ExecStart=/bin/sh -c 'for d in /sys/class/rc/rc*; do grep -q cec "\$d/protocols" 2>/dev/null && ir-keytable -s "\$(basename \$d)" -c -w $BOX/cec-keymap.toml; done; true'

[Install]
WantedBy=multi-user.target
EOF
systemctl daemon-reload
systemctl enable slimbox.service slimbox-keys.service

echo "==> Inicio de sesión automático en tty1 y kiosko"
mkdir -p /etc/systemd/system/getty@tty1.service.d
cat > /etc/systemd/system/getty@tty1.service.d/slimbox-autologin.conf <<EOF
[Service]
ExecStart=
ExecStart=-/sbin/agetty --autologin $USER_NAME --noclear %I \$TERM
EOF
touch "$HOME_DIR/.bash_profile"
sed -i "/$MARK/d" "$HOME_DIR/.bash_profile"
echo "[ \"\$(tty)\" = /dev/tty1 ] && while true; do sh $BOX/kiosk.sh; sleep 2; done $MARK" >> "$HOME_DIR/.bash_profile"
chown "$USER_NAME:" "$HOME_DIR/.bash_profile"
chmod +x "$BOX/kiosk.sh" "$BOX/slimbox.py"

echo "==> Video: $VIDEO"
video_reset
case "$VIDEO" in
  hdmi) ;;
  ntsc|pal|pal-m|pal-n)
    # Salida compuesta (RCA). En la Pi Zero 2 W son los pines "TV"; en la Pi 3/4/5, el conector de 3.5 mm
    # con un cable AV de 4 polos. La Pi 4 necesita enable_tvout (desactiva el 4K a 60 Hz).
    if grep -q '^dtoverlay=vc4-kms-v3d$' "$BOOT/config.txt"; then
      sed -i 's/^dtoverlay=vc4-kms-v3d$/dtoverlay=vc4-kms-v3d,composite/' "$BOOT/config.txt"
    else
      printf '# slimbox-begin\ndtoverlay=vc4-kms-v3d,composite\n# slimbox-end\n' >> "$BOOT/config.txt"
    fi
    printf '# slimbox-begin\nenable_tvout=1\n# slimbox-end\n' >> "$BOOT/config.txt"
    case "$VIDEO" in
      ntsc)  MODE="video=Composite-1:720x480@60ie" ;;
      pal)   MODE="video=Composite-1:720x576@50ie" ;;
      pal-m) MODE="video=Composite-1:720x480@60ie vc4.tv_norm=PAL-M" ;;
      pal-n) MODE="video=Composite-1:720x576@50ie vc4.tv_norm=PAL-N" ;;
    esac
    sed -i "1 s/\$/ $MODE/" "$BOOT/cmdline.txt" ;;
  *) echo "Video desconocido: $VIDEO (usa hdmi, ntsc, pal, pal-m o pal-n)"; exit 1 ;;
esac

echo
echo "Listo. Reinicia con:  sudo reboot"
echo "La TV va a mostrar el inicio de SlimBox y un código QR para vincular tu celular."
