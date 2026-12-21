<div align="center">
  <h1>🌞 Hikari AdBlock Desktop</h1>
  <p><strong>Bloqueador de anuncios, rastreadores y malware libre y de código abierto para Windows, macOS y Linux.</strong></p>
  <p>Construido con <strong>Kotlin + Compose Multiplatform Desktop</strong> — funciona sin permisos de Administrador ni root y sin instalar certificados raíz.</p>
  <br>
  <a href="https://github.com/chris2909co-cell/hikari-adblock-desktop/releases/latest">
    <img src="https://img.shields.io/github/v/release/chris2909co-cell/hikari-adblock-desktop?label=Descarga&color=4ADE80&style=for-the-badge">
  </a>
  <a href="https://github.com/chris2909co-cell/hikari-adblock-desktop/actions/workflows/desktop.yml">
    <img src="https://img.shields.io/github/actions/workflow/status/chris2909co-cell/hikari-adblock-desktop/desktop.yml?label=CI%20Desktop&style=for-the-badge">
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/badge/Licencia-GPL--3.0-blue?style=for-the-badge">
  </a>
</div>

---

## 📥 Descargas (Instaladores nativos sin Java)

Descarga el instalador para tu sistema operativo desde la página de **[Releases](https://github.com/chris2909co-cell/hikari-adblock-desktop/releases/latest)**:

| Sistema Operativo | Archivo recomendado | Notas |
|---|---|---|
| **Windows (x64)** | `Hikari.AdBlock-x.x.x.msi` | Instalador nativo con runtime incluido (no requiere Java). **Sin permisos de Administrador** en modo Proxy Local. |
| **macOS (Apple Silicon / Intel)** | `Hikari.AdBlock-x.x.x.dmg` | Instalador nativo `.dmg`. Activa proxy de usuario automáticamente vía `networksetup`. |
| **Linux (Ubuntu / Debian)** | `hikari-adblock_x.x.x_amd64.deb` | Paquete `.deb` nativo. Activa proxy de usuario automáticamente en GNOME (`gsettings`). |
| **Universal (Portable)** | `Hikari-AdBlock-Desktop-x.x.x-universal.zip` | Incluye ejecutables e instaladores para Windows, macOS y Linux (requiere Java 21). |

---

## 🚀 Cómo activar Hikari AdBlock en Windows (Sin Administrador)

1. **Instala y abre Hikari AdBlock** normalmente (no necesitas *Ejecutar como administrador*, ni root, ni modificar archivos del sistema).
2. En **Inicio**, haz clic en el **botón de encendido**. Hikari inicia un filtro local en `127.0.0.1:18080` y configura el proxy únicamente para tu usuario de Windows (`HKCU\...\Internet Settings`).
3. Navega con normalidad en **Microsoft Edge, Google Chrome, Brave u Opera** — verás los dominios bloqueados en tiempo real en **Registro** y **Estadísticas**.
   * *Mozilla Firefox:* entra una vez a **Ajustes → General → Configuración de red → Configuración** y marca **«Usar la configuración de proxy del sistema»**.
4. Al apagar el botón o salir de Hikari, tu conexión normal se restaura automáticamente.

---

## 🔒 Arquitectura y alcance de la protección

Hikari AdBlock Desktop ofrece **dos modos transparentes** para adaptarse a tus necesidades:

| Característica | Proxy Local de Usuario (Por defecto) | DNS Local Avanzado (Opcional) |
|---|---|---|
| **¿Requiere Administrador / root?** | ❌ No (funciona como usuario estándar) | ✅ Sí (para puerto 53 / DNS de red) |
| **¿Instala certificados raíz (CA) / descifra HTTPS?** | ❌ **Nunca** (solo inspecciona el dominio en `CONNECT`, el cifrado TLS pasa intacto) | ❌ Nunca |
| **Alcance** | Todos los navegadores y apps que respetan el proxy del usuario (Windows `HKCU`, macOS `networksetup`, Linux GNOME `gsettings`) | Bloqueo global a nivel de red para todas las apps y procesos del sistema |
| **Protocolos DNS cifrados (DoH / DoT)** | Usa resolución directa del sistema | ✅ DoH (RFC 8484), DoT (RFC 7858) y respaldo automático |

---

## ✨ Características principales

* **Bloqueo en vivo HTTP/HTTPS y DNS** sin instalar certificados CA ni romper conexiones bancarias/TLS.
* **Listas de filtros integradas y personalizables**: sincroniza el catálogo de Hikari (`StevenBlack`, `AdGuard DNS`, `Hagezi`, `OISD`, `URLHaus`, `Phishing Army`), soporta listas personalizadas en formato **Hosts**, **Adblock (`||domain^`)** y dominios planos, con límite de seguridad de tamaño (25 MB) y escritura atómica.
* **Bloqueo de anuncios de YouTube**, **SafeSearch** (Google, Bing, DuckDuckGo) y **Modo Restringido de YouTube** al instante sin reiniciar.
* **Reglas de dominio instantáneas**: Lista negra, Lista blanca y Reglas Adblock (`||ads.ejemplo.com^`, `@@||permitido.com^`, comodines `*.tracker.net`).
* **Registro en vivo + Comprobador de dominios** con botones de un clic para permitir o bloquear cualquier dominio.
* **Estadísticas y gráficas** (conexiones analizadas, bloqueadas, amenazas, tasa de bloqueo, actividad por hora y top dominios).
* **Bandeja del sistema (System Tray)**, perfiles (`Equilibrado`, `Estricto`, `Familiar`, `Juegos`), tema oscuro/claro con 7 colores de acento, **100% en Español** (con opción en Inglés) y respaldo/restauración JSON.

---

## 🛠️ Compilar desde el código fuente

Requiere **JDK 21**:

```bash
git clone https://github.com/chris2909co-cell/hikari-adblock-desktop.git
cd hikari-adblock-desktop

# Ejecutar la app de escritorio
./gradlew :desktop:run

# Ejecutar pruebas unitarias y de seguridad
./gradlew :desktop:test

# Empaquetar instalador nativo para tu SO actual
./gradlew :desktop:packageMsi       # Windows
./gradlew :desktop:packageDmg       # macOS
./gradlew :desktop:packageDeb       # Linux
./gradlew :desktop:packageUniversalZip
```

> Nota: El repositorio conserva el módulo Android original en `:app` únicamente como referencia upstream; las compilaciones automáticas de CI y Releases en este repositorio corresponden al módulo de escritorio [`:desktop`](desktop/README.md).

---

## 🛡️ Seguridad y Contribuciones

* Política de seguridad y reporte de vulnerabilidades: ver [SECURITY.md](SECURITY.md).
* Guía para contribuir y reportar errores: ver [CONTRIBUTING.md](CONTRIBUTING.md).

## 📄 Licencia y Créditos

Licencia **GPL-3.0** — ver [LICENSE](LICENSE).

* Versión de escritorio basada en el proyecto open-source de Android [codegeasse1/hikari-adblock](https://github.com/codegeasse1/hikari-adblock) (GPL-3.0).
* Catálogo de listas de filtros: [blockads-default-filter](https://github.com/pass-with-high-score/blockads-default-filter).
