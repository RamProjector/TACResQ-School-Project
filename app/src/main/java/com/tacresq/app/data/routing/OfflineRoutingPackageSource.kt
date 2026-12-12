package com.tacresq.app.data.routing

data class InstalledValhallaPackage(
    val version: String,
    val tileExtractPath: String,
    val adminDatabasePath: String,
    val timezoneDatabasePath: String,
    /** Changes whenever the installed artifacts are repaired, even if the version is unchanged. */
    val fingerprint: String = version,
)

/** Returns all files for one atomically installed routing-package version. */
interface OfflineRoutingPackageSource {
    suspend fun loadInstalledValhallaPackage(): InstalledValhallaPackage?
}
