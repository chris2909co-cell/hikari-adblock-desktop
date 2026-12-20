# Hikari AdBlock Desktop (Windows · macOS · Linux)

Versión para laptop / escritorio de **Hikari AdBlock**, construida con **Kotlin + Compose Multiplatform Desktop** (el mismo stack que la app de Android) y un motor DNS nativo en Kotlin sin dependencias externas.

---

## Características

* **Servidor DNS Local (UDP + TCP)** con soporte para **DoH (DNS-over-HTTPS)**, **DoT (DNS-over-TLS)** y **UDP plano** con caché en memoria y servidor de respaldo automático.
* **Catálogo completo de listas de Hikari AdBlock**: sincroniza `filter_lists.json` (`StevenBlack`, `AdGuard DNS`, `Hagezi`, `OISD`, `URLHaus`, etc.) y soporta listas personalizadas en formato **Hosts**, **Adblock (`||domain^`)** y dominios planos. Incluye lista base integrada para funcionar incluso sin conexión.
* **Bloqueo de anuncios de YouTube** (`Block YouTube Ads`), **SafeSearch** (Google, Bing, DuckDuckGo) y **Modo Restringido de YouTube** sin reiniciar.
* **Reglas de dominio al instante**: Lista negra, Lista blanca y Reglas Adblock (`||ads.ejemplo.com^`, `@@||permitido.com^`, comodines `*.tracker.net`).
* **Integración multiplataforma (Windows, macOS, Linux)**:
  * **Modo DNS Local**: configura el DNS del sistema a `127.0.0.1` y lo restaura automáticamente al detener o cerrar la app.
  * **Modo Archivo `hosts`**: escribe/limpia un bloque administrado (`# BEGIN HIKARI ADBLOCK` .. `# END HIKARI ADBLOCK`) sin necesidad de servidor en segundo plano.
* **Registro en vivo + Comprobador de dominios** con botones de un clic para permitir/bloquear cualquier dominio.
* **Estadísticas y gráficas** (consultas totales, bloqueadas, amenazas, tasa de bloqueo, actividad por hora y top dominios bloqueados).
* **Bandeja del sistema (System Tray)**, perfiles de protección (`Default`, `Strict`, `Family`, `Gaming`), tema oscuro/claro con 7 colores de acento, **Español / English**, y respaldo/restauración JSON.

---

## Requisitos

* **JDK 21** (OpenJDK / Temurin)

---

## Cómo ejecutar en tu laptop

```bash
# Desde la raíz del repositorio hikari-adblock:
./gradlew :desktop:run
```

> **Nota sobre permisos para puerto 53 / DNS del sistema:**
> * Para escuchar en el puerto `53` y configurar automáticamente el DNS del sistema o editar el archivo `hosts`, ejecuta la app con permisos de **Administrador** (Windows) o `sudo` (macOS / Linux).
> * Si la abres como usuario estándar sin permisos elevados, Hikari inicia automáticamente en el puerto `15353` y te muestra el comando listo para copiar en la pestaña **DNS y Sistema**.

---

## Empaquetar instaladores nativos

```bash
# Windows (.msi / .exe) — ejecutar en Windows
./gradlew :desktop:packageMsi

# macOS (.dmg) — ejecutar en macOS
./gradlew :desktop:packageDmg

# Linux (.deb / .AppImage) — ejecutar en Linux
./gradlew :desktop:packageDeb
./gradlew :desktop:packageAppImage

# JAR ejecutable portable (Uber JAR para el SO actual)
./gradlew :desktop:packageUberJarForCurrentOS
java -jar desktop/build/compose/jars/Hikari\ AdBlock-*.jar
```

También se incluye el workflow [`.github/workflows/desktop.yml`](../.github/workflows/desktop.yml) para compilar y generar instaladores nativos de Windows, macOS y Linux automáticamente en GitHub Actions.

---

## Pruebas unitarias

```bash
./gradlew :desktop:test
```
