# ESP-IDF Mobile

App Android (Kotlin, Compose) para programar ESP32-S3 con ESP-IDF sin computadora: editar,
compilar, flashear y monitor. Responde en español.

## Repositorios (GitHub, SHARKxXx369)

- `ESP-IDF-Mobile` (este): la app. Rama de trabajo `unificada`, sobre `mejoras-7.4`
  (PRs #1 y #2).
- `Motor-IDF` (antes `idf-entorno`): motor (proot + Debian + ESP-IDF 6.1.1, servidor en
  `127.0.0.1:8765`) y workflows. `unica.yml` arma y publica `esp-idf-mobile.apk` en el
  release `fase1`. Los valores `targetSdk` y `minSdk` del APK los cambia ese workflow.

## Reglas

- `main` es de Gemini AI Studio: no la toques, no hagas merge ni abras PR hacia ella.
- Claude (chat) también sube código. Trabaja en una rama nueva desde `unificada` y avisa
  antes de integrar.
- Optimiza para 16:10, 16:9, 4:3, 21:9, 10:9 y 19.5:9 (ver `ScreenRatiosTest`).
- La firma la pone la CI. No busques ni copies la llave.
- Un APK compilado en local tiene otra firma: no desinstales la app de un equipo sin
  preguntar, porque se borran el entorno y los proyectos.

## Estado: 7.6.4

La 7.6.4 está publicada en `fase1`. Probado en Galaxy S25 Ultra con la 7.6.3: instala el entorno, compila, flashea por UART (CP2102) y USB
nativo, monitor.

## Pruebas pendientes en dispositivo

Con adb inalámbrico (el puerto USB lo ocupa la placa) y el APK del release. Primero
reportar (pasos, capturas, corrección propuesta, logcat de cada fallo); no cambiar código
sin aprobación.

1. Tab S10 Plus: todas las pantallas en vertical, horizontal y pantalla dividida.
2. Editor con teclado abierto, en tablet y S25.
3. Desconectar la placa a media grabación: debe marcar error y recuperarse al reflashear.
4. Apagar el motor durante la descarga y volver a encender: debe reanudar. Solo en un
   equipo sin el entorno instalado.
5. Importar ZIP raros (rutas con `..`, archivos grandes o binarios).
