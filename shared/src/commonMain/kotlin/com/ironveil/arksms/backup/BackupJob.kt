package com.ironveil.arksms.backup

import kotlinx.coroutines.flow.StateFlow

enum class JobKind { BACKUP, RESTORE }

/**
 * Items done so far out of [total] for one category. For a restore, [done] counts every item
 * read from the file, [skipped] the ones already on the phone and [notAllowed] the ones Android
 * doesn't let Ark SMS add (voicemail entries), so items added are `done - skipped - notAllowed`.
 */
data class CategoryProgress(
    val category: BackupCategory,
    val done: Int,
    val total: Int,
    val skipped: Int = 0,
    val notAllowed: Int = 0,
    /** Picture messages only: pictures, videos and audio saved (backup) or added (restore). */
    val files: Int = 0
) {
    val added get() = done - skipped - notAllowed
}

/** Where a backup or restore is. The progress screen draws whatever this says. */
sealed interface BackupJobState {
    data object Idle : BackupJobState

    data class Running(
        val fileName: String,
        val categories: List<CategoryProgress>,
        val elapsedMillis: Long,
        val kind: JobKind = JobKind.BACKUP
    ) : BackupJobState {
        val done get() = categories.sumOf { it.done }
        val total get() = categories.sumOf { it.total }
        /** 0..1 over every category. */
        val fraction: Float get() = if (total == 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
        /** A rough guess from the pace so far, or null until there's enough to go on. */
        val millisLeft: Long?
            get() = if (done == 0 || elapsedMillis < 2_000) null
            else elapsedMillis * (total - done).coerceAtLeast(0) / done
    }

    data class Done(
        val fileName: String,
        val sizeBytes: Long,
        val categories: List<CategoryProgress>,
        val tookMillis: Long,
        val kind: JobKind = JobKind.BACKUP
    ) : BackupJobState

    /**
     * Cancelled by Andy. A backup's half-written file was deleted; a restore keeps what it had
     * added ([categories]), and restoring again adds the rest.
     */
    data class Cancelled(
        val kind: JobKind = JobKind.BACKUP,
        val categories: List<CategoryProgress> = emptyList()
    ) : BackupJobState

    data class Failed(val message: String, val kind: JobKind = JobKind.BACKUP) : BackupJobState
}

/** Runs backups and restores in the background (a foreground service on Android), one at a time. */
interface BackupController {
    val state: StateFlow<BackupJobState>
    /** Starts a backup into [folder] (the saved folder's address). Ignored if a job is running. */
    fun start(folder: String, categories: Set<BackupCategory>)
    /**
     * Restores [file] (a backup file's address). New contacts go into [contactAccount]. Ignored
     * if a job is running.
     */
    fun startRestore(file: String, categories: Set<BackupCategory>, contactAccount: ContactAccount? = null)
    fun cancel()
    /** Back to [BackupJobState.Idle] after Andy has seen Done, Cancelled or Failed. */
    fun clearFinished()
}

/**
 * A place contacts can be added to: an account on the phone (Google…), or the phone itself
 * ([type] and [name] null). [label] is what Andy sees.
 */
data class ContactAccount(val type: String?, val name: String?, val label: String) {
    val isPhoneOnly get() = type == null
}

/** A backup file. [manifest] is null if the file couldn't be read. [location] is its address. */
data class BackupFileInfo(
    val name: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val manifest: BackupManifest?,
    val location: String = ""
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
    /** Details of one backup file (from the folder or picked elsewhere), or null. Slow. */
    fun describe(file: String): BackupFileInfo?
}
