# ESP-IDF Mobile

Banco de trabajo para proyectos ESP-IDF en Android: edición, configuración, compilación, flasheo y monitor serie desde el mismo dispositivo.

## Funciones

- Editor de código y gestión de proyectos, con importación de ZIP.
- Plantillas: LED Blink, Wi-Fi Station, BLE GATT Server, FreeRTOS Queue y Minimal Component.
- Editor de `sdkconfig` y de la tabla de particiones.
- Flasheo por USB OTG mediante el protocolo de la ROM del ESP32.
- Monitor serie.

## Hardware

- **Chips contemplados en la app:** ESP32, ESP32-S2, ESP32-S3, ESP32-C3, ESP32-C6 y ESP32-H2.
- **Conexión:** USB nativo de Espressif y puentes CP210x, CH34x/CH9102 y FTDI.

La compilación en el dispositivo la realiza [Motor IDF](https://github.com/SHARKxXx369/Motor-IDF), que por ahora solo incluye las herramientas de ESP32-S3. Las pruebas en hardware se han hecho con ESP32-S3.

## Instalación

Requiere Android 10 o posterior en un equipo ARM64. Los APK se publican en la [página de descargas de Motor IDF](https://github.com/SHARKxXx369/Motor-IDF/releases/tag/fase1). La opción recomendada es `esp-idf-mobile.apk`, que reúne editor y motor. Se genera desde la rama `unificada` con el workflow `unica.yml` de Motor IDF; un APK compilado solo desde este repositorio no incluye el motor.

## Compilar desde el código

Se necesita JDK 21 y el SDK de Android (API 37). La llave de depuración no está en el repositorio y hay que generarla. El CI usa Gradle 9.3.1:

```sh
keytool -genkeypair -keystore debug.keystore -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -dname CN=debug
gradle :app:testDebugUnitTest
gradle :app:assembleDebug
```

## Estructura

| Ruta (en `app/src/main/java/com/example/`) | Contenido |
|---|---|
| `engine/` | Motor integrado: instalación del entorno y servicio de compilación |
| `ui/` | Pantallas y componentes en Jetpack Compose |
| `domain/` | Chips, plantillas y analizadores de `sdkconfig` y particiones |
| `data/` | Persistencia y cliente del servidor de compilación |
| `hardware/` | Controladores USB serie y flasheo |

## Third-party code

- [sora-editor](https://github.com/Rosemoe/sora-editor) 0.24.7 — code editor, LGPL-2.1. Unmodified, from Maven Central.
