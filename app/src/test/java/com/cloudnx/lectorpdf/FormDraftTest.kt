package com.cloudnx.lectorpdf

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FormDraftTest {

    @Test
    fun codecRoundTripsAllFieldTypesAndEscapedCharacters() {
        val original = linkedMapOf(
            "nombre" to listOf("María \"La Niña\" López"),
            "notas" to listOf("Línea 1\nLínea 2\tcon \\ barra"),
            "acepto" to listOf("On"),
            "intereses" to listOf("PDF", "Anotaciones", "Lectura"),
            "vacio" to listOf("")
        )
        val encoded = FormDraftCodec.encode(original)
        val decoded = FormDraftCodec.decode(encoded)
        assertEquals(original, decoded)
    }

    @Test
    fun codecHandlesLegacyEmptyAndCorruptedJsonGracefully() {
        assertEquals(emptyMap<String, List<String>>(), FormDraftCodec.decode("{}"))
        assertEquals(emptyMap<String, List<String>>(), FormDraftCodec.decode(""))
        assertEquals(emptyMap<String, List<String>>(), FormDraftCodec.decode("{malformed"))
    }

    @Test
    fun saverDebouncesRapidEditsIntoSingleDatabaseWrite() = runTest {
        val writes = mutableListOf<Pair<String, String>>()
        val saver = FormDraftSaver(this, debounceMs = 400L) { uri, formData ->
            writes.add(uri to formData)
        }

        val uri = "content://docs/contrato.pdf"
        saver.schedule(uri, mapOf("nombre" to listOf("A")))
        advanceTimeBy(150L)
        saver.schedule(uri, mapOf("nombre" to listOf("An")))
        advanceTimeBy(150L)
        saver.schedule(uri, mapOf("nombre" to listOf("Ana")))
        runCurrent()

        assertTrue("Debounce should prevent writes while user is still typing", writes.isEmpty())

        advanceTimeBy(400L)
        runCurrent()

        assertEquals(1, writes.size)
        assertEquals(uri, writes.single().first)
        assertEquals(mapOf("nombre" to listOf("Ana")), FormDraftCodec.decode(writes.single().second))
        assertFalse(saver.hasPending(uri))
    }

    @Test
    fun flushPersistsImmediatelyBeforeExitAndSurvivesAppRestart() = runTest {
        // Simulated Room `documents.formData` column across process restart
        val persistedColumn = mutableMapOf<String, String>()
        val uri = "content://docs/solicitud.pdf"

        val session1Saver = FormDraftSaver(this, debounceMs = 400L) { targetUri, formData ->
            persistedColumn[targetUri] = formData
        }

        // User fills multiple fields and exits immediately (before debounce elapses)
        session1Saver.schedule(uri, mapOf("nombre" to listOf("Carlos Pérez"), "acepto" to listOf("On")))
        assertTrue(session1Saver.hasPending(uri))
        assertTrue(persistedColumn.isEmpty())

        // Leaving reader or ON_PAUSE flushes immediately
        session1Saver.flush(uri)
        assertFalse(session1Saver.hasPending(uri))
        assertTrue(uri in persistedColumn)

        // Simulate app killed and reopened: read back from persisted Room formData
        val reopenedForm = FormDraftCodec.decode(persistedColumn.getValue(uri))
        assertEquals(
            mapOf("nombre" to listOf("Carlos Pérez"), "acepto" to listOf("On")),
            reopenedForm
        )
    }

    @Test
    fun cancelPendingPreventsStaleWriteAfterExplicitExport() = runTest {
        val writes = mutableListOf<String>()
        val saver = FormDraftSaver(this, debounceMs = 400L) { _, formData -> writes.add(formData) }
        val uri = "content://docs/form.pdf"

        saver.schedule(uri, mapOf("campo" to listOf("borrador")))
        saver.cancelPending(uri)
        advanceTimeBy(1000L)
        runCurrent()

        assertTrue(writes.isEmpty())
        assertFalse(saver.hasPending(uri))
    }
}
