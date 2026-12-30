package com.cloudnx.lectorpdf

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class SignatureStoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private val sampleStrokes = listOf(
        listOf(Offset(0.1f, 0.2f), Offset(0.5f, 0.8f), Offset(0.9f, 0.3f)),
        listOf(Offset(0.2f, 0.7f), Offset(0.8f, 0.7f))
    )

    @Test
    fun saveAndReloadPreservesOrderNamesAndStrokes() {
        val dir = tempFolder.newFolder("firmas")
        val store = SignatureStore(dir)

        val first = store.save("Firma laboral · José", sampleStrokes, now = 1000L)
        val second = store.save("Rúbrica rápida", listOf(sampleStrokes.first()), now = 2000L)

        // Fresh store instance reading from disk
        val reloaded = SignatureStore(dir).loadAll()
        assertEquals(2, reloaded.size)
        assertEquals(second.id, reloaded[0].id)
        assertEquals("Rúbrica rápida", reloaded[0].name)
        assertEquals(1, reloaded[0].strokes.size)

        assertEquals(first.id, reloaded[1].id)
        assertEquals("Firma laboral · José", reloaded[1].name)
        assertEquals(2, reloaded[1].strokes.size)
        assertEquals(0.1f, reloaded[1].strokes[0][0].x, 0.0001f)
        assertEquals(0.8f, reloaded[1].strokes[0][1].y, 0.0001f)
    }

    @Test
    fun deleteRemovesSingleEntryAndCleansIndexFileWhenEmpty() {
        val dir = tempFolder.newFolder("firmas_delete")
        val store = SignatureStore(dir)
        val a = store.save("A", sampleStrokes, now = 10L)
        val b = store.save("B", sampleStrokes, now = 20L)

        val afterFirstDelete = store.delete(a.id)
        assertEquals(1, afterFirstDelete.size)
        assertEquals(b.id, afterFirstDelete.single().id)
        assertEquals(1, SignatureStore(dir).loadAll().size)

        val afterSecondDelete = store.delete(b.id)
        assertTrue(afterSecondDelete.isEmpty())
        assertTrue(SignatureStore(dir).loadAll().isEmpty())
        assertFalse(File(dir, "firmas.v1").exists())
    }

    @Test(expected = IllegalArgumentException::class)
    fun saveRejectsEmptyOrSinglePointStrokes() {
        val dir = tempFolder.newFolder("firmas_invalid")
        SignatureStore(dir).save("Vacía", listOf(listOf(Offset(0.5f, 0.5f))))
    }
}
