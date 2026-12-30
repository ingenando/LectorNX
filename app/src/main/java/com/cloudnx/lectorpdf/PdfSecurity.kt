package com.cloudnx.lectorpdf

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import java.io.File

internal object PdfSecurity {
    /**
     * Saves an AES-128 password-protected copy of [input] to [output].
     * Never modifies [input].
     */
    fun protect(
        input: File,
        output: File,
        userPassword: String,
        ownerPassword: String = userPassword
    ) {
        require(userPassword.isNotBlank()) { "Escribe una contraseña para proteger la copia." }
        PDDocument.load(input, "", MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            require(!doc.isEncrypted) { "Este PDF ya tiene contraseña." }
            val permissions = AccessPermission()
            val policy = StandardProtectionPolicy(ownerPassword, userPassword, permissions).apply {
                encryptionKeyLength = 128
            }
            doc.protect(policy)
            doc.save(output)
        }
    }

    /**
     * Saves an unprotected copy of [input] to [output] ONLY if [currentPassword] unlocks [input].
     * Throws [com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException] if wrong.
     * Never modifies [input].
     */
    fun unprotect(
        input: File,
        output: File,
        currentPassword: String
    ) {
        require(currentPassword.isNotEmpty()) { "Escribe la contraseña actual del PDF." }
        PDDocument.load(input, currentPassword, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            require(doc.isEncrypted) { "Este PDF no tiene contraseña." }
            doc.isAllSecurityToBeRemoved = true
            doc.save(output)
        }
    }
}
