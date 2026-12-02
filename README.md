# Paneles del metro en vivo (Valencia)

App Android que reproduce los **paneles de próximas salidas** de Metrovalencia,
con los mismos datos que alimentan los carteles de las estaciones.

- Nombre en Google Play: **Paneles del metro en vivo (Valencia)**
- Nombre en el móvil (lanzador): **Paneles en vivo**
- Paquete: `com.panelesdelmetro.valencia`

## Cómo está hecha (y por qué no hay servidor)

Es una app **nativa** que reutiliza la interfaz web ya existente y sustituye el
backend por código dentro del propio APK:

- `MainActivity.kt` — un `WebView` que carga `index.html` desde los assets y
  **intercepta** `/api/objetos` y `/api/paneles`, sirviéndolos desde Kotlin.
- `Fgv.kt` — cliente HTTP nativo (OkHttp) contra la web de Metrovalencia: lee el
  `auth_token`, hace el POST del formulario y parsea el HTML.
- `Topologia.kt` — deduce el andén de cada tren (corredor + dirección) y arma los
  paneles. Port literal del backend Python que ya funcionaba.
- `Api.kt` — construye el mismo JSON que servía el backend, para no tocar el HTML.
- `Datos.kt` — carga líneas, estaciones y coordenadas desde `assets/data/`.

Ventaja frente a un TWA: **no necesita una URL pública** (nada de dominio,
Let's Encrypt ni `assetlinks.json`), y no hay CORS porque el HTTP es nativo.
Lo único que sigue igual es que los datos salen de la web de FGV: si FGV cambia
su web, hay que actualizar la app y publicar una versión nueva.

## Compilar el AAB

Aquí **no se compila Android** (sin JDK ni memoria): el `.aab` sale de
**GitHub Actions** (`.github/workflows/android.yml`).

- AGP 8.9.1 + Gradle 8.11.1 + JDK 17 (mínimos para `compileSdk 36`).
- `targetSdk = 36` (obligatorio para apps nuevas desde el 31-ago-2026).
- Se firma con una **upload key** (PKCS12) que llega por secretos de GitHub:
  `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
  Sin ellos compila, pero el AAB sale **sin firmar** y Play no lo acepta.

## Ficha y pasos de publicación

Ver la skill del taller: `references/play-store.md` (cuenta, verificación de
identidad, ficha, prueba cerrada de 12 testers / 14 días, producción).

## El icono

`iconos/icono.html` es la fuente de verdad (se captura en el navegador; no hay
rasterizador en la máquina). `iconos/out/` guarda las capturas y de ahí salen
los PNG de `res/mipmap-*`. Sin marca de FGV: flecha LED ámbar propia.
