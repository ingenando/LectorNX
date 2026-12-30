package com.cloudnx.lectorpdf

import androidx.compose.ui.geometry.Offset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class AnnotationDraftTest {

    private val uri = "content://docs/manual.pdf"

    private fun note(id: String, text: String, page: Int = 0, auto: Boolean = true) = Annotation(
        id = id,
        uri = uri,
        page = page,
        kind = "note",
        color = 0xFFFFD648.toInt(),
        geometry = "0.1,0.2,0.144,0.244",
        text = text,
        size = 14f,
        auto = auto
    )

    @Test
    fun createEditAndDeleteSavedAnnotationsRemainPendingAndSurviveProcessRestartThenDiscardRestoresExactOriginal() {
        val draftDir = Files.createTempDirectory("lector-drafts-discard").toFile()
        try {
            // Committed Room annotations prior to manual-save session
            val savedNoteA = note("a", "Nota original A", page = 0, auto = true)
            val savedNoteB = note("b", "Nota original B", page = 1, auto = true)
            val committedRoom = linkedMapOf(savedNoteA.id to savedNoteA, savedNoteB.id to savedNoteB)

            val storeSession1 = AnnotationDraftStore(draftDir)
            var overlay = AnnotationDraftOverlay()

            // 1. Create a brand new annotation C (autoSave = false)
            val createdC = note("c", "Borrador nuevo C", page = 2, auto = false)
            overlay = overlay.recordEdit(committedRoom, emptyList(), listOf(createdC))

            // 2. Edit already-saved annotation A (must NOT mutate committedRoom)
            val editedA = savedNoteA.copy(text = "Nota editada A", color = 0xFF52A5FF.toInt())
            overlay = overlay.recordEdit(committedRoom, listOf(savedNoteA), listOf(editedA))

            // 3. Delete already-saved annotation B (must NOT remove from committedRoom)
            overlay = overlay.recordEdit(committedRoom, listOf(savedNoteB), emptyList())

            // Persist draft overlay to disk (as LectorViewModel does on every edit)
            storeSession1.save(uri, overlay)

            // Verify committed Room snapshot was never touched
            assertEquals("Nota original A", committedRoom["a"]?.text)
            assertEquals(savedNoteB, committedRoom["b"])
            assertFalse("c" in committedRoom)

            // Verify visible annotations reflect create + edit + delete
            val visibleBeforeKill = overlay.applyTo(committedRoom.values.toList())
            assertEquals(listOf("a", "c"), visibleBeforeKill.map(Annotation::id))
            assertEquals("Nota editada A", visibleBeforeKill.first { it.id == "a" }.text)
            assertFalse(overlay.isEmpty)

            // 4. Simulate Android killing the process: create a brand-new AnnotationDraftStore
            val storeSession2 = AnnotationDraftStore(draftDir)
            val restoredOverlay = storeSession2.load(uri).normalizedAgainst(committedRoom)
            assertFalse("Draft changes must survive process death", restoredOverlay.isEmpty)
            val visibleAfterRestart = restoredOverlay.applyTo(committedRoom.values.toList())
            assertEquals(listOf("a", "c"), visibleAfterRestart.map(Annotation::id))
            assertEquals("Nota editada A", visibleAfterRestart.first { it.id == "a" }.text)
            assertEquals("Borrador nuevo C", visibleAfterRestart.first { it.id == "c" }.text)

            // 5. User chooses "Descartar": clear disk draft and verify everything returns EXACTLY to original
            storeSession2.clear(uri)
            val afterDiscardOverlay = AnnotationDraftStore(draftDir).load(uri)
            assertTrue(afterDiscardOverlay.isEmpty)
            val visibleAfterDiscard = afterDiscardOverlay.applyTo(committedRoom.values.toList())
            assertEquals(listOf(savedNoteA, savedNoteB), visibleAfterDiscard)
        } finally {
            draftDir.deleteRecursively()
        }
    }

    @Test
    fun editAndDeleteSavedAnnotationsSurviveRestartThenSaveCommitsAtomically() {
        val draftDir = Files.createTempDirectory("lector-drafts-save").toFile()
        try {
            val savedNoteA = note("a", "Original A", page = 0, auto = true)
            val savedNoteB = note("b", "Original B", page = 1, auto = true)
            val committedRoom = linkedMapOf(savedNoteA.id to savedNoteA, savedNoteB.id to savedNoteB)

            val storeSession1 = AnnotationDraftStore(draftDir)
            var overlay = AnnotationDraftOverlay()
            val editedA = savedNoteA.copy(text = "Editada A")
            val createdC = note("c", "Nueva C", page = 2, auto = false)

            overlay = overlay.recordEdit(committedRoom, listOf(savedNoteA), listOf(editedA))
            overlay = overlay.recordEdit(committedRoom, listOf(savedNoteB), emptyList())
            overlay = overlay.recordEdit(committedRoom, emptyList(), listOf(createdC))
            storeSession1.save(uri, overlay)

            // Simulate app killed and reopened
            val storeSession2 = AnnotationDraftStore(draftDir)
            val restored = storeSession2.load(uri).normalizedAgainst(committedRoom)
            assertFalse(restored.isEmpty)

            // User chooses "Guardar": apply batch to Room and clear draft file
            val (removedIds, changedNotes) = restored.toCommitBatch()
            assertEquals(listOf("b"), removedIds)
            assertTrue(changedNotes.all(Annotation::auto))

            for (id in removedIds) committedRoom.remove(id)
            for (item in changedNotes) committedRoom[item.id] = item
            storeSession2.clear(uri)

            // Reopen after save: draft is empty and Room has exact committed changes
            val afterSaveOverlay = AnnotationDraftStore(draftDir).load(uri)
            assertTrue(afterSaveOverlay.isEmpty)
            val finalVisible = afterSaveOverlay.applyTo(committedRoom.values.toList())
            assertEquals(listOf("a", "c"), finalVisible.map(Annotation::id))
            assertEquals("Editada A", finalVisible.first { it.id == "a" }.text)
            assertEquals("Nueva C", finalVisible.first { it.id == "c" }.text)
            assertTrue(finalVisible.all(Annotation::auto))
        } finally {
            draftDir.deleteRecursively()
        }
    }

    @Test
    fun undoRestoringOriginalCommittedAnnotationClearsUnsavedState() {
        val savedNoteA = note("a", "Texto inicial", page = 0, auto = true)
        val committed = mapOf(savedNoteA.id to savedNoteA)

        // Edit then undo back to original
        val edited = savedNoteA.copy(text = "Texto cambiado")
        var overlay = AnnotationDraftOverlay()
            .recordEdit(committed, listOf(savedNoteA), listOf(edited))
        assertFalse(overlay.isEmpty)

        overlay = overlay.recordEdit(committed, listOf(edited), listOf(savedNoteA))
        assertTrue("Undoing back to committed state should clear pending flag", overlay.isEmpty)

        // Delete then undo back to original
        overlay = overlay.recordEdit(committed, listOf(savedNoteA), emptyList())
        assertEquals(setOf("a"), overlay.deletedIds)

        overlay = overlay.recordEdit(committed, emptyList(), listOf(savedNoteA))
        assertTrue("Undoing deletion of committed annotation should clear pending flag", overlay.isEmpty)
    }

    @Test
    fun editThenDeleteSameSavedAnnotationSurvivesRestartAndHandlesDiscardAndSave() {
        val draftDir = Files.createTempDirectory("lector-drafts-edit-delete").toFile()
        try {
            val savedA = note("a", "Versión guardada", page = 0, auto = true)
            val committed = linkedMapOf(savedA.id to savedA)

            var overlay = AnnotationDraftOverlay()
            val editedA = savedA.copy(text = "Editada antes de borrar")
            overlay = overlay.recordEdit(committed, listOf(savedA), listOf(editedA))
            overlay = overlay.recordEdit(committed, listOf(editedA), emptyList())
            assertTrue(overlay.upserts.isEmpty())
            assertEquals(setOf("a"), overlay.deletedIds)

            AnnotationDraftStore(draftDir).save(uri, overlay)

            // Process restarts: still deleted in draft, committed untouched
            val restored = AnnotationDraftStore(draftDir).load(uri).normalizedAgainst(committed)
            assertTrue(restored.applyTo(committed.values.toList()).isEmpty())
            assertEquals(savedA, committed["a"])

            // Discard restores original saved version
            AnnotationDraftStore(draftDir).clear(uri)
            val afterDiscard = AnnotationDraftStore(draftDir).load(uri).applyTo(committed.values.toList())
            assertEquals(listOf(savedA), afterDiscard)

            // And Save removes it from committed store
            val (removed, changed) = restored.toCommitBatch()
            assertEquals(listOf("a"), removed)
            assertTrue(changed.isEmpty())
        } finally {
            draftDir.deleteRecursively()
        }
    }

    @Test
    fun inkGeometryEncodesDecodesAndDetectsEraseHits() {
        val strokes = listOf(
            listOf(Offset(0.1f, 0.2f), Offset(0.5f, 0.2f)),
            listOf(Offset(0.5f, 0.2f), Offset(0.5f, 0.6f))
        )
        val encoded = encodeStrokes(strokes)
        val ink = Annotation("ink1", uri, 0, "ink", 0xFF000000.toInt(), encoded)
        assertEquals(2, ink.strokes().size)

        val bounds = strokeBounds(ink.strokes(), 0.01f, 0.01f)
        assertEquals(0.09f, bounds.left, 0.001f)
        assertEquals(0.19f, bounds.top, 0.001f)
        assertEquals(0.51f, bounds.right, 0.001f)
        assertEquals(0.61f, bounds.bottom, 0.001f)

        assertTrue(ink.hitForErase(Offset(0.3f, 0.205f), 0.014f))
        assertFalse(ink.hitForErase(Offset(0.9f, 0.9f), 0.014f))
    }
}
