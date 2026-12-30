package com.cloudnx.lectorpdf

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal data class PrintablePdf(val file: File, val title: String, val count: Int)

internal fun printPdf(context: Context, model: LectorViewModel, pdf: PrintablePdf) {
    val appContext = context.applicationContext
    try {
        val manager = context.getSystemService(PrintManager::class.java)
            ?: error(appContext.getString(R.string.print_unavailable_device))
        manager.print(pdf.title, PdfPrintAdapter(appContext, pdf), null)
    } catch (failure: RuntimeException) {
        pdf.file.delete()
        model.notice(failure.message ?: appContext.getString(R.string.print_unavailable))
    }
}

private class PdfPrintAdapter(private val appContext: Context, private val pdf: PrintablePdf) : PrintDocumentAdapter() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onLayout(old: PrintAttributes?, new: PrintAttributes, signal: CancellationSignal,
        callback: LayoutResultCallback, extras: Bundle?) {
        if (signal.isCanceled) {
            callback.onLayoutCancelled()
            return
        }
        val info = PrintDocumentInfo.Builder(pdf.title)
            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT).setPageCount(pdf.count).build()
        callback.onLayoutFinished(info, old != new)
    }

    override fun onWrite(ranges: Array<out PageRange>, destination: ParcelFileDescriptor,
        signal: CancellationSignal, callback: WriteResultCallback) {
        val selected = ranges.flatMap { range ->
            val last = minOf(range.end, pdf.count - 1)
            range.start..last
        }.distinct().sorted()
        val result = selected.fold(mutableListOf<PageRange>()) { acc, index ->
            if (acc.lastOrNull()?.end == index - 1) {
                val previous = acc.removeAt(acc.lastIndex)
                acc.add(PageRange(previous.start, index))
            } else acc.add(PageRange(index, index))
            acc
        }
        val job = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ParcelFileDescriptor.AutoCloseOutputStream(destination).use { out ->
                        require(selected.isNotEmpty()) { appContext.getString(R.string.print_no_pages) }
                        val subset = if (selected.size == pdf.count) null
                            else File.createTempFile("impresion-", ".pdf", pdf.file.parentFile)
                        try {
                            if (subset != null) PdfEngine.open(pdf.file).use { PdfPages.copy(it, selected, subset) }
                            (subset ?: pdf.file).inputStream().buffered().use { input ->
                                val buffer = ByteArray(64 * 1024)
                                while (true) {
                                    currentCoroutineContext().ensureActive()
                                    val size = input.read(buffer)
                                    if (size < 0) break
                                    out.write(buffer, 0, size)
                                }
                            }
                        } finally { subset?.delete() }
                    }
                }
                if (signal.isCanceled) callback.onWriteCancelled()
                else callback.onWriteFinished(result.toTypedArray())
            } catch (_: CancellationException) {
                callback.onWriteCancelled()
            } catch (_: Exception) {
                callback.onWriteFailed(appContext.getString(R.string.print_prepare_failed))
            } finally {
                runCatching { destination.close() }
                signal.setOnCancelListener(null)
            }
        }
        signal.setOnCancelListener { job.cancel() }
    }

    override fun onFinish() {
        scope.cancel()
        pdf.file.delete()
    }
}
