package com.neurocompass.app.ui

import android.content.Context
import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStream

/** Écriture des exports dans un fichier choisi par l'utilisateur (Storage Access Framework). */
object FileExport {

    suspend fun writeText(context: Context, uri: Uri, text: String): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray(Charsets.UTF_8)) } != null
        }.getOrDefault(false)
    }

    suspend fun writeBytes(context: Context, uri: Uri, bytes: ByteArray): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } != null
        }.onFailure { com.neurocompass.app.data.ErrorLog.record(context, "ÉCRITURE DE FICHIER", it) }.getOrDefault(false)
    }

    /** Lecture d'un fichier choisi par l'utilisateur (taille limitée). */
    suspend fun readBytes(context: Context, uri: Uri, maxBytes: Int = 64 * 1024 * 1024): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    out.write(buffer, 0, n)
                    require(out.size() <= maxBytes) { "Fichier trop volumineux" }
                }
                out.toByteArray()
            }
        }.onFailure { com.neurocompass.app.data.ErrorLog.record(context, "LECTURE DE FICHIER", it) }.getOrNull()
    }

    suspend fun writePdf(context: Context, uri: Uri, lines: List<String>): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri, "wt")?.use { writePdf(it, lines) } != null
        }.getOrDefault(false)
    }

    private fun writePdf(out: OutputStream, lines: List<String>) {
        val width = 595
        val height = 842
        val margin = 40f
        val doc = PdfDocument()
        val body = Paint().apply { textSize = 10.5f; isAntiAlias = true }
        val title = Paint(body).apply { textSize = 15f; isFakeBoldText = true }
        var pageNumber = 1
        var page = doc.startPage(PdfDocument.PageInfo.Builder(width, height, pageNumber).create())
        var y = margin + 10f
        lines.forEachIndexed { index, raw ->
            val paint = if (index == 0) title else body
            for (line in wrap(raw, paint, width - 2 * margin)) {
                if (y > height - margin) {
                    doc.finishPage(page)
                    pageNumber++
                    page = doc.startPage(PdfDocument.PageInfo.Builder(width, height, pageNumber).create())
                    y = margin + 10f
                }
                page.canvas.drawText(line, margin, y, paint)
                y += paint.textSize + 5f
            }
        }
        doc.finishPage(page)
        doc.writeTo(out)
        doc.close()
    }

    private fun wrap(text: String, paint: Paint, maxWidth: Float): List<String> {
        if (text.isEmpty()) return listOf("")
        val result = mutableListOf<String>()
        var rest = text
        while (rest.isNotEmpty()) {
            var n = paint.breakText(rest, true, maxWidth, null)
            if (n < rest.length) {
                val space = rest.lastIndexOf(' ', n)
                if (space > 0) n = space
            }
            result += rest.substring(0, n)
            rest = rest.substring(n).trimStart()
        }
        return result
    }
}
