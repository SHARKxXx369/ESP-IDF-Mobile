# ESP-IDF Mobile: Fase 2, "Build & Run"

Contexto: el ciclo exportar ZIP → compilar en Termux/Debian → importar carpeta → flashear → monitor ya funciona en hardware real (ESP32-S3 SuperMini, 4 MB, ESP-IDF 6.1). Objetivo: que todo eso sea UN botón. El servidor de compilación YA existe y está probado; NO lo escribas, NO simules respuestas y NO inventes endpoints. Implementa solo el lado Android contra el contrato de abajo.

Reglas: no rompas flasheo, MD5, monitor ni la regla de no resetear la placa al conectarla. No subas la versión de Room sin migración. Si algo no se puede hacer, dilo en vez de fingirlo.

## 1. Contrato del servidor

Base: `http://127.0.0.1:8765`. Todo requiere `Authorization: Bearer <token>` salvo `/pair` y `/health` sin token. Los errores HTTP devuelven `{"error":"mensaje"}`: muestra ese mensaje. Envía siempre `Content-Length` (no chunked) y nunca la cabecera `Origin`.

- `GET /health` sin token → `{service:"idf-build-server", server_version, paired:false}`. Con token agrega `paired:true, idf_version, targets:[...], busy, current_job, jobs`. 401 = token inválido.
- `POST /pair` con JSON `{"code":"123456"}` → `{"token":"..."}`. 403 = código incorrecto; 410 = vencido.
- `POST /build?project=NOMBRE&target=esp32s3[&clean=1]`, cuerpo = ZIP del proyecto → 202 `{"job_id"}`. NOMBRE: `[A-Za-z0-9_][A-Za-z0-9_-]{0,63}`. Envía siempre TODOS los archivos: el servidor detecta cambios y compila incremental.
- `GET /build/{id}?offset=N` → `{status:"queued|running|success|failed", cancelled, log, next_offset, log_complete, progress:{done,total}|null, errors:[...], warnings:[...], size:{app_bytes,partition_bytes}|null, hint:string|null, elapsed_s}`. Cada problema: `{file|null, line|null, column|null, severity, message}`. `offset` son bytes: usa siempre `next_offset`, no la longitud del texto. Termina cuando `log_complete` sea true.
- `GET /build/{id}/artifacts` → ZIP con `flasher_args.json` y los binarios en sus rutas relativas.
- `POST /build/{id}/cancel` → cancela. Espera el estado final por polling.
- `POST /decode` con `{"project","addresses":["0x4200abcd"]}` → `{"frames":[{address,function,file|null,line|null}]}`.

`file` es relativo al proyecto (`main/main.c`) o absoluto si pertenece a ESP-IDF; en ese caso no es navegable. Los trabajos viven en memoria: un 404 en `/build/{id}` significa que el servidor se reinició.

## 2. Red en Android

- Agrega el permiso `INTERNET` y un `network_security_config` que permita cleartext SOLO para `127.0.0.1`.
- Cliente `BuildServerClient` con `HttpURLConnection` (con `Proxy.NO_PROXY`) y Moshi, en `Dispatchers.IO`. Sin dependencias nuevas.
- Guarda el token en almacenamiento privado y exclúyelo de las reglas de backup. No lo escribas en logs.

## 3. Botón "Build & Run"

Visible en Projects (proyecto activo) y Editor, con un menú: **Build & Run**, **Solo compilar**, **Compilar desde cero** (`clean=1`).

1. Guarda el borrador pendiente.
2. Comprueba `/health` y que el chip del proyecto esté en `targets`.
3. Crea el ZIP en memoria (reutiliza la lógica de `ProjectZipManager`) y envíalo.
4. Sondea cada 400 ms y muestra progreso real con `progress`, tiempo y log.
5. Si falla, abre el panel de problemas.
6. Si termina bien, extrae los artefactos en almacenamiento privado (valida rutas contra zip-slip) y cárgalos en el Flasher con el mismo parser de `flasher_args.json`.
7. Si hay una placa conectada y con permiso, detecta el chip. Si no coincide con el proyecto, detente y avisa.
8. Flashea, verifica MD5, reinicia y abre Monitor.
9. Sin placa: "Compilado. Conecta tu placa para flashear", con un botón. NO flashees solo al conectarla.

Modela el flujo como máquina de estados sellada en el ViewModel (Idle, Saving, Uploading, Building, Downloading, Probing, Flashing, Verifying, Done, Failed, Cancelled), con un solo flujo activo. Cancelar debe funcionar mientras compila; durante el flasheo, pide confirmación. Si se rota la pantalla, el flujo continúa. Si la app pasa a segundo plano, reanuda el sondeo al volver.

## 4. Panel de compilación

- Pestañas **Problemas** y **Log**. Tocar un problema abre el archivo en su línea y columna. Marca esas líneas en el editor.
- Muestra `hint` de forma destacada cuando exista.
- Al terminar: tamaño de la app y porcentaje usado de la partición.
- Log con autoscroll que se pausa al desplazarse, botón copiar y límite de líneas en memoria.

## 5. Asistente de primer uso y estado del servidor

- Indicador siempre visible: Conectado (con versión de IDF), Compilando, Sin emparejar, Apagado.
- Si está apagado: botón que copia `idf-server` al portapapeles y abre Termux (`com.termux`; declara `<queries>`), con la indicación de pegar y pulsar Enter. Reintenta `/health` cada 2 s mientras esa pantalla esté visible.
- Si no está emparejado: campo de 6 dígitos para el código que muestra el servidor.
- Asistente con pasos verificables: Termux instalado → servidor respondiendo → emparejado → placa detectada. Marca en verde solo lo comprobado de verdad.
- Incluye una guía breve para el error `signal 9`: Opciones de desarrollador → Desactivar restricciones de procesos secundarios; batería de Termux sin restricciones.

## 6. Monitor

- Al ver una línea `Backtrace: 0xPC:0xSP ...`, extrae los PC (la parte antes de `:`), llama a `/decode` y muestra debajo función y `archivo:línea` tocable. Solo si el firmware salió de Build & Run.
- Descarta los bytes no imprimibles sueltos que aparecen antes de `ESP-ROM:` al reiniciar.

## 7. Correcciones pendientes de la versión anterior

1. `EspFlasherEngine.probeChip` llama a `applyTargetOffsets(target)` y devuelve el offset de la app a 0x10000. No debe tocar offsets que vengan de una carpeta o compilación importada.
2. La migración de sdkconfig omite proyectos que ya tienen `sdkconfig.defaults` con el formato viejo `CONFIG_ESPTOOLPY_FLASHSIZE="4MB"`. Migra también ese caso.
3. Cuando existen `sdkconfig` y `sdkconfig.defaults`, la migración borra `sdkconfig`. Renómbralo a `sdkconfig.old`. Ejecuta la migración también tras importar un ZIP.
4. `BuildFolderImporter` identifica la app por offset 0x10000. Usa el objeto `app` de `flasher_args.json` (`app.offset`, `app.file`) y la etiqueta "Application".

## 8. Verificación

- Pruebas unitarias con un servidor HTTP falso local: emparejar, 401, éxito, errores, cancelación, 404 por reinicio, log en varios trozos con UTF-8 y ZIP con ruta maliciosa.
- Pruebas para las 4 correcciones.
- Al terminar, entrega: archivos cambiados, pruebas ejecutadas con su resultado real y lo que NO pudiste probar. Sube el resultado a GitHub.
