package com.avalibeyaz.evrak.ui

import android.content.Context
import com.avalibeyaz.evrak.R
import com.avalibeyaz.evrak.data.Evrak
import com.avalibeyaz.evrak.data.evrakCacheDir
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import net.lingala.zip4j.ZipFile
import net.lingala.zip4j.model.ZipParameters
import net.lingala.zip4j.model.enums.CompressionLevel
import net.lingala.zip4j.model.enums.CompressionMethod
import java.io.File

object ZipArchiver {

    suspend fun archive(
        context: Context,
        evraks: List<Evrak>,
        outputName: String
    ): DocumentConverter.ConversionResult = withContext(Dispatchers.IO) {
        val outputFile = File(context.evrakCacheDir(), outputName)
        var success = false
        var currentName = outputName

        try {
            outputFile.parentFile?.mkdirs()
            outputFile.delete()
            val usedNames = mutableSetOf<String>()

            ZipFile(outputFile).use { zip ->
                for (evrak in evraks) {
                    ensureActive()
                    currentName = evrak.name
                    val source = File(evrak.path)
                    if (!source.exists()) {
                        return@withContext DocumentConverter.ConversionResult.Error(
                            context.getString(R.string.error_input_file_not_found, evrak.name)
                        )
                    }

                    val parameters = ZipParameters().apply {
                        compressionMethod = CompressionMethod.DEFLATE
                        compressionLevel = CompressionLevel.ULTRA
                        fileNameInZip = uniqueEntryName(evrak.name, source.extension, usedNames)
                    }
                    zip.addFile(source, parameters)
                }
            }

            success = true
            DocumentConverter.ConversionResult.Success(outputFile)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e.printStackTrace()
            DocumentConverter.ConversionResult.Error(
                "$currentName: ${FileErrorUtils.getStandardizedErrorMessage(context, e)}"
            )
        } finally {
            if (!success) outputFile.delete()
        }
    }

    // Keeps the file extension and numbers files that share a name: "name (2).pdf"
    private fun uniqueEntryName(name: String, extension: String, usedNames: MutableSet<String>): String {
        var fileName = name.replace('/', '_').replace('\\', '_')
        if (extension.isNotEmpty() && !fileName.endsWith(".$extension", ignoreCase = true)) {
            fileName = "$fileName.$extension"
        }

        val suffix = if (extension.isEmpty()) "" else fileName.takeLast(extension.length + 1)
        val base = fileName.dropLast(suffix.length)
        var candidate = fileName
        var number = 2
        while (!usedNames.add(candidate.lowercase())) {
            candidate = "$base ($number)$suffix"
            number++
        }
        return candidate
    }
}
