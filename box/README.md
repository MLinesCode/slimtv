# SlimBox (experimento): SlimTV para cualquier televisión

> **Estado: experimental.** El servidor, el inicio de la TV y el control desde el celular están probados
> en una PC Linux con Chromium. **Todavía no se probó en una Raspberry Pi real** (ver
> [Qué falta probar](#qué-falta-probar)).

SlimTV necesita una Android TV. SlimBox lleva la misma idea a **cualquier TV con una entrada de video**:
una TV vieja con HDMI, una TV "tonta" sin apps o incluso una **TV de tubo** con el conector RCA amarillo.
La caja hace todo el trabajo (procesa, se conecta a internet y abre las apps); la TV solo muestra la imagen.

| Inicio en la TV | Vincular el celular | En una TV de tubo (720×480) |
|---|---|---|
| ![Inicio](img/inicio.png) | ![Código QR](img/vincular.png) | ![TV de tubo](img/tv-tubo.png) |

## ¿Qué hardware conviene?

Depende de qué quieres ver. Lo que más pesa no es la potencia: es el **DRM** (Widevine). Netflix,
Disney+, Prime Video y Max solo dan buena calidad en equipos certificados por Google.

| Opción | Precio aprox. | Netflix, Disney+, Prime | YouTube, Pluto TV, Twitch, música | TV de tubo | Qué corre |
|---|---|---|---|---|---|
| **Stick Google TV certificado** (Chromecast con Google TV HD, Walmart Onn 4K, Xiaomi TV Box S) | US$20–50 | ✅ HD/4K | ✅ apps nativas | Con un convertidor HDMI→RCA (~US$6) | **SlimTV para Android, tal cual** (APK + scripts) |
| **Raspberry Pi 4 (2 GB)** | ~US$45 + fuente, caja y microSD | ⚠️ en el navegador, hasta 720p | ✅ | ✅ salida de 3.5 mm con cable AV | **SlimBox** (esta carpeta) |
| **Raspberry Pi 3 B (1 GB)** | ~US$35 | ❌ no recomendado | ✅ a 720p | ✅ salida de 3.5 mm | SlimBox |
| **Raspberry Pi Zero 2 W (512 MB)** — *el mínimo* | ~US$15 | ❌ | ⚠️ YouTube y Pluto a 480p, música sin problema | ✅ pines "TV" (soldar un cable RCA) | SlimBox en modo liviano |

**Recomendación:**

- **Si quieres que "simplemente funcione" con las apps de suscripción**: un stick Google TV certificado.
  Es la opción más barata *sin problemas*. SlimTV para Android le aplica la misma limpieza y el mismo
  launcher que a la Hisense. Para una TV sin HDMI, agrega un convertidor **HDMI→AV**.
- **Para experimentar, para TVs de tubo o para algo 100 % abierto**: una Raspberry Pi con SlimBox.
  La Pi 4 de 2 GB es la que mejor balancea precio y uso diario; la **Zero 2 W es el mínimo** que mueve
  el inicio, el control desde el celular, YouTube a baja resolución, Pluto TV y música.
- **Evita las "TV Box" genéricas** (MXQ, X96, H96, T95 y similares): no están certificadas (Netflix
  no carga o va en baja calidad) y varios modelos vienen de fábrica con malware que las usa como
  botnet. No valen lo que ahorras.

### Cómo se controla

| TV | Control |
|---|---|
| Con HDMI-CEC (casi todas desde ~2012: Anynet+, SimpLink, Bravia Sync, EasyLink…) | **El control de la propia TV** mueve el inicio, y la caja puede apagar la TV. |
| Sin CEC, o TV de tubo | **El celular** (el mismo panel de SlimTV), un **control "air mouse" USB** (~US$6, funciona como teclado) o un **receptor infrarrojo** TSOP38238 (~US$1) en un pin de la Pi para usar cualquier control viejo. |

## Cómo funciona

```
 Celular ──Wi-Fi──► slimbox.py :8765 ──► /dev/uinput (teclas para cualquier app)
 (remote.html,      │                 ├─► Chromium :9222, solo 127.0.0.1 (abrir apps, texto con acentos)
  el mismo de       │                 ├─► cec-ctl (apagar/encender la TV, volumen de la TV)
  SlimTV)           │                 └─► amixer (volumen de la caja)
                    ▼
        Chromium en modo kiosko (cage) ──► HDMI o video compuesto ──► la TV
        mostrando box/tv/index.html
```

- **Un solo proceso en Python, sin dependencias** (`slimbox.py`). Medido en una PC: ~28 MB de RAM (RSS)
  y nada de CPU mientras nadie lo usa. Lo que pesa es Chromium, no el servidor.
- **El panel del celular es el mismo archivo** que usa el launcher de Android
  ([`launcher/res/raw/remote.html`](../launcher/res/raw/remote.html)), sin cambios: SlimBox habla la misma
  API, con la misma vinculación por código y las mismas firmas HMAC-SHA256 (ver *Seguridad* en el
  [README principal](../README.md#seguridad)). Las mejoras al panel sirven para los dos.
- **Las "apps" son páginas web o programas**, definidos en [`apps.json`](apps.json): YouTube (versión TV),
  Pluto TV, Netflix, Spotify, Twitch y Kodi si está instalado. Agregar una es agregar una línea.
- **Inicio** vuelve siempre: desde el celular, desde la tecla Home/Menú del control de la TV o desde un
  teclado (Chromium tiene el inicio de SlimBox como página principal).
- **TV de tubo:** si la pantalla mide 600 px de alto o menos, el inicio usa letras más grandes, trazos
  gruesos (los finos parpadean en entrelazado) y márgenes amplios, porque el tubo recorta los bordes.

## Instalación (Raspberry Pi)

1. Graba **Raspberry Pi OS Lite** (64 bits para Pi 3/4/Zero 2 W) con [Raspberry Pi Imager](https://www.raspberrypi.com/software/).
   En la configuración del Imager pon tu **Wi-Fi**, un usuario y activa **SSH**.
2. Conecta la Pi a la TV y a la corriente. Entra por SSH desde la computadora (`ssh usuario@raspberrypi.local`):

   ```bash
   sudo apt install -y git
   git clone https://github.com/mlinescode/slimtv && cd slimtv
   sudo box/setup.sh                 # TV con HDMI
   sudo box/setup.sh --video ntsc    # TV de tubo (México, EE. UU., Centroamérica, Colombia, Perú, Chile…)
   sudo box/setup.sh --video pal-n   # Argentina, Uruguay, Paraguay
   sudo box/setup.sh --video pal-m   # Brasil
   sudo box/setup.sh --video pal     # Europa y el resto de PAL
   sudo reboot
   ```

3. La TV muestra el inicio y un **código QR**: escanéalo con el celular y listo.

Para personalizar las apps, copia `box/apps.json` a `~/.config/slimbox/apps.json` y edítalo.
`sudo box/setup.sh --uninstall` deshace todo.

### Probarlo en tu computadora (sin Raspberry Pi)

```bash
python3 box/slimbox.py --state /tmp/slimbox &
chromium --remote-debugging-port=9222 --user-data-dir=/tmp/slimbox-kiosk http://127.0.0.1:8765/tv/
```

Usa las flechas y Enter (mantén Enter para el menú de una app). Para el celular, abre en él la
dirección que muestra la pantalla *Celular*. Pruebas del protocolo: `python3 -m unittest box/test_slimbox.py`.

## Qué falta probar

Probado en una PC Linux (Chromium 1243, Python 3.13):

- ✅ Vincular con el QR y con el código; el panel del celular sin cambios; firmas, repetición y reloj.
- ✅ Flechas, OK sostenido y Atrás desde el celular hacia el inicio; abrir una app y volver al inicio.
- ✅ El QR se decodifica bien (comprobado con zxing); el inicio a 1280×720 y a 720×480.

Sin probar todavía, porque necesita el hardware:

- ⬜ `/dev/uinput`, `cec-ctl` y el mapa de teclas CEC en una Pi real.
- ⬜ La salida de video compuesto (los parámetros salen de la documentación de Raspberry Pi OS).
- ⬜ `kiosk.sh` con cage, consumo de RAM y fluidez en la Zero 2 W.
- ⬜ YouTube TV con el agente de usuario de Tizen (YouTube puede cambiarlo) y Netflix con Widevine en la Pi 4.
- ⬜ Volumen: el nombre del control de ALSA cambia según la salida (HDMI o 3.5 mm).

Si lo pruebas, abre un *issue* con tu placa, tu TV y qué funcionó.

## Límites honestos

- **Netflix y compañía en la Pi** van por el navegador con Widevine "L3": como mucho 720p, y Netflix
  puede dejar de aceptarlo cuando quiera. Para eso, mejor un stick certificado.
- **No hay "Seguías viendo" ni carátulas** todavía: en Android salen de las sesiones de reproducción;
  en Linux habría que leerlas por MPRIS o desde cada página.
- **Las apps web no son apps de TV:** YouTube TV está hecha para flechas, pero otras páginas piden mouse.
  El touchpad del panel manda flechas, no mueve un puntero: para esas páginas sirve un control *air mouse*.
