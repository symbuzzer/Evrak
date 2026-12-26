package com.avalibeyaz.evrak.ui

import android.content.Context
import java.io.File

interface DocumentFormat {
    fun signature(file: File): UdfToHtmlConverter.UdfSignatureInfo =
        UdfToHtmlConverter.UdfSignatureInfo(hasSignature = false)

    fun toHtml(file: File, context: Context): String

    fun save(file: File, blocksJson: String): Boolean

    companion object {
        fun of(file: File): DocumentFormat =
            if (file.extension.equals("docx", true)) DocxFormat else UdfFormat
    }
}

object UdfFormat : DocumentFormat {
    override fun signature(file: File) = UdfToHtmlConverter.readUdfSignatureInfo(file)

    override fun toHtml(file: File, context: Context) = UdfToHtmlConverter.convertUdfToHtml(file, context)

    override fun save(file: File, blocksJson: String) = UdfToHtmlConverter.updateUdfFileWithBlocks(file, blocksJson)
}

object DocxFormat : DocumentFormat {
    override fun toHtml(file: File, context: Context) = DocxHtml.toHtml(file)

    override fun save(file: File, blocksJson: String) = DocxHtml.save(file, blocksJson)
}
