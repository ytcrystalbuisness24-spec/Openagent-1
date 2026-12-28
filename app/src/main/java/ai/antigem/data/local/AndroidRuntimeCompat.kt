package ai.antigem.data.local

import android.content.Context
import android.os.Build
import android.system.Os
import android.system.OsConstants
import ai.antigem.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

/**
 * Multi-Android-version runtime compatibility coordinator covering Android 7.0 (API 24)
 * through Android 16 (API 36) and forward-compatible Android 17+ devices.
 */
object AndroidRuntimeCompat {

    data class PlatformCapabilities(
        val sdkInt: Int,
        val targetSdk: Int,
        val isPlayFlavor: Boolean,
        val supportsLegacyAppDataExec: Boolean,
        val usesScopedStorage: Boolean,
        val requiresPostNotificationsPermission: Boolean,
        val usesTypedForegroundServices: Boolean,
        val kernelPageSizeBytes: Long,
        val hasNativeBridgeBinary: Boolean
    )

    private val gitHubHttp = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun detectCapabilities(context: Context): PlatformCapabilities {
        val sdk = Build.VERSION.SDK_INT
        val target = context.applicationInfo.targetSdkVersion
        val pageSize = runCatching { Os.sysconf(OsConstants._SC_PAGESIZE) }.getOrDefault(4096L)
        return PlatformCapabilities(
            sdkInt = sdk,
            targetSdk = target,
            isPlayFlavor = BuildConfig.IS_PLAY_FLAVOR,
            supportsLegacyAppDataExec = TermuxExecutionPolicy.supportsAppDataExecution(target, sdk),
            usesScopedStorage = sdk >= Build.VERSION_CODES.Q,
            requiresPostNotificationsPermission = sdk >= Build.VERSION_CODES.TIRAMISU,
            usesTypedForegroundServices = sdk >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            kernelPageSizeBytes = pageSize,
            hasNativeBridgeBinary = nativeBridgeFile(context) != null
        )
    }

    /**
     * Returns the signed, 16KB-aligned in-APK native Go bridge binary inside `nativeLibraryDir`
     * when packaged (`libagy_bridge.so`), which remains executable on Android 10–16+ even with targetSdk 36.
     */
    fun nativeBridgeFile(context: Context): File? {
        val dir = context.applicationInfo.nativeLibraryDir?.takeIf { it.isNotBlank() } ?: return null
        val so = File(dir, "libagy_bridge.so")
        return so.takeIf { it.isFile && it.canExecute() }
    }

    /**
     * Resolves the executable bridge binary: prefers Play-safe `nativeLibraryDir/libagy_bridge.so`
     * and falls back to `$PREFIX/bin/agy_ide_bridge` on legacy / Direct builds.
     */
    fun resolveBridgeBinary(context: Context): File {
        nativeBridgeFile(context)?.let { return it }
        return File(LocalEnvironmentManager.getBinDir(context), "agy_ide_bridge")
    }

    /**
     * Safe, Play-compliant GitHub source repository download & extraction directly into app workspace
     * (`files/home/projects/<repo>`) without running external downloaded binaries.
     * Supports Android 7–16+ (`targetSdk = 36` Scoped Storage safe).
     */
    suspend fun syncGitHubRepoArchive(
        context: Context,
        repoUrlOrSlug: String,
        branch: String = "HEAD"
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val slug = normalizeGitHubSlug(repoUrlOrSlug)
                ?: throw IllegalArgumentException("Enter a GitHub repository (owner/repo or https://github.com/owner/repo)")
            val repoName = slug.substringAfter('/').ifBlank { "project" }
            val projectsRoot = LocalEnvironmentManager.getProjectsDir(context).apply { mkdirs() }
            val targetDir = File(projectsRoot, repoName).apply { mkdirs() }
            val url = "https://codeload.github.com/$slug/zip/$branch"

            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "Openagent/${BuildConfig.VERSION_NAME}")
                .get()
                .build()

            val targetCanonical = targetDir.canonicalFile
            gitHubHttp.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("GitHub archive download failed (HTTP ${response.code})")
                }
                val stream = response.body?.byteStream() ?: throw IOException("Empty GitHub archive response")
                ZipInputStream(stream.buffered()).use { zip ->
                    while (true) {
                        val entry = zip.nextEntry ?: break
                        val rel = entry.name.substringAfter('/', "").trimStart('/')
                        if (rel.isEmpty()) {
                            zip.closeEntry()
                            continue
                        }
                        val outFile = File(targetDir, rel).canonicalFile
                        if (!outFile.path.startsWith(targetCanonical.path + File.separator) && outFile != targetCanonical) {
                            throw SecurityException("Blocked unsafe archive entry: ${entry.name}")
                        }
                        if (entry.isDirectory) {
                            outFile.mkdirs()
                        } else {
                            outFile.parentFile?.mkdirs()
                            outFile.outputStream().use { out -> zip.copyTo(out) }
                        }
                        zip.closeEntry()
                    }
                }
            }
            targetDir
        }
    }

    internal fun normalizeGitHubSlug(input: String): String? {
        val clean = input.trim().removeSuffix("/").removeSuffix(".git")
        val path = when {
            clean.startsWith("https://github.com/") -> clean.removePrefix("https://github.com/")
            clean.startsWith("http://github.com/") -> clean.removePrefix("http://github.com/")
            clean.startsWith("github.com/") -> clean.removePrefix("github.com/")
            else -> clean
        }
        val parts = path.split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        val owner = parts[0]
        val repo = parts[1]
        val valid = Regex("^[A-Za-z0-9_.-]+$")
        return if (valid.matches(owner) && valid.matches(repo)) "$owner/$repo" else null
    }
}
