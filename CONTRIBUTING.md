# Contribuir a Hikari AdBlock Desktop

¡Gracias por tu interés en mejorar **Hikari AdBlock Desktop**!

## Cómo empezar

1. Haz un fork del repositorio y clónalo localmente.
2. Asegúrate de tener **JDK 21** instalado.
3. Ejecuta las pruebas del módulo de escritorio antes y después de tus cambios:
   ```bash
   ./gradlew :desktop:test
   ```
4. Prueba la aplicación en vivo:
   ```bash
   ./gradlew :desktop:run
   ```

## Reglas para Pull Requests

* Mantén los cambios enfocados en el módulo `:desktop` salvo que se indique lo contrario.
* Añade pruebas unitarias en `desktop/src/test/kotlin/` para cualquier corrección en el motor DNS, proxy HTTP/HTTPS o parser de listas.
* Asegúrate de que `./gradlew :desktop:test` pase al 100% antes de abrir tu PR.
* Mantén la interfaz y mensajes en español claro (y actualiza `Strings.kt` si agregas nuevos textos).

## Reportar Errores o Sugerencias

Usa las plantillas en la pestaña **Issues** indicando tu sistema operativo, navegador utilizado y pasos para reproducir el problema.
