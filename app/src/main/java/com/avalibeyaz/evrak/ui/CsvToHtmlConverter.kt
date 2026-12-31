package com.avalibeyaz.evrak.ui

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

object CsvToHtmlConverter {

    private val delimiters = charArrayOf(';', '\t', ',', '|')
    private const val SAMPLE_ROWS = 100

    fun convert(inputFile: File, outputFile: File) {
        var text = decode(inputFile.readBytes())
        var delimiter: Char? = null

        val firstLine = text.substringBefore('\n').trimEnd('\r')
        if (firstLine.length == 5 && firstLine.startsWith("sep=", ignoreCase = true)) {
            delimiter = firstLine[4]
            text = text.substringAfter('\n', "")
        }

        val rows = parse(text, delimiter ?: detectDelimiter(text))
        val columnCount = rows.maxOfOrNull { it.size } ?: 0

        outputFile.parentFile?.mkdirs()
        outputFile.bufferedWriter(Charsets.UTF_8).use { out ->
            out.write("<!DOCTYPE html><html><head><meta charset=\"UTF-8\"></head><body><table>")
            for (row in rows) {
                out.write("<tr>")
                for (i in 0 until columnCount) {
                    out.write("<td>")
                    val cell = row.getOrElse(i) { "" }
                    out.write(if (cell.isEmpty()) "&nbsp;" else escape(cell))
                    out.write("</td>")
                }
                out.write("</tr>")
            }
            out.write("</table></body></html>")
        }
    }

    internal fun decode(bytes: ByteArray): String {
        fun startsWith(vararg bom: Int) =
            bytes.size >= bom.size && bom.indices.all { bytes[it] == bom[it].toByte() }

        fun decodeFrom(offset: Int, charset: Charset) = String(bytes, offset, bytes.size - offset, charset)

        return when {
            startsWith(0xEF, 0xBB, 0xBF) -> decodeFrom(3, Charsets.UTF_8)
            startsWith(0xFF, 0xFE) -> decodeFrom(2, Charsets.UTF_16LE)
            startsWith(0xFE, 0xFF) -> decodeFrom(2, Charsets.UTF_16BE)
            else -> try {
                Charsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes))
                    .toString()
            } catch (_: CharacterCodingException) {
                decodeFrom(0, Charset.forName("windows-1254"))
            }
        }
    }

    internal fun detectDelimiter(text: String): Char {
        var best = delimiters[0]
        var bestScore = 0.0
        for (candidate in delimiters) {
            val rows = parse(text, candidate, SAMPLE_ROWS).filter { row -> row.any { it.isNotEmpty() } }
            if (rows.isEmpty()) continue
            val common = rows.map { it.size }
                .filter { it > 1 }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?: continue
            val score = common.value.toDouble() / rows.size
            if (score > bestScore) {
                best = candidate
                bestScore = score
            }
        }
        return best
    }

    internal fun parse(text: String, delimiter: Char, maxRows: Int = Int.MAX_VALUE): List<List<String>> {
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var i = 0

        fun endField() {
            row.add(field.toString())
            field.setLength(0)
        }

        fun endRow() {
            endField()
            rows.add(row)
            row = ArrayList()
        }

        while (i < text.length && rows.size < maxRows) {
            val c = text[i]
            if (quoted) {
                if (c != '"') {
                    field.append(c)
                } else if (i + 1 < text.length && text[i + 1] == '"') {
                    field.append('"')
                    i++
                } else {
                    quoted = false
                }
            } else {
                when {
                    c == '"' && field.isEmpty() -> quoted = true
                    c == delimiter -> endField()
                    c == '\r' || c == '\n' -> {
                        endRow()
                        if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (rows.size < maxRows && (field.isNotEmpty() || row.isNotEmpty())) endRow()
        return rows
    }

    private fun escape(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\r\n", "\n")
        .replace("\n", "<br>")
}
