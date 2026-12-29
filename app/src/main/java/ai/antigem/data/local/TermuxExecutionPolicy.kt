package ai.antigem.data.local

import android.content.Context
import android.os.Build

/**
 * Evaluates Android W^X (`execute_no_trans` on `app_data_file`) compatibility at runtime.
 *
 * Google Play builds target Android 16 (API 36), which enforces SELinux W^X restrictions on
 * `$FILES/usr` binaries in unrooted app-private directories on Android 10+ (API 29+). Direct APK
 * builds target API 28 (`untrusted_app_27`) so local Termux/proot binaries execute directly.
 */
object TermuxExecutionPolicy {
    /**
     * Pure version check for JVM unit tests and runtime callers.
     * Execution from writable `app_data_file` is permitted when [targetSdk] <= 28 or [sdkInt] < 29.
     */
    fun supportsAppDataExecution(targetSdk: Int, sdkInt: Int): Boolean =
        targetSdk <= 28 || sdkInt < Build.VERSION_CODES.Q

    /** True when Android's W^X SELinux policy blocks `execve` inside `$FILES/usr` for this APK. */
    fun isAppDataExecutionBlocked(context: Context): Boolean =
        !supportsAppDataExecution(context.applicationInfo.targetSdkVersion, Build.VERSION.SDK_INT)

    /** Clear user-facing explanation and supported fallback routes when Play W^X applies. */
    fun blockedMessage(context: Context): String {
        val target = context.applicationInfo.targetSdkVersion
        val api = Build.VERSION.SDK_INT
        return if (ai.antigem.BuildConfig.IS_PLAY_FLAVOR) {
            "External package downloads are disabled on Google Play by Android W^X security (targetSdk=$target, Android API $api). " +
                "Use the built-in OpenTerm workspace shell, Direct AI APIs (Antigravity, Codex, Claude Code, OpenCode, DeepSeek Harness), " +
                "Connect to PC, or Remote SSH."
        } else {
            "Local Termux binaries in app data are restricted by Android W^X security " +
                "(targetSdk=$target on Android API $api). Use Connect to PC, Remote SSH/Server, or Shizuku/ADB."
        }
    }
}
