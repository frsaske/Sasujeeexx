package com.termuxagent.data.proot

import android.content.Context
import android.os.Build
import android.system.Os
import com.termuxagent.data.workspace.WorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.commons.compress.archivers.ar.ArArchiveInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import org.tukaani.xz.XZInputStream
import java.io.BufferedInputStream
import java.io.BufferedReader
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

object ProotManager {

    private const val ALPINE_VERSION = "3.20.3"
    private const val ALPINE_BRANCH = "v3.20"
    private const val TERMUX_REPO = "https://packages.termux.dev/apt/termux-main"
    private const val TERMUX_MIRROR = "https://grimler.se/termux/termux-main"

    data class ArchSpec(
        val androidAbi: String,
        val termuxArch: String,
        val alpineArch: String
    ) {
        val alpineUrl: String
            get() = "https://dl-cdn.alpinelinux.org/alpine/$ALPINE_BRANCH/releases/$alpineArch/alpine-minirootfs-$ALPINE_VERSION-$alpineArch.tar.gz"
    }

    data class InstallProgress(
        val stage: String,
        val detail: String,
        val progress: Float // 0f..1f, or -1f for indeterminate
    )

    fun detectArch(): ArchSpec {
        val abis = Build.SUPPORTED_ABIS.toList()
        return when {
            abis.any { it.contains("arm64") } -> ArchSpec("arm64-v8a", "aarch64", "aarch64")
            abis.any { it.contains("armeabi") } -> ArchSpec("armeabi-v7a", "arm", "armv7")
            abis.any { it.contains("x86_64") } -> ArchSpec("x86_64", "x86_64", "x86_64")
            else -> ArchSpec("x86", "i686", "x86")
        }
    }

    private fun baseDir(ctx: Context): File = File(ctx.filesDir, "linux_env")
    private fun binDir(ctx: Context): File = File(baseDir(ctx), "bin")
    private fun libDir(ctx: Context): File = File(baseDir(ctx), "lib")
    private fun rootfsDir(ctx: Context): File = File(baseDir(ctx), "rootfs")
    private fun tmpDir(ctx: Context): File = File(baseDir(ctx), "tmp")
    private fun markerFile(ctx: Context): File = File(baseDir(ctx), ".installed_v1")

    fun prootBinary(ctx: Context): File = File(binDir(ctx), "proot")

    fun isInstalled(ctx: Context): Boolean {
        return markerFile(ctx).exists() &&
            prootBinary(ctx).exists() &&
            File(rootfsDir(ctx), "bin/busybox").exists()
    }

    fun installedSizeMb(ctx: Context): Long {
        val dir = baseDir(ctx)
        if (!dir.exists()) return 0L
        val bytes = dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        return (bytes / (1024L * 1024L)).coerceAtLeast(1L)
    }

    fun uninstall(ctx: Context) {
        baseDir(ctx).deleteRecursively()
    }

    suspend fun install(
        ctx: Context,
        includeDevTools: Boolean,
        onProgress: (InstallProgress) -> Unit
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val arch = detectArch()
            val base = baseDir(ctx)
            val bin = binDir(ctx)
            val lib = libDir(ctx)
            val rootfs = rootfsDir(ctx)
            val tmp = tmpDir(ctx)
            val cache = File(ctx.cacheDir, "proot_dl").apply {
                deleteRecursively()
                mkdirs()
            }

            base.deleteRecursively()
            bin.mkdirs()
            lib.mkdirs()
            rootfs.mkdirs()
            tmp.mkdirs()

            val http = OkHttpClient.Builder()
                .connectTimeout(25, TimeUnit.SECONDS)
                .readTimeout(120, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()

            // 1. Fetch Termux Packages index to resolve latest proot & libtalloc .deb URLs
            onProgress(InstallProgress("Fetching Termux index", "Looking up proot & libtalloc (${arch.termuxArch})…", 0.05f))
            val (repoBase, pkgIndexText) = fetchTermuxPackageIndex(http, arch.termuxArch)
            val debPaths = parseDebFilenames(pkgIndexText, setOf("proot", "libtalloc"))
            val prootDebRel = debPaths["proot"] ?: error("Could not find 'proot' package for ${arch.termuxArch}")
            val tallocDebRel = debPaths["libtalloc"] ?: error("Could not find 'libtalloc' package for ${arch.termuxArch}")

            // 2. Download & extract libtalloc + proot .deb packages
            onProgress(InstallProgress("Downloading PRoot", "Downloading libtalloc…", 0.12f))
            val tallocDeb = File(cache, "libtalloc.deb")
            downloadFile(http, "$repoBase/$tallocDebRel", tallocDeb) { p ->
                onProgress(InstallProgress("Downloading PRoot", "Downloading libtalloc (${(p * 100).toInt()}%)…", 0.12f + p * 0.06f))
            }
            extractTermuxDeb(tallocDeb, bin, lib)

            onProgress(InstallProgress("Downloading PRoot", "Downloading proot binary…", 0.18f))
            val prootDeb = File(cache, "proot.deb")
            downloadFile(http, "$repoBase/$prootDebRel", prootDeb) { p ->
                onProgress(InstallProgress("Downloading PRoot", "Downloading proot (${(p * 100).toInt()}%)…", 0.18f + p * 0.10f))
            }
            extractTermuxDeb(prootDeb, bin, lib)

            if (!prootBinary(ctx).exists()) {
                error("proot binary missing after .deb extraction")
            }
            prootBinary(ctx).setExecutable(true, false)
            bin.listFiles()?.forEach { it.setExecutable(true, false) }

            // 3. Download Alpine Linux Mini RootFS (~3.3 MB)
            val rootfsArchive = File(cache, "alpine-rootfs.tar.gz")
            onProgress(InstallProgress("Downloading Alpine Linux", "Downloading Alpine $ALPINE_VERSION (${arch.alpineArch})…", 0.30f))
            downloadFile(http, arch.alpineUrl, rootfsArchive) { p ->
                val pct = (p * 100).toInt()
                onProgress(InstallProgress("Downloading Alpine Linux", "Downloading rootfs ($pct%)…", 0.30f + p * 0.30f))
            }

            // 4. Extract Alpine RootFS
            onProgress(InstallProgress("Extracting RootFS", "Extracting Alpine Linux filesystem…", 0.62f))
            extractTarGz(rootfsArchive, rootfs)
            configureRootfs(rootfs)

            // Ensure marker exists before running apk inside PRoot
            markerFile(ctx).writeText("arch=${arch.alpineArch}\nversion=$ALPINE_VERSION\ndev=$includeDevTools\n")

            // 5. Optional Dev Pack (Python 3, pip, Git, Curl, Bash, OpenSSH)
            if (includeDevTools) {
                onProgress(InstallProgress("Installing Dev Tools", "Installing Python 3, pip, Git, Bash & Curl…", -1f))
                val setupCmd = "apk update && apk add --no-cache python3 py3-pip git curl bash openssh-client ca-certificates"
                val (ok, output) = runProotRaw(ctx, setupCmd, "/root", 240_000) { line ->
                    onProgress(InstallProgress("Installing Dev Tools", line.take(72), -1f))
                }
                if (!ok) {
                    // Keep base Alpine installed even if apk fails, but report clearly
                    onProgress(InstallProgress("Base installed (tools skipped)", output.takeLast(120), 1f))
                }
            }

            cache.deleteRecursively()
            onProgress(InstallProgress("Ready", "Alpine Linux PRoot installed!", 1f))
        }
    }

    fun buildProcessBuilder(
        ctx: Context,
        command: String,
        cwdInWorkspace: String = "."
    ): ProcessBuilder {
        val proot = prootBinary(ctx)
        val rootfs = rootfsDir(ctx)
        val tmp = tmpDir(ctx).apply { mkdirs() }
        val lib = libDir(ctx)
        val bin = binDir(ctx)

        val workRel = cwdInWorkspace.trim().trimStart('/').let {
            if (it.isBlank() || it == ".") "/workspace" else "/workspace/$it"
        }

        val args = mutableListOf(
            proot.absolutePath,
            "--link2symlink",
            "-0",
            "-r", rootfs.absolutePath,
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "${tmp.absolutePath}:/tmp",
            "-b", "${WorkspaceManager.root.absolutePath}:/workspace",
            "-w", workRel,
            "/bin/sh", "-c", command
        )

        return ProcessBuilder(args)
            .directory(WorkspaceManager.root)
            .redirectErrorStream(true).apply {
                environment()["PROOT_TMP_DIR"] = tmp.absolutePath
                environment()["PROOT_NO_SECCOMP"] = "1"
                environment()["LD_LIBRARY_PATH"] = lib.absolutePath
                val loader = File(bin, "loader")
                if (loader.exists()) {
                    environment()["PROOT_LOADER"] = loader.absolutePath
                }
                val loader32 = File(bin, "loader32")
                if (loader32.exists()) {
                    environment()["PROOT_LOADER_32"] = loader32.absolutePath
                }
                environment()["HOME"] = "/root"
                environment()["TERM"] = "xterm-256color"
                environment()["LANG"] = "C.UTF-8"
                environment()["LC_ALL"] = "C.UTF-8"
                environment()["PATH"] = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
            }
    }

    private fun runProotRaw(
        ctx: Context,
        command: String,
        workDirInRootfs: String,
        timeoutMs: Int,
        onLine: (String) -> Unit
    ): Pair<Boolean, String> {
        val pb = buildProcessBuilder(ctx, command, ".")
        // Override -w if needed
        val cmdList = pb.command()
        val wIdx = cmdList.indexOf("-w")
        if (wIdx >= 0 && wIdx + 1 < cmdList.size) {
            cmdList[wIdx + 1] = workDirInRootfs
        }
        val proc = pb.start()
        val sb = StringBuilder()
        BufferedReader(InputStreamReader(proc.inputStream, Charsets.UTF_8)).use { reader ->
            var line: String?
            while (reader.readLine().also { line = it } != null) {
                val l = line ?: continue
                sb.appendLine(l)
                if (l.isNotBlank()) onLine(l.trim())
            }
        }
        val finished = proc.waitFor(timeoutMs.toLong(), TimeUnit.MILLISECONDS)
        if (!finished) {
            proc.destroyForcibly()
            return false to "$sb\n[timeout]"
        }
        return (proc.exitValue() == 0) to sb.toString()
    }

    private fun fetchTermuxPackageIndex(http: OkHttpClient, termuxArch: String): Pair<String, String> {
        val repos = listOf(TERMUX_REPO, TERMUX_MIRROR)
        var lastErr: Throwable? = null
        for (repo in repos) {
            val gzUrl = "$repo/dists/stable/main/binary-$termuxArch/Packages.gz"
            try {
                val req = Request.Builder().url(gzUrl).build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code} for $gzUrl")
                    val body = resp.body ?: error("Empty response body")
                    GZIPInputStream(BufferedInputStream(body.byteStream())).use { gz ->
                        return repo to gz.bufferedReader(Charsets.UTF_8).readText()
                    }
                }
            } catch (t: Throwable) {
                lastErr = t
            }
        }
        throw IllegalStateException("Failed to fetch Termux package index: ${lastErr?.message}", lastErr)
    }

    private fun parseDebFilenames(indexText: String, wanted: Set<String>): Map<String, String> {
        val result = mutableMapOf<String, String>()
        var currentPkg: String? = null
        var currentFilename: String? = null
        for (rawLine in indexText.lineSequence()) {
            val line = rawLine.trimEnd()
            if (line.isEmpty()) {
                val pkg = currentPkg
                val fn = currentFilename
                if (pkg != null && fn != null && pkg in wanted && !result.containsKey(pkg)) {
                    result[pkg] = fn
                }
                currentPkg = null
                currentFilename = null
                if (result.size == wanted.size) break
            } else if (line.startsWith("Package:")) {
                currentPkg = line.substringAfter("Package:").trim()
            } else if (line.startsWith("Filename:")) {
                currentFilename = line.substringAfter("Filename:").trim()
            }
        }
        val pkg = currentPkg
        val fn = currentFilename
        if (pkg != null && fn != null && pkg in wanted && !result.containsKey(pkg)) {
            result[pkg] = fn
        }
        return result
    }

    private fun downloadFile(
        http: OkHttpClient,
        url: String,
        dest: File,
        onProgress: (Float) -> Unit
    ) {
        val req = Request.Builder().url(url).build()
        http.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Download failed (HTTP ${resp.code}): $url")
            val body = resp.body ?: error("Empty download body: $url")
            val total = body.contentLength()
            body.byteStream().use { input ->
                FileOutputStream(dest).use { output ->
                    val buf = ByteArray(16_384)
                    var read: Int
                    var downloaded = 0L
                    while (input.read(buf).also { read = it } != -1) {
                        output.write(buf, 0, read)
                        downloaded += read
                        if (total > 0) {
                            onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
        }
    }

    private fun extractTermuxDeb(debFile: File, binDir: File, libDir: File) {
        ArArchiveInputStream(BufferedInputStream(FileInputStream(debFile))).use { ar ->
            var entry = ar.nextEntry
            while (entry != null) {
                val name = entry.name
                if (name.startsWith("data.tar")) {
                    val tarStream: InputStream = when {
                        name.endsWith(".xz") -> XZInputStream(ar)
                        name.endsWith(".gz") -> GzipCompressorInputStream(ar)
                        else -> ar
                    }
                    extractDebDataTar(tarStream, binDir, libDir)
                    break
                }
                entry = ar.nextEntry
            }
        }
    }

    private fun extractDebDataTar(tarStream: InputStream, binDir: File, libDir: File) {
        val tar = TarArchiveInputStream(tarStream)
        val symlinks = mutableListOf<Pair<File, String>>()
        var entry: TarArchiveEntry? = tar.nextEntry
        while (entry != null) {
            val clean = entry.name.trimStart('.', '/')
            val targetDirAndName: Pair<File, String>? = when {
                clean.endsWith("/bin/proot") -> binDir to "proot"
                clean.contains("/libexec/proot/") && !entry.isDirectory ->
                    binDir to clean.substringAfterLast('/')
                clean.contains("/usr/lib/") && !entry.isDirectory && clean.substringAfterLast('/').contains(".so") ->
                    libDir to clean.substringAfterLast('/')
                else -> null
            }

            if (targetDirAndName != null) {
                val (dir, fileName) = targetDirAndName
                val outFile = File(dir, fileName)
                if (entry.isSymbolicLink) {
                    symlinks.add(outFile to entry.linkName.substringAfterLast('/'))
                } else {
                    if (outFile.exists()) outFile.delete()
                    FileOutputStream(outFile).use { out -> tar.copyTo(out) }
                    if (dir == binDir) outFile.setExecutable(true, false)
                }
            }
            entry = tar.nextEntry
        }

        for ((linkFile, targetName) in symlinks) {
            if (linkFile.exists()) linkFile.delete()
            runCatching { Os.symlink(targetName, linkFile.absolutePath) }
        }
    }

    private fun extractTarGz(tarGzFile: File, destDir: File) {
        val deferredLinks = mutableListOf<Pair<File, String>>()
        val deferredHardLinks = mutableListOf<Pair<File, File>>()

        GzipCompressorInputStream(BufferedInputStream(FileInputStream(tarGzFile))).use { gz ->
            TarArchiveInputStream(gz).use { tar ->
                var entry: TarArchiveEntry? = tar.nextEntry
                while (entry != null) {
                    val rel = entry.name.trimStart('.', '/')
                    if (rel.isEmpty()) {
                        entry = tar.nextEntry
                        continue
                    }
                    val outFile = File(destDir, rel)
                    // Prevent path traversal
                    if (!outFile.canonicalPath.startsWith(destDir.canonicalPath)) {
                        entry = tar.nextEntry
                        continue
                    }

                    when {
                        entry.isDirectory -> {
                            outFile.mkdirs()
                        }
                        entry.isSymbolicLink -> {
                            outFile.parentFile?.mkdirs()
                            deferredLinks.add(outFile to entry.linkName)
                        }
                        entry.isLink -> {
                            outFile.parentFile?.mkdirs()
                            val linkTarget = File(destDir, entry.linkName.trimStart('.', '/'))
                            deferredHardLinks.add(outFile to linkTarget)
                        }
                        else -> {
                            outFile.parentFile?.mkdirs()
                            if (outFile.exists()) outFile.delete()
                            FileOutputStream(outFile).use { out -> tar.copyTo(out) }
                            if ((entry.mode and 0x49) != 0) {
                                outFile.setExecutable(true, false)
                            }
                        }
                    }
                    entry = tar.nextEntry
                }
            }
        }

        for ((linkFile, linkTarget) in deferredLinks) {
            if (linkFile.exists()) linkFile.delete()
            runCatching { Os.symlink(linkTarget, linkFile.absolutePath) }
        }
        for ((outFile, targetFile) in deferredHardLinks) {
            if (outFile.exists()) outFile.delete()
            if (targetFile.exists()) {
                runCatching { Os.link(targetFile.absolutePath, outFile.absolutePath) }
                    .onFailure { targetFile.copyTo(outFile, overwrite = true) }
            }
        }
    }

    private fun configureRootfs(rootfs: File) {
        val etc = File(rootfs, "etc").apply { mkdirs() }
        File(etc, "resolv.conf").writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")
        File(etc, "hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
        File(rootfs, "workspace").mkdirs()
        File(rootfs, "root").mkdirs()
        File(rootfs, "root/.profile").writeText(
            """
            export PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
            export HOME=/root
            export TERM=xterm-256color
            """.trimIndent() + "\n"
        )
    }
}
