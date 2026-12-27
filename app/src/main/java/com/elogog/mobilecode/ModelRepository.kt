package com.elogog.mobilecode

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import com.arm.aichat.gguf.GgufMetadataReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class ImportedModel(val file: File, val name: String)

class ModelRepository(context: Context) {
    private val resolver = context.contentResolver
    private val modelsDirectory = File(context.filesDir, "models")

    suspend fun importModel(uri: Uri): ImportedModel = withContext(Dispatchers.IO) {
        if (!modelsDirectory.isDirectory && !modelsDirectory.mkdirs()) {
            throw IOException("Could not create the private model directory")
        }
        if (!hasGgufHeader(uri)) {
            throw IOException("The selected file is not a GGUF model")
        }
        val displayName = queryDisplayName(uri)
        val metadataName = try {
            resolver.openInputStream(uri)?.use { input ->
                GgufMetadataReader.create().readStructuredMetadata(input)
            }?.let { metadata -> metadata.basic.name ?: metadata.basic.nameLabel }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
        val name = metadataName ?: displayName ?: "GGUF model"
        val size = querySize(uri)
        if (size > 0) {
            val available = StatFs(modelsDirectory.absolutePath).availableBytes
            if (size > available) {
                throw IOException("Not enough free space for this model")
            }
        }
        val target = File(modelsDirectory, "${safeName(name)}-${UUID.randomUUID().toString().take(8)}.gguf")
        val temporary = File(modelsDirectory, "${target.name}.part")
        try {
            val input = resolver.openInputStream(uri)
                ?: throw IOException("Could not open the selected model")
            input.use { source ->
                FileOutputStream(temporary).use { destination -> source.copyTo(destination, 64 * 1024) }
            }
            if (temporary.length() == 0L) {
                throw IOException("The selected model is empty")
            }
            if (!temporary.renameTo(target)) {
                throw IOException("Could not finalize the imported model")
            }
        } catch (error: Throwable) {
            temporary.delete()
            throw error
        }
        ImportedModel(target, name)
    }

    fun savedModel(path: String): File? {
        if (path.isBlank()) return null
        val directory = modelsDirectory.canonicalFile
        val file = File(path).canonicalFile
        return file.takeIf { it.isFile && it.parentFile == directory }
    }

    private fun hasGgufHeader(uri: Uri): Boolean {
        val input = resolver.openInputStream(uri) ?: return false
        input.use { stream ->
            val header = ByteArray(GGUF_MAGIC.size)
            var count = 0
            while (count < header.size) {
                val read = stream.read(header, count, header.size - count)
                if (read <= 0) break
                count += read
            }
            return count == header.size && header.contentEquals(GGUF_MAGIC)
        }
    }

    private fun queryDisplayName(uri: Uri): String? = query(uri, OpenableColumns.DISPLAY_NAME) { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (index >= 0) cursor.getString(index) else null
    }

    private fun querySize(uri: Uri): Long = query(uri, OpenableColumns.SIZE) { cursor ->
        val index = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (index >= 0) cursor.getLong(index) else -1L
    } ?: -1L

    private fun <T> query(uri: Uri, projection: String, read: (android.database.Cursor) -> T): T? {
        val cursor = resolver.query(uri, arrayOf(projection), null, null, null) ?: return null
        cursor.use {
            return if (it.moveToFirst()) read(it) else null
        }
    }

    private fun safeName(value: String): String {
        val fileName = value.substringAfterLast('/').substringAfterLast('\\')
        val withoutExtension = fileName.removeSuffix(".gguf")
        val safe = withoutExtension.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        return safe.ifBlank { "model" }
    }

    private companion object {
        val GGUF_MAGIC = byteArrayOf(0x47, 0x47, 0x55, 0x46)
    }
}
