package com.cloudnx.lectorpdf

import androidx.compose.ui.geometry.Offset
import java.io.File
import java.util.Base64
import java.util.UUID

data class SavedSignature(
    val id: String,
    val name: String,
    val createdAt: Long,
    val strokes: List<List<Offset>>
)

/**
 * Private on-device storage for reusable handwritten signatures.
 * Stored exclusively inside app-private filesDir without cloud backup.
 * Uses a self-contained UTF-8 line format (id\tcreatedAt\tbase64Name\tstrokes) with atomic writes.
 */
internal class SignatureStore(private val directory: File) {
    private val indexFile get() = File(directory, "firmas.v1")

    @Synchronized
    fun loadAll(): List<SavedSignature> {
        val file = indexFile
        if (!file.exists()) return emptyList()
        return runCatching {
            file.readLines(Charsets.UTF_8).mapNotNull { line ->
                if (line.isBlank()) return@mapNotNull null
                val parts = line.split('\t', limit = 4)
                if (parts.size != 4) return@mapNotNull null
                val id = parts[0].takeIf(String::isNotBlank) ?: return@mapNotNull null
                val createdAt = parts[1].toLongOrNull() ?: 0L
                val name = runCatching {
                    String(Base64.getUrlDecoder().decode(parts[2]), Charsets.UTF_8)
                }.getOrDefault("").ifBlank { "Firma" }
                val strokes = decodeStrokes(parts[3]).filter { it.size >= 2 }
                if (strokes.isEmpty()) return@mapNotNull null
                SavedSignature(id = id, name = name, createdAt = createdAt, strokes = strokes)
            }.sortedByDescending(SavedSignature::createdAt)
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun save(name: String, strokes: List<List<Offset>>, now: Long = System.currentTimeMillis()): SavedSignature {
        val cleanStrokes = strokes.filter { it.size >= 2 }
        require(cleanStrokes.isNotEmpty()) { "La firma debe tener al menos un trazo." }
        val entry = SavedSignature(
            id = UUID.randomUUID().toString(),
            name = name.trim().ifBlank { "Firma" }.take(60),
            createdAt = now,
            strokes = cleanStrokes
        )
        val updated = listOf(entry) + loadAll()
        persist(updated)
        return entry
    }

    @Synchronized
    fun delete(id: String): List<SavedSignature> {
        val remaining = loadAll().filterNot { it.id == id }
        persist(remaining)
        return remaining
    }

    private fun persist(entries: List<SavedSignature>) {
        directory.mkdirs()
        if (entries.isEmpty()) {
            indexFile.delete()
            return
        }
        val encoded = entries.joinToString("\n") { item ->
            val encodedName = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(item.name.toByteArray(Charsets.UTF_8))
            "${item.id}\t${item.createdAt}\t$encodedName\t${encodeStrokes(item.strokes)}"
        }
        val temp = File(directory, "firmas.tmp.${UUID.randomUUID()}")
        try {
            temp.writeText(encoded, Charsets.UTF_8)
            val target = indexFile
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
            }
        } finally {
            temp.delete()
        }
    }
}
