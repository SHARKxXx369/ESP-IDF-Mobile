package com.example.engine

import java.io.IOException
import kotlin.concurrent.thread
import java.util.concurrent.TimeUnit
import com.example.R
import android.content.Context
import android.os.Build
import android.os.StatFs
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Properties

/**
 * Motor de compilación integrado (antes la app IDF Motor). Los binarios y el manifiesto del entorno
 * los añade el CI de idf-entorno; una compilación sin ellos se comporta como antes.
 */
/** Estado y operaciones del motor: instalar el entorno y ejecutar procesos dentro de él. */
object Engine {
    enum class State(val label: Int) {
        STOPPED(R.string.engine_off), INSTALLING(R.string.engine_installing), STARTING(R.string.engine_starting),
        READY(R.string.engine_ready), BUILDING(R.string.engine_building), ERROR(R.string.engine_error)
    }

    @Volatile var state = State.STOPPED
        private set
    @Volatile var code: String? = null
        private set
    /** Cambia con cada línea o estado, para que la interfaz se redibuje. */
    val changes = MutableStateFlow(0L)
    val states = MutableStateFlow(State.STOPPED)
    @Volatile var stoppedByUser = false

    fun bundled(c: Context): Boolean = Build.VERSION.SDK_INT >= 29 &&
        File(c.applicationInfo.nativeLibraryDir, "libproot.so").exists() &&
        c.assets.list("")?.contains("rootfs.properties") == true

    /** El servidor es de esta misma app, así que su token se lee sin código de emparejamiento. */
    fun token(c: Context): String? = runCatching {
        File(rootfs(c), "root/.idf-mobile/token").readText().trim().takeIf { it.isNotEmpty() }
    }.getOrNull()
    private val lines = ArrayDeque<String>()

    fun update(newState: State = state, newCode: String? = code) {
        state = newState
        code = newCode
        states.value = newState
        changes.value++
    }

    fun say(line: String) {
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > 500) lines.removeAt(0)
        }
        changes.value++
    }

    fun log(): String = synchronized(lines) { lines.joinToString("\n") }

    fun rootfs(c: Context) = File(c.filesDir, "rootfs")
    private fun marker(c: Context) = File(c.filesDir, "rootfs.ok")
    private fun meta(c: Context) = Properties().apply { c.assets.open("rootfs.properties").use { load(it) } }
    fun installed(c: Context) = marker(c).let { it.exists() && it.readText() == meta(c).getProperty("sha256") }

    private fun builder(c: Context, cmd: List<String>): ProcessBuilder {
        val libDir = c.applicationInfo.nativeLibraryDir
        val tmp = File(c.cacheDir, "proot").apply { mkdirs() }
        return ProcessBuilder(cmd).redirectErrorStream(true).apply {
            environment()["LD_LIBRARY_PATH"] = libDir
            environment()["PROOT_LOADER"] = "$libDir/libproot-loader.so"
            environment()["PROOT_TMP_DIR"] = tmp.absolutePath
        }
    }

    /** Arranca un script de bash dentro del rootfs. */
    fun startInRootfs(c: Context, script: String): Process {
        val cmd = listOf(
            "${c.applicationInfo.nativeLibraryDir}/libproot.so", "--kill-on-exit", "--link2symlink", "-0",
            "-r", rootfs(c).absolutePath, "-b", "/dev", "-b", "/proc", "-b", "/sys", "-w", "/root"
        ) + fakeProc(c) + listOf(
            "/usr/bin/env", "-i", "HOME=/root", "TMPDIR=/tmp", "LANG=C.UTF-8",
            "PATH=/usr/sbin:/usr/bin:/sbin:/bin", "/bin/bash", "-c", script
        )
        return builder(c, cmd).start().also { it.outputStream.close() }
    }

    /**
     * Android oculta varios archivos de /proc a las apps (psutil, que usa ESP-IDF, necesita
     * /proc/stat). Como hace proot-distro, se monta un sustituto solo si el real no se puede leer.
     */
    private fun fakeProc(c: Context): List<String> {
        val dir = File(c.filesDir, "fakeproc").apply { mkdirs() }
        val uptime = SystemClock.elapsedRealtime() / 1000
        val boot = System.currentTimeMillis() / 1000 - uptime
        val stat = buildString {
            append("cpu  0 0 0 0 0 0 0 0 0 0\n")
            for (i in 0 until Runtime.getRuntime().availableProcessors()) append("cpu$i 0 0 0 0 0 0 0 0 0 0\n")
            append("intr 0\nctxt 0\nbtime $boot\nprocesses 1\nprocs_running 1\nprocs_blocked 0\n")
        }
        val files = mapOf(
            "stat" to stat,
            "uptime" to "$uptime.00 0.00\n",
            "loadavg" to "0.00 0.00 0.00 1/100 1\n",
            "vmstat" to "nr_free_pages 0\npswpin 0\npswpout 0\n",
        )
        return files.flatMap { (name, content) ->
            val readable = try { FileInputStream("/proc/$name").use { it.read() }; true } catch (e: Exception) { false }
            if (readable) emptyList() else {
                val f = File(dir, name).apply { writeText(content) }
                listOf("-b", "${f.absolutePath}:/proc/$name")
            }
        }
    }

    private fun run(c: Context, vararg cmd: String, cancelled: () -> Boolean = { false }) {
        val p = builder(c, cmd.toList()).start()
        // Apagar el motor también detiene una extracción larga.
        thread(isDaemon = true) {
            while (!p.waitFor(300, TimeUnit.MILLISECONDS)) if (cancelled()) p.destroy()
        }
        try {
            p.inputStream.bufferedReader().forEachLine { say(it) }
        } catch (e: IOException) {
            if (!cancelled()) throw e
        }
        val exit = p.waitFor()
        if (cancelled()) throw InterruptedException(c.getString(R.string.engine_install_stopped))
        if (exit != 0) throw IllegalStateException("falló ${cmd[0]}")
    }

    fun install(c: Context, cancelled: () -> Boolean = { false }) {
        if (installed(c)) return
        if (Build.SUPPORTED_ABIS.firstOrNull() != "arm64-v8a") throw IllegalStateException(c.getString(R.string.engine_need_arm64))
        update(State.INSTALLING, null)
        val meta = meta(c)
        val sha = meta.getProperty("sha256")
        val archive = File(c.filesDir, "rootfs.tar.gz")
        fetch(c, meta.getProperty("url"), archive, sha, meta.getProperty("size").toLong(), meta.getProperty("unpacked").toLong(), cancelled)
        say(c.getString(R.string.engine_unpacking))
        marker(c).delete()
        run(c, "/system/bin/rm", "-rf", rootfs(c).absolutePath) // no sigue enlaces fuera del rootfs
        rootfs(c).mkdirs()
        run(c, "/system/bin/tar", "-xzf", archive.absolutePath, "-C", rootfs(c).absolutePath, cancelled = cancelled)
        marker(c).writeText(sha)
        archive.delete()
        say(c.getString(R.string.engine_installed))
    }

    /** Herramientas de otros chips, que se instalan encima del entorno sin volver a descargarlo. */
    data class ChipPack(val id: String, val targets: List<String>, val url: String, val sha256: String, val size: Long, val unpacked: Long)

    /** Paquete que se está instalando, o null. */
    val installingPack = MutableStateFlow<String?>(null)
    /** Cambia cuando el servidor ya puede compilar para chips nuevos. */
    val packsReady = MutableStateFlow(0)

    fun parsePacks(text: String): List<ChipPack> {
        val p = Properties().apply { load(text.reader()) }
        return p.stringPropertyNames().filter { it.endsWith(".targets") }.map { it.removeSuffix(".targets") }.sorted().map { id ->
            ChipPack(
                id, p.getProperty("$id.targets").split(",").filter { it.isNotBlank() }, p.getProperty("$id.url"), p.getProperty("$id.sha256"),
                p.getProperty("$id.size").toLong(), p.getProperty("$id.unpacked").toLong()
            )
        }
    }

    fun packs(c: Context): List<ChipPack> = runCatching {
        parsePacks(c.assets.open("chips.properties").bufferedReader().use { it.readText() })
    }.getOrDefault(emptyList())

    /** Vive dentro del rootfs: si el entorno se reinstala, los paquetes vuelven a pedirse. El servidor lee la primera línea. */
    private fun packMarker(c: Context, pack: ChipPack) = File(rootfs(c), "root/.espressif/chips/${pack.id}.txt")
    enum class PackState { MISSING, OUTDATED, INSTALLED }

    fun packState(markerText: String?, pack: ChipPack): PackState = when {
        markerText == null -> PackState.MISSING
        markerText.lines().getOrNull(1)?.trim() == pack.sha256 -> PackState.INSTALLED
        else -> PackState.OUTDATED
    }

    fun packState(c: Context, pack: ChipPack): PackState =
        packState(runCatching { packMarker(c, pack).readText() }.getOrNull(), pack)

    fun installPack(c: Context, pack: ChipPack, cancelled: () -> Boolean) {
        if (packState(c, pack) == PackState.INSTALLED) return
        val archive = File(c.filesDir, "chips-${pack.id}.tar.gz")
        fetch(c, pack.url, archive, pack.sha256, pack.size, pack.unpacked, cancelled)
        say(c.getString(R.string.engine_unpacking))
        // Primero a un directorio aparte: si se cancela o falla, el entorno queda como estaba.
        val staging = File(c.filesDir, "staging-${pack.id}")
        run(c, "/system/bin/rm", "-rf", staging.absolutePath)
        staging.mkdirs()
        try {
            run(c, "/system/bin/tar", "-xzf", archive.absolutePath, "-C", staging.absolutePath, cancelled = cancelled)
            mergeTree(staging, rootfs(c))
        } finally {
            run(c, "/system/bin/rm", "-rf", staging.absolutePath)
        }
        packMarker(c, pack).apply {
            parentFile!!.mkdirs()
            val tmp = File(path + ".nuevo")
            tmp.writeText(pack.targets.joinToString(",") + "\n" + pack.sha256 + "\n")
            if (!tmp.renameTo(this)) throw IllegalStateException(c.getString(R.string.engine_server_update))
        }
        archive.delete()
    }

    /**
     * Mueve el contenido de [from] dentro de [into] solo con renombrados (mismo sistema de archivos):
     * ningún archivo queda a medias.
     */
    fun mergeTree(from: File, into: File) {
        fun realDir(f: File) = f.isDirectory && !Files.isSymbolicLink(f.toPath())
        from.listFiles().orEmpty().forEach { source ->
            val target = File(into, source.name)
            if (realDir(source) && realDir(target)) mergeTree(source, target)
            else if (realDir(target) || !source.renameTo(target)) throw IOException("no pude instalar ${target.name}")
        }
    }

    /** "bytes 100-999/1000" debe continuar justo donde quedó el archivo y tener el tamaño esperado. */
    fun validResume(contentRange: String?, have: Long, size: Long) =
        contentRange?.trim() == "bytes $have-${size - 1}/$size"

    /** Descarga (o reanuda) un archivo y comprueba su huella antes de usarlo. */
    private fun fetch(c: Context, url: String, archive: File, sha: String, size: Long, unpacked: Long, cancelled: () -> Boolean) {
        val need = unpacked + size - archive.length()
        val free = StatFs(c.filesDir.absolutePath).availableBytes
        if (free < need) throw IllegalStateException(c.getString(R.string.engine_no_space, (need - free) / 1_000_000))
        download(c, url, archive, size, cancelled)
        say(c.getString(R.string.engine_verifying))
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(archive).use { input ->
            val buf = ByteArray(1 shl 16)
            while (true) {
                if (cancelled()) throw InterruptedException(c.getString(R.string.engine_install_stopped))
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        if (digest.digest().joinToString("") { "%02x".format(it) } != sha) {
            archive.delete()
            throw IllegalStateException(c.getString(R.string.engine_corrupt))
        }
        if (cancelled()) throw InterruptedException(c.getString(R.string.engine_install_stopped))
    }

    /** El servidor viaja en el APK: así una corrección no obliga a descargar el entorno de nuevo. */
    fun updateServer(c: Context) {
        val dest = File(rootfs(c), "opt/idf-server/idf_build_server.py")
        val tmp = File(dest.path + ".nuevo")
        c.assets.open("idf_build_server.py").use { input -> tmp.outputStream().use { input.copyTo(it) } }
        if (!tmp.renameTo(dest)) throw IllegalStateException(c.getString(R.string.engine_server_update))
    }

    private fun download(c: Context, url: String, dest: File, size: Long, cancelled: () -> Boolean) {
        if (dest.length() == size) return
        if (dest.length() > size) dest.delete()
        val have = dest.length()
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 30_000
        conn.readTimeout = 60_000
        if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
        val status = conn.responseCode
        if (status != 200 && status != 206) throw IllegalStateException(c.getString(R.string.engine_http, status))
        if (status == 206 && !validResume(conn.getHeaderField("Content-Range"), have, size)) {
            // No se mezcla con lo ya descargado: la próxima vez empieza de cero.
            conn.disconnect()
            dest.delete()
            throw IllegalStateException(c.getString(R.string.engine_incomplete))
        }
        var done = if (status == 206) have else 0L
        var last = -1L
        conn.inputStream.use { input ->
            java.io.FileOutputStream(dest, status == 206).use { out ->
                val buf = ByteArray(1 shl 16)
                while (true) {
                    // Lo ya descargado se conserva y se reanuda la próxima vez.
                    if (cancelled()) throw InterruptedException(c.getString(R.string.engine_download_stopped))
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                    done += n
                    val step = done * 20 / size
                    if (step != last) { say(c.getString(R.string.engine_progress, step * 5, size / 1_000_000)); last = step }
                }
            }
        }
        if (dest.length() != size) throw IllegalStateException(c.getString(R.string.engine_incomplete))
    }
}
