# VI Notifier

**Descargar:** [`releases/`](releases) (la versión más nueva). Después se actualiza sola.

App de Android (8.0+) para seguir el avance de los ports y emuladores de GTA VI en PC y recibir notificaciones cuando algo cambia. Lee los datos públicos de [PortWatch VI](https://github.com/4lwayz/portwatch-vi) (`data/tracker.json`), que se actualizan cada 3 horas.

No descarga ni enlaza archivos del juego, ejecutables ni claves.

## Qué muestra

- **Avance:** el proyecto más avanzado con su porcentaje, la gráfica del líder por día, el estado del ejecutable, la clasificación completa (con ▲▼ desde la última vez), los proyectos en observación y los repos nuevos detectados en GitHub.
- **Detalle de cada proyecto:** hitos, historia, gráficos, rendimiento, estabilidad, lo que funciona y lo que falta.
- **Noticias** y **Registro** de cambios de PortWatch (en inglés, como se publican).
- **Avisos:** qué notificaciones quieres y cada cuánto revisar.

## Notificaciones

Funcionan con la app cerrada (WorkManager; mínimo cada 15 min, 30 por defecto):

| Aviso | Cuándo |
|---|---|
| 🚨 Versión estable | Un port/emulador es jugable, casi no crashea (estabilidad ≥ 0.8) y va a 30 FPS o más, o llega a "Completo" |
| 🔎 Proyecto nuevo en GitHub | El explorador de PortWatch detecta un repo nuevo |
| 🏆 Nuevo líder | Otro proyecto pasa al #1 |
| 🎮 Hitos | Arranca el exe, primer fotograma, menú, dentro del mundo, jugable, completo |
| 📈 Cambio de porcentaje | Sube o baja al menos lo que elijas (1 punto por defecto) |
| 📰 Noticias, ⏱️ Ejecutable, ⚠️ DMCA | Artículos nuevos, cambios del exe, retiros nuevos |
| 🕑 Registro detallado | Cada entrada nueva del registro (apagado por defecto) |

Si llegan más de 4 a la vez se agrupan en una.

### Burbuja flotante (estilo Messenger)

Desde la 0.2 los avisos salen como una burbuja redonda flotante, como los *chat heads* clásicos de Facebook Messenger: con contador rojo y un globo con la vista previa durante 5 s. Se puede arrastrar y se pega al borde. Si la tocas, se abre la app; si la sueltas en la ✕ de abajo, se cierra. Necesita el permiso "Mostrar sobre otras apps" (en *Avisos → Dar permiso de burbujas*). En *Avisos* también eliges si quieres la notificación normal en la barra; sin permiso de burbuja, siempre se usa la barra. La puntuación usa la misma escala que el sitio de PortWatch.

## Actualizador

La app revisa `update.json` (en la raíz del repo) al abrirse y cada 6 h en segundo plano:

- Si solo cambió la interfaz (`ui.version` mayor), baja solo `index.html` y se recarga, sin reinstalar.
- Si hay APK nuevo (`versionCode` mayor), lo baja de Releases y lo instala. La primera vez Android pide permiso para "instalar apps"; en Android 12+ las siguientes se instalan sin preguntar.
- Al abrir la versión nueva muestra "Qué cambió" con la lista de `changes`.

Para publicar una versión: sube `versionCode`/`versionName` (y `UI_VERSION` si cambió la interfaz) en `app/build.gradle`, añade la entrada en `update.json` y sube el APK firmado a `releases/<versión>.apk` (o a Releases, cambiando el enlace `apk`). El APK debe ir firmado con la misma llave; si no, Android no deja instalarlo encima.

## Traductor

Las noticias, los detalles de cada proyecto, el registro y los avisos se traducen al español automáticamente (Google Translate, sin clave), y lo traducido se guarda en el teléfono. La burbuja 🌐 deja elegir otro idioma o ver el original en inglés.

## Compilar

Cada push a `main` compila el APK con GitHub Actions y lo publica en **Releases** como `<versión>.apk`. Para subir de versión, cambia `versionCode` y `versionName` en `app/build.gradle`.

Firma: añade en *Settings → Secrets → Actions* `KEYSTORE_B64` (tu `.jks` en base64), `SIGN_STORE_PASSWORD`, `SIGN_KEY_ALIAS` y `SIGN_KEY_PASSWORD`. Sin ellos el APK se firma con una llave de depuración y **no se publica en Releases** (queda solo como artefacto de la ejecución), para que el actualizador no baje algo que no se puede instalar.

En local: JDK 17+, Android SDK 35 y Gradle 8.14 → `gradle assembleRelease`.

## Aviso

Proyecto de fans, no oficial. No está afiliado a Rockstar Games, Take-Two, Microsoft ni a PortWatch VI. Las puntuaciones son estimaciones editoriales de PortWatch.
