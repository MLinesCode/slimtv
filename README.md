<div align="center">

# SlimTV

**Revive tu Android TV de 1 GB de RAM.**
Limpieza reversible + un launcher de ~100 KB con efecto vidrio que corre a 60 fps en 1 GB de RAM,
y se controla desde el celular.

[English](README.en.md) · [Proceso completo](docs/PROCESO.md) · [Cómo se hizo con IA](docs/IA.md) · [Agregar tu modelo](CONTRIBUTING.md)

![Licencia MIT](https://img.shields.io/badge/licencia-MIT-blue)
![Android TV 8+](https://img.shields.io/badge/Android%20TV-8%2B-3ddc84)
![RAM ≤ 1 GB](https://img.shields.io/badge/RAM-%E2%89%A4%201%20GB-orange)
![Sin root](https://img.shields.io/badge/root-no%20necesario-lightgrey)

</div>

| Antes: launcher de fábrica | Después: SlimTV |
|---|---|
| ![Antes](docs/img/antes.png) | ![Después](docs/img/inicio.png) |

---

## El problema

Muchas Android TV económicas (Hisense, TCL, Onn, marcas genéricas…) salen de fábrica con
**1 GB de RAM o menos**. Con el launcher de Google, las recomendaciones, la publicidad y las apps que
se cargan solas al encender, quedan apenas ~250 MB libres. Por eso los menús se traban y las apps tardan en abrir.

SlimTV no instala una ROM ni necesita root. Usa **ADB por Wi-Fi** (la herramienta oficial de Android)
para hacer cuatro cosas, **todas reversibles**:

1. **Desactivar el bloatware:** apps de fábrica, demos, publicidad y telemetría. Se desactivan, no se borran.
2. **Bloquear el arranque en segundo plano:** que Netflix, HBO Max & co. no se carguen solas al encender.
   *En TVs de 1 GB, esto es lo que más RAM libera.*
3. **Reemplazar el launcher** por uno propio, ultraligero: reloj, accesos a Entradas/Wi-Fi/Ajustes,
   una barra de vidrio con tus apps ordenadas por uso, "Seguías viendo", mini reproductor de Spotify,
   un protector de pantalla con paisajes generados por código y **control remoto desde el iPhone**.
4. **Acelerar las animaciones** del sistema.

## Resultados (Hisense HiSmart 2K ATV4, 903 MB de RAM)

| | Antes | Con SlimTV |
|---|---|---|
| RAM disponible | ~265 MB | **~393 MB** (+48 %) |
| Memoria del launcher | 115 MB (+31 MB de servicios asociados) | **23 MB** |
| Tamaño del launcher | — | **105 KB** con el control remoto (61 KB en la v1.1, 29 KB en la v1.0) |
| Apps cargadas solas al encender | Netflix, HBO Max, Mercado Play… | **Ninguna** |

## El launcher

- **Arriba:** reloj, fecha y saludo. A la derecha, en una cápsula de vidrio: **Celular** (control remoto), **Entradas** (HDMI), **Wi-Fi** y **Ajustes**.
- **Barra de vidrio:** hasta 10 apps **ordenadas por uso reciente** (al principio, tus favoritas de `config.xml`).
  La seleccionada se agranda y la barra se tiñe con el color de su marca. Al final, **Todas las apps**.
- **Seguías viendo:** al seleccionar una app aparece una tarjeta con lo último que reprodujiste, el progreso
  y cuánto falta. Funciona con las apps que lo publican en su sesión de reproducción (probado: Crunchyroll,
  YouTube y Spotify; Netflix y Prime Video no lo comparten).
- **Mini reproductor:** si Spotify suena de fondo, una píldora con carátula, canción y ⏮ ⏯ ⏭.
- **OK sostenido sobre una app:** menú para abrir, **fijar al principio**, quitar de la barra, olvidar lo
  último visto, liberar memoria, ver su información o desinstalarla.
- **Protector de pantalla:** los paisajes a pantalla completa con reloj grande y, solo si hay algo útil,
  lo que suena, lo último que veías o un aviso de "Sin internet". Se mueve cada 90 s.
- **Fondos:** 6 paisajes dibujados por código con bruma atmosférica. No usa fotos: ~1 MB de RAM.
- **Ligero a propósito:** Java puro, sin AndroidX y **sin conectarse a internet** (solo escucha en tu red local para el control remoto; el aviso de versión nueva lo consulta el celular, no la TV). El vidrio no desenfoca en vivo
  (Android 11 no puede): recorta una copia de 160×90 del fondo, así que no cuesta nada por cuadro.

| Rendimiento navegando (Hisense 2K ATV4, `dumpsys gfxinfo`) | v1.0 | v1.1 |
|---|---|---|
| Tiempo típico por cuadro | 5 ms | **5 ms** |
| Cuadros con tirones | 1.4 % | **~3–5 %** |
| Memoria del launcher (PSS, medida igual en las dos) | ~54 MB | **~39–54 MB** |

![Todas las apps](docs/img/todas-las-apps.png)

## Control remoto desde el celular

La TV sirve una app web en tu red local: ábrela en el iPhone (o cualquier celular) y agrégala a la
pantalla de inicio. No hace falta la PC ni instalar nada de la App Store.

![Botón Celular en el inicio](docs/img/control-tv-boton.png)

1. En el inicio de la TV elige **Celular** (arriba a la derecha). Aparece un código QR y 6 números.
2. Apunta la cámara del iPhone al QR. Se abre el panel y queda vinculado.
   Sin cámara: entra a la dirección que muestra la TV (p. ej. `192.168.1.50:8765`) y escribe los números.
3. La primera vez, la TV pregunta **«¿Permitir la depuración?»**: marca **Permitir siempre** y acepta.
   Eso activa las flechas, OK, Atrás y el teclado (ver abajo).
4. En Safari: **Compartir → Agregar a inicio** para tenerlo como app.

¿Sin control físico? Mientras no haya ningún celular vinculado, la TV muestra el código sola al encender,
así que basta el botón de encendido. Atrás lo oculta hasta el siguiente reinicio. El aviso del paso 3 sí
necesita un control, un teclado USB o la app Google TV; sin él funcionan volumen, apps y ajustes, pero no las flechas.

**Si el router le cambia la IP a la TV**, el panel guardado deja de abrir. Lo más seguro es reservarle la IP en el
router (*reserva DHCP*). La TV también tiene un nombre que no cambia, tipo `slimtv-3f9a.local:8765`: está al final
de *Ajustes* en el panel, y al abrirlo desde ahí conserva la vinculación. Pruébalo antes de guardarlo: algunos
Wi-Fi, sobre todo con repetidores o malla, pierden los mensajes que necesita.

**Aviso de versión nueva:** si sale una versión, aparece un punto en *Ajustes* del panel, con el enlace para descargarla.
Lo pregunta el celular directamente a GitHub, como mucho una vez al día; GitHub ve la IP pública de tu casa y la
dirección local del panel, nada más de tu TV. Sin internet, el panel funciona igual.

| En la TV: código para vincular | En el iPhone, sin cámara |
|---|---|
| ![Código QR y 6 números en la TV](docs/img/control-tv-vincular.png) | <img src="docs/img/control-celular-vincular.png" alt="Pantalla para escribir el código en el iPhone" width="220"> |

*Capturas de ejemplo con una IP ficticia (`192.168.1.50`); en tu TV aparece la suya.*

![Panel en el iPhone: control, apps, escribir y ajustes](docs/img/control-celular.png)

Qué trae:

- **Touchpad:** desliza para moverte (un deslizamiento largo recorre la lista), toca para OK y mantén
  presionado para el menú de la app. Si prefieres, cambia a flechas clásicas.
- **Atrás, Inicio, Pausa, volumen** (con el nivel real de la TV) y **apagar**.
- **Ahora suena:** carátula, progreso y controles de lo que se reproduce (Spotify, YouTube, Crunchyroll…).
- **Escribir:** lo que tecleas en el iPhone aparece al instante en el buscador de la TV.
- **Apps:** abre cualquier app, Entradas o Ajustes; fija apps al principio de la barra, ordénalas u ocúltalas.
- **Ajustes:** tu nombre en el saludo, el nombre de la TV, liberar memoria y los celulares vinculados.

**Flechas y teclado.** Android no deja que una app normal pulse teclas dentro de otras apps. SlimTV se
conecta a la ADB de la propia TV (`127.0.0.1:5555`, la misma que usan los scripts) y arranca un proceso
chico que inyecta las teclas: tardan milisegundos. Requiere la depuración USB/por red activa. Si se
apaga (algunas TVs la apagan al reiniciar), el volumen, la música, abrir apps y los ajustes siguen
funcionando; solo se apagan las flechas y el teclado.

**Cuánto cuesta en rendimiento** (medido en la Hisense 2K ATV4, 903 MB de RAM):

| | Resultado |
|---|---|
| Memoria del launcher (PSS) | **24 MB** recién abierto, **~38 MB** tras usarlo (logos y carátulas en caché): dentro del rango de la v1.1 |
| Proceso de las flechas (inyector) | **~1–2 MB** reales: 10 MB de RSS, casi todo compartido con el sistema; solo 0.6 MB propios |
| CPU sin usar el control | **~0 %**: el launcher usó 0.02 s en 30 s y el inyector nada |
| CPU con el panel abierto en el iPhone | **~0.6 % de un núcleo** (consulta el estado una vez por segundo, solo mientras lo ves) |
| Fluidez navegando con el control | **5 ms** por cuadro (mediana), 99 % por debajo de 9 ms, **0.3 %** de cuadros con tirones |
| Respuesta de una tecla (ida y vuelta, firmada) | mediana **19 ms**, 95 % por debajo de 131 ms |
| Tamaño del APK | 61 KB → **105 KB** |

Por qué es tan barato: el servidor duerme hasta que alguien se conecta, el panel deja de consultar si
bloqueas el iPhone o cambias de app, el inyector se queda abierto (lanzar `input keyevent` costaría medio
segundo por tecla) y las cachés de logos y carátulas tienen tope (768 KB).

---

## Inicio rápido

### 1. Prepara la TV (una sola vez)
1. **Ajustes → Sistema → Acerca de** y pulsa **7 veces** sobre **Compilación** ("Ahora eres desarrollador").
2. **Ajustes → Sistema → Opciones de desarrollador** y activa **Depuración USB**.
3. Anota la **IP de la TV** (Ajustes → Red) y conecta la computadora al **mismo Wi-Fi**.

### 2. Elige cómo hacerlo

<details open>
<summary><b>Opción A · Con un agente de IA (la más fácil)</b></summary>

Así se creó este proyecto. Abre [Claude Code](https://claude.com/claude-code) (u otro agente con terminal)
dentro de esta carpeta y pega el contenido de **[PROMPT.md](PROMPT.md)**. El agente conecta la TV,
hace el diagnóstico, te propone qué desactivar, **te pregunta antes de cada cambio** e instala el launcher.

Más detalles en **[docs/IA.md](docs/IA.md)**.
</details>

<details>
<summary><b>Opción B · Manual con los scripts</b></summary>

Requiere [Platform-Tools (adb)](https://developer.android.com/tools/releases/platform-tools) y, para
compilar el launcher, el Android SDK más un JDK 11+. En Windows funcionan con PowerShell 5.1 o 7; en Mac/Linux, con [`pwsh`](https://learn.microsoft.com/powershell/scripting/install/installing-powershell).

```powershell
pwsh scripts/connect.ps1 -Ip 192.168.1.50     # acepta el aviso que sale en la TV
pwsh scripts/diagnose.ps1                     # qué consume RAM + respaldo del estado original
pwsh scripts/debloat.ps1 -List examples/hisense-2k-atv4/debloat.txt -DryRun   # revisa primero
pwsh scripts/debloat.ps1 -List examples/hisense-2k-atv4/debloat.txt
pwsh scripts/tweaks.ps1                       # animaciones al doble de velocidad
pwsh scripts/build.ps1 -Install               # compila e instala el launcher
pwsh scripts/restrict-background.ps1          # sin arranque en segundo plano
```

¿No hay lista para tu modelo? Copia la de Hisense, ajústala con lo que muestre `diagnose.ps1`
y prueba siempre con `-DryRun` antes de aplicar.
</details>

<details>
<summary><b>Opción C · Solo el launcher</b></summary>

Descarga `slimtv.apk` de [Releases](../../releases) e instálalo:

```powershell
pwsh scripts/install.ps1 -Apk ./slimtv.apk
```
</details>

### 3. ¿Algo no te gustó?

```powershell
pwsh scripts/restore.ps1
```

Reactiva todo, devuelve el segundo plano, restablece las animaciones y desinstala SlimTV.
Un **restablecimiento de fábrica** desde Ajustes también deshace todo.

---

## Personalizar el launcher

Edita [`launcher/res/values/config.xml`](launcher/res/values/config.xml) y recompila con `pwsh scripts/build.ps1 -Install`:

```xml
<string-array name="favorite_apps">   <!-- llenan la barra mientras no hay historial de uso -->
    <item>com.netflix.ninja</item>
    <item>com.google.android.youtube.tv</item>
    ...
</string-array>
<string-array name="music_apps">      <!-- las que controla el mini reproductor -->
    <item>com.spotify.tv.android</item>
</string-array>
<integer name="row_max">10</integer>
<integer name="grid_columns">6</integer>
<integer name="wallpaper_minutes">10</integer>
<integer name="screensaver_minutes">5</integer>
```

Fijar o quitar apps de la barra no requiere recompilar: mantén OK sobre la app.
Los colores de los paisajes están en `SCENES`, dentro de [`WallpaperView.java`](launcher/src/io/github/mlinescode/slimtv/WallpaperView.java).

## Scripts

| Script | Qué hace |
|---|---|
| `test.ps1` | Corre las pruebas automáticas en la computadora, sin TV |
| `connect.ps1` | Conecta por Wi-Fi y recuerda la TV. Con SlimTV ya instalado, `-Ip` es opcional: la busca en tu red |
| `diagnose.ps1` | Top de procesos por RAM, apps y launcher; respalda el estado original en `state/` |
| `debloat.ps1` | Desactiva los paquetes de una lista (con `-DryRun` para revisar) |
| `restrict-background.ps1` | Quita el permiso de segundo plano a las apps de usuario (menos las de música) |
| `tweaks.ps1` | Velocidad de las animaciones (`-Scale`, `-Reset`) |
| `build.ps1` | Compila el launcher **sin Gradle** → `dist/slimtv.apk` |
| `install.ps1` | Instala SlimTV, comprueba que abre y solo entonces desactiva el launcher de fábrica; da los permisos de uso y de sesiones y lo elige como protector de pantalla |
| `restore.ps1` | Deshace todo (incluido el protector de pantalla original) |

## Seguridad

- **Nada se desinstala:** se usa `pm disable-user`, que se revierte con `pm enable`.
- **Lista de protegidos:** los scripts se niegan a tocar Google Play Services, Play Store, SystemUI,
  Ajustes, el sintonizador, las entradas HDMI ni el control remoto, aunque estén en una lista
  (ver `$Protected` en [`scripts/common.ps1`](scripts/common.ps1)).
- **Todo queda registrado** en `state/<tv>/`, que es lo que `restore.ps1` usa para deshacer. Va por TV y no por IP,
  así que un cambio de IP no pierde el registro.
- **Si la IP cambia**, los scripts buscan la TV en tu red y comprueban que sea la misma antes de tocar nada.
- **Sin root, sin desbloquear el bootloader, sin tocar el firmware.**
- **Control remoto:**
  - Solo responde a dispositivos de tu red local y solo si se le habla por IP o por su nombre `.local` (bloquea el «DNS rebinding»).
  - Vincular exige estar frente a la TV: el código dura 3 minutos y acepta 5 intentos.
  - Al vincular, el celular recibe una llave de 256 bits. Desde ahí cada orden va firmada con HMAC-SHA256,
    con hora y un número único: la llave no vuelve a viajar por la red, y una orden capturada no se puede
    repetir ni modificar.
  - La API no ejecuta comandos de shell: solo teclas de una lista fija, texto, volumen, música y abrir apps.
  - Desde *Ajustes* del panel puedes ver y quitar celulares vinculados.
  - Límite honesto: el panel va por `http://` dentro de tu casa. Al vincular, la llave viaja una vez por
    tu Wi-Fi; quien ya estuviera espiando esa red en ese momento podría copiarla. Vincula en una red de
    confianza y quita los celulares que ya no uses.
- **Permisos del launcher, sin conectarse a internet:** uso de apps (para ordenar la barra) y sesiones de reproducción
  (para "Seguías viendo" y el mini reproductor). Android exige registrarlo como "lector de notificaciones"
  para ver las sesiones, pero SlimTV no lee ninguna notificación. Corre dentro del mismo proceso del launcher.

## Compatibilidad

Android TV / Google TV **8.0 o superior**. No aplica a Samsung (Tizen), LG (webOS) ni Fire TV.

| Modelo | Android | RAM | Estado |
|---|---|---|---|
| Hisense HiSmart 2K ATV4 | 11 | 903 MB | ✅ Probado · [detalles](examples/hisense-2k-atv4/) |
| ¿El tuyo? | | | [¡Agrégalo!](CONTRIBUTING.md) |

## Hecho con IA

SlimTV se diseñó, programó y probó **en una sola conversación con [Claude Code](https://claude.com/claude-code)**
(Anthropic), con el agente conectado a la TV real por ADB. La IA investigó, hizo el diagnóstico,
escribió el launcher y los scripts, y midió los resultados. El humano tomó las decisiones: qué apps usa,
qué desactivar y cuándo aplicar cada cambio. El proceso completo está en
**[docs/IA.md](docs/IA.md)** y el prompt para repetirlo en tu TV está en **[PROMPT.md](PROMPT.md)**.

## Créditos

- Inspirado en [tv-home](https://github.com/mihirgupta0900/tv-home) de Mihir Gupta (MIT), que hace lo mismo
  para TVs de 2 GB. SlimTV es una implementación propia, enfocada en equipos de ≤1 GB.
- Íconos: [Material Icons](https://fonts.google.com/icons) de Google (Apache 2.0).

## Licencia y aviso

[MIT](LICENSE) © 2026 Miguel Garcia.

SlimTV no tiene relación con Hisense, Google ni ningún fabricante. Modificar tu TV es **bajo tu propio
riesgo**: aunque todo es reversible, revisa siempre con `-DryRun` antes de aplicar una lista.
