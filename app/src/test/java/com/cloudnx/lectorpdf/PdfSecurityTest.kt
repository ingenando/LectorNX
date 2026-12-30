package com.cloudnx.lectorpdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PdfSecurityTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun createPlainPdf(name: String, pages: Int = 2): File {
        val file = File(tempFolder.root, name)
        PDDocument().use { doc ->
            repeat(pages) { doc.addPage(PDPage()) }
            doc.save(file)
        }
        return file
    }

    @Test
    fun protectEncryptsCopyWithoutModifyingOriginal() {
        val original = createPlainPdf("original.pdf", pages = 3)
        val originalBytes = original.readBytes()
        val protectedFile = File(tempFolder.root, "protected.pdf")

        PdfSecurity.protect(original, protectedFile, "clave-segura-123")

        // Original remains untouched and unencrypted
        assertTrue(originalBytes.contentEquals(original.readBytes()))
        PDDocument.load(original).use { doc ->
            assertFalse(doc.isEncrypted)
            assertEquals(3, doc.numberOfPages)
        }

        // Protected copy refuses empty password and unlocks with correct password
        try {
            PDDocument.load(protectedFile).close()
            fail("Expected InvalidPasswordException when opening protected PDF without password")
        } catch (_: InvalidPasswordException) {
            // Expected
        }

        PDDocument.load(protectedFile, "clave-segura-123").use { doc ->
            assertTrue(doc.isEncrypted)
            assertEquals(3, doc.numberOfPages)
        }
    }

    @Test
    fun unprotectRefusesWrongPasswordAndSucceedsWithCurrentPassword() {
        val original = createPlainPdf("base.pdf", pages = 2)
        val protectedFile = File(tempFolder.root, "locked.pdf")
        val unlockedFile = File(tempFolder.root, "unlocked.pdf")
        PdfSecurity.protect(original, protectedFile, "miClave2026")
        val lockedBytes = protectedFile.readBytes()

        // Wrong password must fail and never create an unlocked copy
        try {
            PdfSecurity.unprotect(protectedFile, unlockedFile, "otraClave")
            fail("Expected InvalidPasswordException for wrong current password")
        } catch (_: InvalidPasswordException) {
            // Expected
        }
        assertFalse(unlockedFile.exists())

        // Correct password removes protection into a new copy without changing the locked source
        PdfSecurity.unprotect(protectedFile, unlockedFile, "miClave2026")
        assertTrue(lockedBytes.contentEquals(protectedFile.readBytes()))
        PDDocument.load(unlockedFile).use { doc ->
            assertFalse(doc.isEncrypted)
            assertEquals(2, doc.numberOfPages)
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun unprotectRejectsAlreadyUnencryptedPdf() {
        val plain = createPlainPdf("plain.pdf", pages = 1)
        val out = File(tempFolder.root, "out.pdf")
        PdfSecurity.unprotect(plain, out, "cualquierClave")
    }
}
