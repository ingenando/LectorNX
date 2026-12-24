package com.cloudnx.lectorpdf

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceGray
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.IOException
import java.util.Collections
import java.util.IdentityHashMap

internal object PdfCompression {
    suspend fun compress(source: File, destination: File): Long {
        PdfEngine.open(source).use { document ->
            require(document.currentAccessPermission.canModify() && document.currentAccessPermission.canExtractContent()) {
                "El PDF restringe la compresión de una copia."
            }
            val visited = Collections.newSetFromMap(IdentityHashMap<COSDictionary, Boolean>())
            val images = IdentityHashMap<COSDictionary, PDImageXObject?>()
            for (page in document.pages) optimize(document, page.resources, visited, images)
            document.save(destination)
        }
        if (destination.length() >= source.length()) source.copyTo(destination, overwrite = true)
        return source.length() - destination.length()
    }

    private suspend fun optimize(
        document: PDDocument,
        resources: PDResources?,
        visited: MutableSet<COSDictionary>,
        images: MutableMap<COSDictionary, PDImageXObject?>
    ) {
        if (resources == null || !visited.add(resources.cosObject)) return
        for (name in resources.xObjectNames.toList()) {
            currentCoroutineContext().ensureActive()
            try {
                when (val item = resources.getXObject(name)) {
                    is PDFormXObject -> optimize(document, item.resources, visited, images)
                    is PDImageXObject -> {
                        val replacement = if (images.containsKey(item.cosObject)) images[item.cosObject]
                        else smaller(document, item).also { images[item.cosObject] = it }
                        if (replacement != null) resources.put(name, replacement)
                    }
                }
            } catch (_: IOException) {
                // Leave the resource intact if this image encoding cannot be read.
            }
        }
    }

    private fun smaller(document: PDDocument, image: PDImageXObject): PDImageXObject? {
        val originalBytes = image.cosObject.getLong(COSName.LENGTH)
        if (originalBytes < 48 * 1024 || image.isStencil || image.bitsPerComponent != 8 ||
            image.mask != null || image.softMask != null || image.colorKeyMask != null) return null
        val color = image.colorSpace
        if (color !is PDDeviceGray && color !is PDDeviceRGB) return null
        val edge = maxOf(image.width, image.height)
        if (edge > 20_000) return null
        var sample = 1
        while (edge / sample > 2600) sample *= 2
        val bitmap = image.getImage(null, sample) ?: return null
        try {
            val encoded = JPEGFactory.createFromImage(document, bitmap, .78f)
            if (encoded.cosObject.getLong(COSName.LENGTH) >= originalBytes) return null
            encoded.interpolate = image.interpolate
            return encoded
        } finally { bitmap.recycle() }
    }
}
