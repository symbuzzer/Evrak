package com.avalibeyaz.evrak.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.RectF
import android.print.PrintAttributes
import android.print.pdf.PrintedPdfDocument
import com.avalibeyaz.evrak.R
import com.avalibeyaz.evrak.data.Evrak
import com.avalibeyaz.evrak.data.evrakCacheDir
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

object PdfMerger {

    private const val TEMP_PREFIX = "pdf_merge_"
    private const val MAX_IMAGE_SIDE = 3000

    private val unsupported = setOf("zip", "rar", "eyp")
    private val images = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "avif")

    fun canMerge(path: String): Boolean = File(path).extension.lowercase() !in unsupported

    suspend fun merge(
        context: Context,
        evraks: List<Evrak>,
        outputName: String
    ): DocumentConverter.ConversionResult = withContext(Dispatchers.IO) {
        // Remove leftovers of an earlier merge that was killed midway
        context.cacheDir.listFiles()
            ?.filter { it.name.startsWith(TEMP_PREFIX) }
            ?.forEach { it.deleteRecursively() }

        val tempDir = File(context.cacheDir, "$TEMP_PREFIX${System.currentTimeMillis()}")
        val outputFile = File(context.evrakCacheDir(), outputName)
        var success = false
        var currentName = outputName

        try {
            tempDir.mkdirs()
            outputFile.parentFile?.mkdirs()
            PDFBoxResourceLoader.init(context.applicationContext)

            val memory = MemoryUsageSetting.setupTempFileOnly().setTempDir(tempDir)
            val merger = PDFMergerUtility()

            evraks.forEachIndexed { index, evrak ->
                ensureActive()
                currentName = evrak.name
                val source = File(evrak.path)
                if (!source.exists()) {
                    return@withContext DocumentConverter.ConversionResult.Error(
                        context.getString(R.string.error_input_file_not_found, evrak.name)
                    )
                }

                val ext = source.extension.lowercase()
                val part = File(tempDir, "part_$index.pdf")
                val pdf = when {
                    ext == "pdf" -> source
                    ext in images -> {
                        convertImage(context, source, part)
                        part
                    }
                    else -> {
                        val result = if (ext == "evraklog") {
                            DocumentConverter.convertTxtToPdf(source, part, context)
                        } else {
                            DocumentConverter.convert(source, part, context)
                        }
                        if (result is DocumentConverter.ConversionResult.Error) {
                            return@withContext DocumentConverter.ConversionResult.Error(
                                "${evrak.name}: ${result.message}"
                            )
                        }
                        part
                    }
                }

                // Fails here, with the file name known, for damaged or password protected PDFs
                PDDocument.load(pdf, memory).close()
                merger.addSource(pdf)
            }

            currentName = outputName
            merger.destinationFileName = outputFile.absolutePath
            merger.mergeDocuments(memory)
            success = true
            DocumentConverter.ConversionResult.Success(outputFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            DocumentConverter.ConversionResult.Error(
                "$currentName: ${FileErrorUtils.getStandardizedErrorMessage(context, e)}"
            )
        } catch (e: OutOfMemoryError) {
            DocumentConverter.ConversionResult.Error(
                "$currentName: ${context.getString(R.string.error_conversion_failed, "OutOfMemoryError")}"
            )
        } finally {
            tempDir.deleteRecursively()
            if (!success) outputFile.delete()
        }
    }

    // Same PDF renderer and "fit to page" layout that Android's PrintHelper uses
    private fun convertImage(context: Context, input: File, output: File) {
        val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(input)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            if (longest > MAX_IMAGE_SIDE) {
                val ratio = MAX_IMAGE_SIDE.toFloat() / longest
                decoder.setTargetSize(
                    (info.size.width * ratio).toInt().coerceAtLeast(1),
                    (info.size.height * ratio).toInt().coerceAtLeast(1)
                )
            }
        }

        val mediaSize = if (bitmap.width > bitmap.height) {
            PrintAttributes.MediaSize.ISO_A4.asLandscape()
        } else {
            PrintAttributes.MediaSize.ISO_A4.asPortrait()
        }
        val attributes = PrintAttributes.Builder()
            .setMediaSize(mediaSize)
            .setResolution(PrintAttributes.Resolution("pdf", "pdf", 600, 600))
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .build()

        val document = PrintedPdfDocument(context, attributes)
        try {
            val page = document.startPage(0)
            val content = RectF(page.info.contentRect)
            val scale = minOf(content.width() / bitmap.width, content.height() / bitmap.height)
            val width = bitmap.width * scale
            val height = bitmap.height * scale
            val left = content.left + (content.width() - width) / 2
            val top = content.top + (content.height() - height) / 2
            page.canvas.drawBitmap(bitmap, null, RectF(left, top, left + width, top + height), null)
            document.finishPage(page)
            output.outputStream().use { document.writeTo(it) }
        } finally {
            document.close()
            bitmap.recycle()
        }
    }
}
