package de.easybolus.data.update

data class AppUpdateRelease(
    val versionName: String,
    val tagName: String,
    val apkUrl: String,
    val apkSizeBytes: Long = 0L,
    val releaseNotes: String = "",
    val publishedAt: String = ""
)

sealed class UpdateCheckResult {
    data object UpToDate : UpdateCheckResult()
    data class UpdateAvailable(val release: AppUpdateRelease) : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

data class AppUpdateUiState(
    val currentVersionName: String,
    val availableRelease: AppUpdateRelease? = null,
    val isChecking: Boolean = false,
    val isDownloading: Boolean = false,
    val downloadProgress: Float? = null,
    val isApkDownloaded: Boolean = false,
    val lastCheckedAtMs: Long = 0L,
    val lastResultUpToDate: Boolean = false,
    val lastError: String? = null,
    val isDismissed: Boolean = false
)
