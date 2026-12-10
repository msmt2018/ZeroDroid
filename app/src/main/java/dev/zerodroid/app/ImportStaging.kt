package dev.zerodroid.app

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest

/**
 * Copies a persisted SAF document into app-private staging using bounded streaming I/O.
 *
 * The source is never modified. The staged file is an inspection input, not an installed
 * Guest image. Call from Dispatchers.IO; cancellation is checked between read chunks.
 */
data class StagedImport(
    val artifactId: String,
    val file: File,
    val bytesCopied: Long,
    val sha256: String
)

class ImportStaging(
    context: Context,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val bufferSize: Int = DEFAULT_BUFFER_SIZE
) {
    private val resolver: ContentResolver = context.applicationContext.contentResolver
    private val stagingDir = File(context.applicationContext.filesDir, "import-staging")

    init {
        require(maxBytes > 0L) { "maxBytes must be positive" }
        require(bufferSize in 4 * 1024..1024 * 1024) { "bufferSize must be 4 KiB..1 MiB" }
    }

    /**
     * @param onProgress receives copied byte count and optional declared source length.
     * It is invoked on the caller's dispatcher and should remain lightweight.
     */
    suspend fun stage(
        artifactId: String,
        sourceUri: Uri,
        onProgress: (copiedBytes: Long, declaredBytes: Long?) -> Unit = { _, _ -> }
    ): StagedImport {
        require(artifactId.matches(Regex("^[A-Za-z0-9_-]{1,128}$"))) {
            "artifactId contains unsupported characters"
        }
        currentCoroutineContext().ensureActive()
        val hasPersistedReadGrant = resolver.persistedUriPermissions.any {
            it.uri == sourceUri && it.isReadPermission
        }
        check(hasPersistedReadGrant) { "SAF_READ_PERMISSION_MISSING" }

        val declaredBytes = queryDeclaredSize(sourceUri)
        require(declaredBytes == null || declaredBytes <= maxBytes) {
            "IMPORT_SIZE_LIMIT_EXCEEDED"
        }
        check(stagingDir.exists() || stagingDir.mkdirs()) { "STAGING_DIRECTORY_UNAVAILABLE" }

        val finalFile = File(stagingDir, "$artifactId.img")
        val partialFile = File(stagingDir, "$artifactId.part")
        check(!finalFile.exists()) { "STAGED_IMPORT_ALREADY_EXISTS" }
        partialFile.delete()

        val digest = MessageDigest.getInstance("SHA-256")
        var copied = 0L
        var lastReported = -1L
        try {
            val input = resolver.openInputStream(sourceUri)
                ?: throw IllegalStateException("SAF_SOURCE_UNAVAILABLE")
            input.use { source ->
                FileOutputStream(partialFile).use { output ->
                    val buffer = ByteArray(bufferSize)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        if (count == 0) continue
                        copied += count.toLong()
                        require(copied <= maxBytes) { "IMPORT_SIZE_LIMIT_EXCEEDED" }
                        digest.update(buffer, 0, count)
                        output.write(buffer, 0, count)
                        if (copied - lastReported >= PROGRESS_INTERVAL_BYTES) {
                            onProgress(copied, declaredBytes)
                            lastReported = copied
                        }
                    }
                    output.fd.sync()
                }
            }
            currentCoroutineContext().ensureActive()
            if (declaredBytes != null) {
                check(copied == declaredBytes) { "SAF_SOURCE_LENGTH_MISMATCH" }
            }
            check(partialFile.renameTo(finalFile)) { "STAGING_FINALIZE_FAILED" }
            onProgress(copied, declaredBytes)
            return StagedImport(
                artifactId = artifactId,
                file = finalFile,
                bytesCopied = copied,
                sha256 = digest.digest().joinToString("") { "%02x".format(it) }
            )
        } catch (failure: Throwable) {
            partialFile.delete()
            // Remove a final file only if this invocation did not successfully return it.
            finalFile.delete()
            throw failure
        }
    }

    fun delete(staged: StagedImport): Boolean {
        require(staged.file.parentFile == stagingDir) { "File is outside import staging" }
        return staged.file.delete()
    }

    private fun queryDeclaredSize(uri: Uri): Long? {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && !cursor.isNull(index)) {
                    return cursor.getLong(index).takeIf { it >= 0L }
                }
            }
        }
        return null
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 16L * 1024L * 1024L * 1024L // 16 GiB
        const val DEFAULT_BUFFER_SIZE = 64 * 1024
        private const val PROGRESS_INTERVAL_BYTES = 4L * 1024L * 1024L
    }
}
