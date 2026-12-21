# Política de Seguridad — Hikari AdBlock Desktop

## Modelo de Seguridad y Privacidad

* **Sin certificados raíz (CA) ni MITM HTTPS:** Hikari AdBlock Desktop **nunca** instala certificados raíz en tu sistema ni descifra tu tráfico HTTPS. En modo Proxy Local únicamente inspecciona el nombre del dominio solicitado (`CONNECT host:443`) y transfiere el tráfico cifrado TLS directamente sin alterarlo.
* **Sin privilegios elevados por defecto:** El modo Proxy Local de Usuario funciona sin permisos de Administrador en Windows ni `root` en macOS/Linux, y solo escucha en la interfaz de loopback (`127.0.0.1`), nunca expuesto a la red local o a Internet.
* **Validación de listas remotas:** Las descargas de listas de filtros validan estrictamente el esquema `http`/`https`, imponen un límite máximo de tamaño (25 MB) y escriben archivos de caché de forma atómica.
* **Restauración limpia al cerrar:** Al desactivar la protección o cerrar la aplicación (incluso mediante señal de cierre del sistema), Hikari restaura automáticamente la configuración de red del usuario.

## Versiones Soportadas

| Versión | Soporte de seguridad |
| ------- | -------------------- |
| `1.1.x` | ✅ Soportada         |
| `1.0.x` | ❌ Actualizar a `1.1.x` |

## Reportar una Vulnerabilidad

Si encuentras un problema de seguridad (por ejemplo, manejo indebido de paquetes DNS, bypass del proxy, fugas de tráfico o fallo al restaurar la red):

1. **No** abras un Issue público con detalles explotables si afecta a otros usuarios.
2. Usa **GitHub Security Advisories** en la pestaña *Security* de este repositorio (`chris2909co-cell/hikari-adblock-desktop`) o abre un reporte privado describiendo:
   * Sistema operativo y versión (Windows 10/11, macOS, Linux).
   * Versión de Hikari AdBlock Desktop.
   * Pasos para reproducir el problema y resultado esperado.
