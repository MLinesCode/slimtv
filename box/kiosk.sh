#!/bin/sh
# Pantalla de SlimBox: Chromium a pantalla completa dentro de cage (un compositor Wayland de una sola
# ventana, mucho más liviano que un escritorio). Lo arranca ~/.bash_profile al iniciar sesión en tty1.
# Si Chromium se cierra o se cae, vuelve a abrirse en el inicio.

PROFILE="$HOME/.config/slimbox/chromium"
URL="http://127.0.0.1:8765/tv/"
BROWSER=$(command -v chromium || command -v chromium-browser)

# Espera al servidor (slimbox.service) para no mostrar una página de error al encender.
i=0
while [ $i -lt 30 ] && ! wget -q -O /dev/null "$URL" 2>/dev/null; do sleep 1; i=$((i + 1)); done

# Con menos de 1 GB de RAM (Pi Zero 2 W, Pi 3), Chromium entra en su modo para equipos modestos.
MEM_MB=$(awk '/MemTotal/ {print int($2 / 1024)}' /proc/meminfo)
LOW=""
[ "$MEM_MB" -lt 1100 ] && LOW="--enable-low-end-device-mode --renderer-process-limit=2 --disk-cache-size=33554432"

# Cada app abre en la misma pestaña; Inicio vuelve aquí. El puerto 9222 solo escucha en 127.0.0.1.
exec cage -d -s -- "$BROWSER" \
  --kiosk --noerrdialogs --disable-infobars --no-first-run --disable-session-crashed-bubble \
  --ozone-platform=wayland --user-data-dir="$PROFILE" \
  --remote-debugging-port=9222 --remote-debugging-address=127.0.0.1 \
  --autoplay-policy=no-user-gesture-required --check-for-update-interval=31536000 \
  --disable-features=Translate,MediaRouter --password-store=basic $LOW \
  "$URL"
