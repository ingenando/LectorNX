package com.cloudnx.lectorpdf

/**
 * Supported document formats for Lector NX.
 * Kept isolated so future formats (such as EPUB) can plug into the library and reader shell
 * without refactoring navigation or storage.
 */
enum class DocumentFormat(val mimeTypes: Set<String>, val extensions: Set<String>) {
    PDF(setOf("application/pdf"), setOf("pdf"))
}

internal fun detectDocumentFormat(mimeType: String?, fileName: String?): DocumentFormat? {
    val cleanMime = mimeType?.trim()?.lowercase()
    if (!cleanMime.isNullOrEmpty()) {
        DocumentFormat.entries.firstOrNull { cleanMime in it.mimeTypes }?.let { return it }
    }
    val ext = fileName?.substringAfterLast('.', "")?.trim()?.lowercase()
    if (!ext.isNullOrEmpty()) {
        DocumentFormat.entries.firstOrNull { ext in it.extensions }?.let { return it }
    }
    return null
}
