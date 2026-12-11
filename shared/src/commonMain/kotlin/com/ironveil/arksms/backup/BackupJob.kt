package com.ironveil.arksms.backup

import kotlinx.coroutines.flow.StateFlow

/** Items done so far out of [total] for one category. */
data class CategoryProgress(val category: BackupCategory, val done: Int, val total: Int)

/** Where a backup is. The progress screen draws whatever this says. */
sealed interface BackupJobState {
    data object Idle : BackupJobState

    data class Running(
        val fileName: String,
        val categories: List<CategoryProgress>,
        val elapsedMillis: Long
    ) : BackupJobState {
        val done get() = categories.sumOf { it.done }
        val total get() = categories.sumOf { it.total }
        /** 0..1 over every category. */
        val fraction: Float get() = if (total == 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
        /** A rough guess from the pace so far, or null until there's enough to go on. */
        val millisLeft: Long?
            get() = if (done == 0 || elapsedMillis < 2_000) null
            else elapsedMillis * (total - done) / done
    }

    data class Done(
        val fileName: String,
        val sizeBytes: Long,
        val categories: List<CategoryProgress>,
        val tookMillis: Long
    ) : BackupJobState

    /** Cancelled by Andy: the half-written file was deleted. */
    data object Cancelled : BackupJobState

    data class Failed(val message: String) : BackupJobState
}

/** Runs backups in the background (a foreground service on Android). */
interface BackupController {
    val state: StateFlow<BackupJobState>
    /** Starts a backup into [folder] (the saved folder's address). Ignored if one is running. */
    fun start(folder: String, categories: Set<BackupCategory>)
    fun cancel()
    /** Back to [BackupJobState.Idle] after Andy has seen Done, Cancelled or Failed. */
    fun clearFinished()
}

/** A backup file found in the folder. [manifest] is null if the file couldn't be read. */
data class BackupFileInfo(
    val name: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val manifest: BackupManifest?
) {
    /** When it was made: the manifest's date, or the file's own date. */
    val createdAt: Long get() = manifest?.createdAt?.takeIf { it > 0 } ?: lastModified
}

/** The backup folder: its name and the backups in it. */
interface BackupFolderAccess {
    /** A readable name for the folder, or null if Ark SMS can no longer open it. */
    fun displayName(folder: String): String?
    /** The backup files in [folder], newest first. Slow: call off the main thread. */
    fun listBackups(folder: String): List<BackupFileInfo>
}
