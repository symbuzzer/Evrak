package com.avalibeyaz.evrak.ui

import android.content.Context
import com.avalibeyaz.evrak.R
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

object UdfToHtmlConverter {

    data class UdfSignatureInfo(
        val hasSignature: Boolean,
        val signers: List<String> = emptyList()
    )

    data class UdfBody(
        val html: String,
        val pageWidthPt: Double,
        val pageHeightPt: Double,
        val topMargin: Double,
        val bottomMargin: Double,
        val leftMargin: Double,
        val rightMargin: Double,
        val backgroundImageBase64: String? = null
    )

    data class UdfFileData(val xml: String, val backgroundImageBase64: String? = null)

    fun readUdfSignatureInfo(file: File): UdfSignatureInfo {
        return try {
            ZipFile(file).use { zip ->
                val signEntry = zip.entries().asSequence().firstOrNull {
                    !it.isDirectory && it.name.substringAfterLast('/').equals("sign.sgn", ignoreCase = true)
                } ?: return UdfSignatureInfo(hasSignature = false)

                val signBytes = zip.getInputStream(signEntry).use { it.readBytes() }
                val signers = parseSignersFromBytes(signBytes)
                UdfSignatureInfo(hasSignature = true, signers = signers)
            }
        } catch (_: Exception) {
            UdfSignatureInfo(hasSignature = false)
        }
    }

    private fun parseSignersFromBytes(bytes: ByteArray): List<String> {
        val signers = mutableListOf<String>()
        try {
            val cf = java.security.cert.CertificateFactory.getInstance("X.509")
            val certs = cf.generateCertificates(bytes.inputStream())
            for (cert in certs) {
                val x509 = cert as? java.security.cert.X509Certificate ?: continue
                if (x509.basicConstraints < 0) {
                    val cn = extractCnFromDn(x509.subjectX500Principal.name) ?: extractCnFromDn(x509.subjectDN.name)
                    if (!cn.isNullOrBlank()) {
                        signers.add(cn)
                    }
                }
            }
        } catch (_: Exception) {
        }

        if (signers.isEmpty()) {
            try {
                val text = bytes.toString(Charsets.UTF_8)
                val matches = Regex("""CN\s*=\s*([^,\r\n\t]+)""", RegexOption.IGNORE_CASE).findAll(text)
                for (match in matches) {
                    val name = match.groupValues[1].trim()
                    if (name.isNotEmpty() && !isKnownCaName(name)) {
                        signers.add(name)
                    }
                }
            } catch (_: Exception) {}
        }

        return signers.distinct()
    }

    private fun extractCnFromDn(dn: String): String? {
        val match = Regex("""(?:^|,|\s*)CN\s*=\s*"?([^,"]+)"?""", RegexOption.IGNORE_CASE).find(dn)
        return match?.groupValues?.get(1)?.trim()
    }

    private fun isKnownCaName(name: String): Boolean {
        val upper = name.uppercase()
        return upper.contains("TURKTRUST") || upper.contains("TÜRKTRUST") ||
                upper.contains("E-TUĞRA") || upper.contains("E-TUGRA") ||
                upper.contains("KAMU SM") || upper.contains("SER TİFİKA") ||
                upper.contains("SERTİFİKA") || upper.contains("HİZMETLERİ") ||
                upper.contains("HIZMETLERI") || upper.contains("ROOT") ||
                upper.contains("KÖK") || upper.contains("AUTHORITY") ||
                upper.contains("E-İMZA KANUNU")
    }

    fun readUdfFileData(file: File): UdfFileData? {
        return try {
            ZipFile(file).use { zip ->
                val contentEntry = zip.entries().asSequence().firstOrNull {
                    !it.isDirectory && it.name.substringAfterLast('/').equals("content.xml", ignoreCase = true)
                } ?: return null

                val xml = zip.getInputStream(contentEntry).use { it.readBytes().toString(Charsets.UTF_8) }

                val bgEntry = zip.entries().asSequence().firstOrNull {
                    !it.isDirectory &&
                            (it.name.endsWith(".jpg", ignoreCase = true) ||
                                    it.name.endsWith(".png", ignoreCase = true) ||
                                    it.name.contains("arkaplan", ignoreCase = true) ||
                                    it.name.contains("zemin", ignoreCase = true) ||
                                    it.name.contains("watermark", ignoreCase = true) ||
                                    it.name.contains("filigran", ignoreCase = true))
                }

                val bgBase64 = bgEntry?.let { entry ->
                    zip.getInputStream(entry).use { stream ->
                        android.util.Base64.encodeToString(stream.readBytes(), android.util.Base64.NO_WRAP)
                    }
                }

                UdfFileData(xml, bgBase64)
            }
        } catch (e: Exception) {
            null
        }
    }

    fun convertUdfToHtml(file: File, context: Context): String {
        val udfData = readUdfFileData(file) ?: return ""
        val body = UdfDocumentParser(udfData.xml, context, udfData.backgroundImageBase64).parseToHtmlBody()
        return wrapUdfHtml(
            body.html,
            body.pageWidthPt,
            body.pageHeightPt,
            body.topMargin,
            body.bottomMargin,
            body.leftMargin,
            body.rightMargin,
            body.backgroundImageBase64
        )
    }

    fun wrapUdfHtml(
        body: String,
        pageWidthPt: Double = 595.28,
        pageHeightPt: Double = 841.89,
        topMargin: Double = 56.7,
        bottomMargin: Double = 56.7,
        leftMargin: Double = 56.7,
        rightMargin: Double = 56.7,
        backgroundImageBase64: String? = null
    ): String {
        val safeBackground = backgroundImageBase64
            ?.let { sanitizeBase64(it) }
            ?.takeIf { it.isNotEmpty() }

        val bgStyle = if (safeBackground != null) {
            "background-image: url('data:image/*;base64,$safeBackground'); background-repeat: repeat; background-size: auto;"
        } else ""

        val formattedBody = if (body.contains("class=\"udf-page\"") || body.contains("class='udf-page'")) {
            body
        } else {
            "<div class=\"udf-page\">$body</div>"
        }

        return """
            <!DOCTYPE html>
            <html lang="tr">
            <head>
                <meta charset="UTF-8">
                <meta http-equiv="Content-Security-Policy" content="default-src 'none'; img-src data:; style-src 'unsafe-inline'; font-src data:">
                <meta name="viewport" content="width=${pageWidthPt.toInt()}, user-scalable=yes">
                <style>
                    @page {
                        size: ${pageWidthPt}pt ${pageHeightPt}pt;
                        margin: ${topMargin}pt ${rightMargin}pt ${bottomMargin}pt ${leftMargin}pt;
                    }
                    html { height: 100%; }
                    body {
                        min-height: 100%;
                        margin: 0;
                        padding: 0 0 40px 0;
                        background-color: #E9E9E9;
                        display: flex;
                        flex-direction: column;
                        align-items: center;
                        font-family: 'Times New Roman', 'Liberation Serif', serif;
                    }
                    .udf-page {
                        background-color: #ffffff;
                        width: ${pageWidthPt}pt;
                        min-height: ${pageHeightPt}pt;
                        margin: 16px auto;
                        padding: ${topMargin}pt ${rightMargin}pt ${bottomMargin}pt ${leftMargin}pt;
                        box-shadow: 0 4px 12px rgba(0,0,0,0.15);
                        box-sizing: border-box;
                        color: #000000;
                        word-wrap: break-word;
                        overflow-wrap: break-word;
                        overflow: hidden;
                        flex-shrink: 0;
                        $bgStyle
                    }
                    .udf-header {
                        border-bottom: 1px solid #cccccc;
                        padding-bottom: 6pt;
                        margin-bottom: 10pt;
                    }
                    .udf-footer {
                        border-top: 1px solid #cccccc;
                        padding-top: 6pt;
                        margin-top: 10pt;
                        font-size: 9pt;
                        color: #555555;
                    }
                    .udf-paragraph { 
                        margin: 0; 
                        padding: 0; 
                        white-space: pre-wrap;
                        overflow-wrap: break-word;
                        word-wrap: break-word;
                        overflow: hidden;
                        max-width: 100%;
                        box-sizing: border-box;
                    }
                    .udf-page-break { border-top: 1px dashed #bbbbbb; margin: 24pt 0; }
                    table.udf-table { border-collapse: collapse; margin: 8pt 0; width: 100%; table-layout: fixed; }
                    table.udf-table td { padding: 3pt 5.4pt; vertical-align: top; word-break: break-word; overflow-wrap: break-word; }
                    .udf-tab { 
                        display: inline-block; 
                        min-width: 14pt; 
                        max-width: 100%; 
                        white-space: pre; 
                        overflow: hidden;
                        vertical-align: bottom;
                    }
                    .udf-list-row { 
                        display: grid; 
                        width: 100%; 
                        max-width: 100%;
                        box-sizing: border-box;
                        align-items: flex-start; 
                        overflow: hidden;
                    }
                    .udf-list-marker { 
                        grid-column: 1; 
                        padding-right: 8pt; 
                        word-break: break-word; 
                        overflow-wrap: anywhere;
                        min-width: 0;
                        max-width: 100%;
                    }
                    .udf-list-content { 
                        grid-column: 2; 
                        min-width: 0; 
                        max-width: 100%;
                        overflow-wrap: anywhere; 
                        overflow: hidden;
                    }
                    .udf-verification-bar { 
                        border-top: 1px solid #333; 
                        margin-top: 24pt; 
                        padding-top: 6pt; 
                        font-size: 8pt; 
                        color: #333; 
                        text-align: center;
                    }
                    img.udf-image { max-width: 100%; height: auto; }
                    .error { text-align: center; padding: 60px; color: #e74c3c; }
                    .info { text-align: center; padding: 60px; color: #7f8c8d; }
                    
                    @media print {
                        html, body {
                            height: auto !important;
                            min-height: 0 !important;
                            margin: 0 !important;
                            padding: 0 !important;
                            background-color: #ffffff !important;
                            display: block !important;
                        }
                        .udf-page {
                            margin: 0 !important;
                            padding: 0 !important;
                            box-shadow: none !important;
                            width: 100% !important;
                            min-height: 0 !important;
                            background-color: #ffffff !important;
                            box-sizing: border-box !important;
                        }
                        .udf-page + .udf-page {
                            page-break-before: always !important;
                            break-before: page !important;
                        }
                    }
                </style>
            </head>
            <body>
                $formattedBody
            </body>
            </html>
        """.trimIndent()
    }

    private data class UdfStyle(
        val family: String? = null,
        val size: String? = null,
        val bold: Boolean = false,
        val italic: Boolean = false,
        val foreground: String? = null
    )

    private class UdfDocumentParser(
        private val xml: String,
        private val context: Context,
        private var backgroundImageBase64: String? = null
    ) {
        private var contentPool: String = ""
        private var resolverStyleName: String = "default"
        private val styles = mutableMapOf<String, UdfStyle>()
        private val numberedListCounters = mutableMapOf<String, MutableMap<Int, Int>>()
        private val dataMap = mutableMapOf<String, String>()
        private val dataRowsMap = mutableMapOf<String, MutableList<Map<String, String>>>()
        private var webId: String? = null
        private var defaultHanging: Double = 142.0

        fun parseToHtmlBody(): UdfBody {
            val factory = DocumentBuilderFactory.newInstance().apply {
                try {
                    setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
                } catch (_: Exception) {}
                isExpandEntityReferences = false
            }
            val builder = factory.newDocumentBuilder()
            val doc = builder.parse(xml.byteInputStream(Charsets.UTF_8))
            val root = doc.documentElement ?: return UdfBody("<div class='error'><p>${context.getString(R.string.udf_invalid_content)}</p></div>", 595.28, 841.89, 56.7, 56.7, 56.7, 56.7)

            var pageWidthPt = 595.28
            var pageHeightPt = 841.89
            var topMargin = 56.7
            var bottomMargin = 56.7
            var leftMargin = 56.7
            var rightMargin = 56.7

            var contentEl: Element? = null
            var propertiesEl: Element? = null
            var elementsEl: Element? = null
            var stylesEl: Element? = null
            var dataEl: Element? = null

            forEachChildElement(root) { child ->
                when (child.tagName) {
                    "content" -> contentEl = child
                    "properties" -> propertiesEl = child
                    "elements" -> elementsEl = child
                    "styles" -> stylesEl = child
                    "webID" -> webId = child.attrOrNull("id")
                    "data" -> dataEl = child
                }
            }

            contentPool = contentEl?.textContent ?: ""
            stylesEl?.let { parseStyles(it) }
            dataEl?.let { parseData(it) }

            val hangingValues = mutableListOf<Double>()
            elementsEl?.let { elements ->
                forEachChildElement(elements) { child ->
                    if (child.tagName == "paragraph") {
                        child.attrOrNull("Hanging")?.toDoubleOrNull()?.let {
                            if (it > 0) hangingValues.add(it)
                        }
                    }
                }
            }
            defaultHanging = hangingValues.groupBy { it }.maxByOrNull { it.value.size }?.key ?: 142.0

            propertiesEl?.let { props ->
                if (backgroundImageBase64 == null) {
                    backgroundImageBase64 = props.attrOrNull("backgroundImageData") ?: props.attrOrNull("arkaplanResmi")
                }

                forEachChildElement(props) { child ->
                    if (child.tagName == "pageFormat") {
                        val orientation = child.attrOrNull("paperOrientation")
                        val w = 595.28
                        val h = 841.89

                        if (orientation == "0" || orientation == "2") {
                            pageWidthPt = h
                            pageHeightPt = w
                        } else {
                            pageWidthPt = w
                            pageHeightPt = h
                        }

                        child.attrOrNull("topMargin")?.toDoubleOrNull()?.let { topMargin = it }
                        child.attrOrNull("bottomMargin")?.toDoubleOrNull()?.let { bottomMargin = it }
                        child.attrOrNull("leftMargin")?.toDoubleOrNull()?.let { leftMargin = it }
                        child.attrOrNull("rightMargin")?.toDoubleOrNull()?.let { rightMargin = it }

                        if (backgroundImageBase64 == null) {
                            backgroundImageBase64 = child.attrOrNull("backgroundImageData") ?: child.attrOrNull("arkaplanResmi")
                        }
                    } else if (child.tagName == "backgroundImageData" || child.tagName == "arkaplanResmi") {
                        if (backgroundImageBase64 == null) {
                            backgroundImageBase64 = child.textContent.trim()
                        }
                    }
                }
            }

            val pagesHtml = mutableListOf<String>()
            val currentPageSb = StringBuilder()

            elementsEl?.let { elements ->
                resolverStyleName = elements.attrOrNull("resolver") ?: "default"
                forEachChildElement(elements) { child ->
                    if (child.tagName == "page-break") {
                        if (currentPageSb.isNotEmpty()) {
                            pagesHtml.add(currentPageSb.toString())
                            currentPageSb.clear()
                        }
                        val inner = renderContainerChildren(child)
                        if (inner.isNotEmpty()) {
                            currentPageSb.append(inner)
                        }
                    } else {
                        currentPageSb.append(renderStructuralElement(child))
                    }
                }
                if (currentPageSb.isNotEmpty()) {
                    pagesHtml.add(currentPageSb.toString())
                }
            }

            if (pagesHtml.isEmpty()) {
                pagesHtml.add("<div class='info'><p>${context.getString(R.string.udf_no_content)}</p></div>")
            }

            webId?.let {
                val lastIdx = pagesHtml.size - 1
                val lastPageContent = pagesHtml[lastIdx]
                val verificationBar = "<div class='udf-verification-bar'>" +
                        context.getString(R.string.udf_verification_bar, htmlEscape(it)) +
                        "</div>"
                pagesHtml[lastIdx] = lastPageContent + verificationBar
            }

            val fullBodySb = StringBuilder()
            for (pageHtml in pagesHtml) {
                fullBodySb.append("<div class=\"udf-page\">").append(pageHtml).append("</div>")
            }

            return UdfBody(fullBodySb.toString(), pageWidthPt, pageHeightPt, topMargin, bottomMargin, leftMargin, rightMargin, backgroundImageBase64)
        }

        private fun parseStyles(stylesEl: Element) {
            forEachChildElement(stylesEl) { styleEl ->
                if (styleEl.tagName != "style") return@forEachChildElement
                val name = styleEl.attrOrNull("name") ?: return@forEachChildElement
                styles[name] = UdfStyle(
                    family = styleEl.attrOrNull("family"),
                    size = styleEl.attrOrNull("size"),
                    bold = styleEl.attrOrNull("bold")?.toBoolean() ?: false,
                    italic = styleEl.attrOrNull("italic")?.toBoolean() ?: false,
                    foreground = colorToHex(styleEl.attrOrNull("foreground"))
                )
            }
        }

        private fun parseData(dataEl: Element) {
            fun collectLeafNodes(parent: Element, map: MutableMap<String, String>) {
                val children = parent.childNodes
                var hasElementChild = false
                for (i in 0 until children.length) {
                    val child = children.item(i)
                    if (child.nodeType == Node.ELEMENT_NODE) {
                        hasElementChild = true
                        collectLeafNodes(child as Element, map)
                    }
                }
                if (!hasElementChild) {
                    val key = parent.tagName
                    val value = parent.textContent?.trim() ?: ""
                    if (value.isNotEmpty()) {
                        map[key] = value
                    }
                }
            }

            fun traverse(el: Element) {
                val rowName = el.attrOrNull("rowName")
                if (!rowName.isNullOrEmpty()) {
                    val rowMap = mutableMapOf<String, String>()
                    collectLeafNodes(el, rowMap)
                    if (rowMap.isNotEmpty()) {
                        dataRowsMap.getOrPut(rowName) { mutableListOf() }.add(rowMap)
                        rowMap.forEach { (k, v) ->
                            if (!dataMap.containsKey(k)) dataMap[k] = v
                        }
                    }
                }

                val children = el.childNodes
                for (i in 0 until children.length) {
                    val child = children.item(i)
                    if (child.nodeType == Node.ELEMENT_NODE) {
                        traverse(child as Element)
                    }
                }
            }

            traverse(dataEl)
            collectLeafNodes(dataEl, dataMap)
        }

        private fun defaultStyle(): UdfStyle =
            styles[resolverStyleName] ?: styles["default"] ?: UdfStyle(
                family = "Times New Roman",
                size = "11",
                foreground = "#000000"
            )

        private fun renderStructuralElement(
            el: Element,
            dataScope: Map<String, String>? = null
        ): String {
            return try {
                when (el.tagName) {
                    "header" -> "<div class=\"udf-header\">${renderContainerChildren(el, dataScope)}</div>"
                    "footer" -> "<div class=\"udf-footer\">${renderContainerChildren(el, dataScope)}</div>"
                    "paragraph" -> renderParagraph(el, dataScope)
                    "table" -> renderTable(el, dataScope)
                    "page-break" -> {
                        renderContainerChildren(el, dataScope)
                    }
                    else -> ""
                }
            } catch (e: Exception) {
                ""
            }
        }

        private fun renderContainerChildren(
            el: Element,
            dataScope: Map<String, String>? = null
        ): String {
            val sb = StringBuilder()
            forEachChildElement(el) { child ->
                sb.append(renderStructuralElement(child, dataScope))
            }
            return sb.toString()
        }

        private fun parseTabStops(p: Element): List<Double> {
            val tabSetAttr = p.attrOrNull("TabSet")
            if (!tabSetAttr.isNullOrBlank()) {
                val parsed = tabSetAttr.split(",")
                    .mapNotNull { token ->
                        val parts = token.trim().split(":")
                        parts.firstOrNull()?.toDoubleOrNull()
                    }
                    .filter { it > 0 }
                if (parsed.isNotEmpty()) return parsed.sorted()
            }
            return (1..13).map { it * 36.0 }
        }

        private fun renderParagraph(
            p: Element,
            dataScope: Map<String, String>? = null
        ): String {
            val style = StringBuilder()
            when (p.attrOrNull("Alignment")) {
                "1" -> style.append("text-align:center;")
                "2" -> style.append("text-align:right;")
                "3" -> style.append("text-align:justify; text-justify:inter-word; text-align-last:left;")
                else -> style.append("text-align:left;")
            }

            val leftIndentAttr = p.attrOrNull("LeftIndent")?.toDoubleOrNull() ?: 0.0
            if (leftIndentAttr > 0) style.append("padding-left:${leftIndentAttr}pt;")
            p.attrOrNull("RightIndent")?.toDoubleOrNull()?.let { if (it > 0) style.append("margin-right:${it}pt;") }
            p.attrOrNull("FirstLineIndent")?.toDoubleOrNull()?.let { style.append("text-indent:${it}pt;") }
            p.attrOrNull("SpaceAbove")?.toDoubleOrNull()?.let { if (it > 0) style.append("margin-top:${it}pt;") }
            p.attrOrNull("SpaceBelow")?.toDoubleOrNull()?.let { if (it > 0) style.append("margin-bottom:${it}pt;") }
            p.attrOrNull("LineSpacing")?.toDoubleOrNull()?.let {
                val ls = if (it <= 0.0) 1.15 else 1.0 + it
                style.append("line-height:$ls;")
            }

            val listLevel = p.attrOrNull("ListLevel")?.toIntOrNull() ?: 1
            val secListType = p.attrOrNull("SecListTypeLevel$listLevel")
            val isNumbered = p.attrOrNull("Numbered")?.toBoolean() == true
            val isBulleted = p.attrOrNull("Bulleted")?.toBoolean() == true || secListType?.startsWith("BULLET_TYPE_") == true
            val hangingAttr = p.attrOrNull("Hanging")?.toDoubleOrNull() ?: 0.0

            var hasEarlyTab = false
            var charCount = 0
            forEachChildElement(p) { child ->
                if (hasEarlyTab) return@forEachChildElement
                if (child.tagName == "tab") {
                    if (charCount < 60) hasEarlyTab = true
                }
                if (child.tagName == "content") {
                    val text = extractText(child)
                    val tabIdx = text.indexOf('\t')
                    if (tabIdx >= 0 && (charCount + tabIdx) < 60) {
                        hasEarlyTab = true
                    }
                    charCount += text.length
                }
            }

            val tabStops = parseTabStops(p)
            val tabState = TabState(tabStops)

            if (isNumbered || isBulleted || hangingAttr > 0 || (hasEarlyTab && p.attrOrNull("Alignment") != "1")) {
                val marker: String
                val markerWidth: Double
                var body: String

                if (isNumbered || isBulleted) {
                    val listId = p.attrOrNull("ListId") ?: "default"
                    val levelCounters = numberedListCounters.getOrPut(listId) { mutableMapOf() }

                    marker = if (isBulleted) {
                        htmlEscape(bulletMarker(secListType ?: p.attrOrNull("BulletType")))
                    } else {
                        val n = (levelCounters[listLevel] ?: 0) + 1
                        levelCounters[listLevel] = n

                        val levelsToRemove = levelCounters.keys.filter { it > listLevel }
                        levelsToRemove.forEach { levelCounters.remove(it) }

                        htmlEscape(numberMarker(n, secListType ?: p.attrOrNull("NumberType")))
                    }

                    markerWidth = 25.0
                    val effectivePadding = (leftIndentAttr - markerWidth).coerceAtLeast(0.0)

                    style.setLength(0)
                    when (p.attrOrNull("Alignment")) {
                        "1" -> style.append("text-align:center;")
                        "2" -> style.append("text-align:right;")
                        "3" -> style.append("text-align:justify; text-justify:inter-word; text-align-last:left;")
                        else -> style.append("text-align:left;")
                    }
                    if (effectivePadding > 0) style.append("padding-left:${effectivePadding}pt;")
                    p.attrOrNull("RightIndent")?.toDoubleOrNull()?.let { if (it > 0) style.append("margin-right:${it}pt;") }
                    p.attrOrNull("FirstLineIndent")?.toDoubleOrNull()?.let { style.append("text-indent:${it}pt;") }
                    p.attrOrNull("SpaceAbove")?.toDoubleOrNull()?.let { if (it > 0) style.append("margin-top:${it}pt;") }
                    p.attrOrNull("SpaceBelow")?.toDoubleOrNull()?.let { if (it > 0) style.append("margin-bottom:${it}pt;") }
                    p.attrOrNull("LineSpacing")?.toDoubleOrNull()?.let {
                        val ls = if (it <= 0.0) 1.15 else 1.0 + it
                        style.append("line-height:$ls;")
                    }

                    val inner = StringBuilder()
                    forEachChildElement(p) { child -> inner.append(renderInlineElement(child, dataScope, tabState)) }
                    body = if (inner.isEmpty()) "&nbsp;" else inner.toString()
                } else {
                    val split = renderParagraphWithHangingSplit(p, dataScope, tabState)
                    if (split != null) {
                        marker = split.first
                        val plainMarker = marker.replace(Regex("<[^>]*>"), "").replace("&nbsp;", "").trim()
                        val isIndentOnly = plainMarker.isEmpty()

                        markerWidth = if (isIndentOnly) 28.0
                        else if (hangingAttr > 0) hangingAttr
                        else defaultHanging
                        body = if (split.second.isEmpty()) "&nbsp;" else split.second
                    } else {
                        val inner = StringBuilder()
                        forEachChildElement(p) { child -> inner.append(renderInlineElement(child, dataScope, tabState)) }
                        var innerStr = inner.toString()
                        if (innerStr.isEmpty()) innerStr = "&nbsp;"
                        if (hangingAttr > 0) {
                            return "<div class=\"udf-paragraph\" style=\"$style padding-left:${hangingAttr}pt; text-indent:-${hangingAttr}pt;\">$innerStr</div>"
                        }
                        return "<div class=\"udf-paragraph\" style=\"$style\">$innerStr</div>"
                    }
                }

                if (body.isEmpty()) body = "&nbsp;"
                val gridCols = "${markerWidth}pt minmax(0, 1fr)"
                return "<div class=\"udf-paragraph\" style=\"$style\"><div class=\"udf-list-row\" style=\"grid-template-columns: $gridCols;\"><div class=\"udf-list-marker\">$marker&nbsp;</div><div class=\"udf-list-content\">$body</div></div></div>"
            }

            val innerSb = StringBuilder()
            forEachChildElement(p) { child ->
                innerSb.append(renderInlineElement(child, dataScope, tabState))
            }

            var inner = innerSb.toString()
            if (inner.isEmpty()) inner = "&nbsp;"

            return "<div class=\"udf-paragraph\" style=\"$style\">$inner</div>"
        }

        private class TabState(val tabStops: List<Double>) {
            var currentPosPt = 0.0

            fun nextTabHtml(): String {
                val targetPos = tabStops.firstOrNull { it > currentPosPt + 2.0 }
                val width: Double
                if (targetPos != null) {
                    width = (targetPos - currentPosPt).coerceIn(14.0, 480.0)
                    currentPosPt = targetPos
                } else {
                    val nextPos = ((currentPosPt / 36.0).toInt() + 1) * 36.0
                    width = (nextPos - currentPosPt).coerceIn(14.0, 100.0)
                    currentPosPt = nextPos
                }
                return "<span class=\"udf-tab\" style=\"display:inline-block; width:${width}pt;\">&nbsp;</span>"
            }

            fun addTextLength(len: Int) {
                currentPosPt += len * 6.0
            }
        }

        private fun renderParagraphWithHangingSplit(
            p: Element,
            dataScope: Map<String, String>?,
            tabState: TabState
        ): Pair<String, String>? {
            val before = StringBuilder()
            val after = StringBuilder()
            var splitDone = false

            forEachChildElement(p) { child ->
                if (!splitDone) {
                    if (child.tagName == "tab") {
                        splitDone = true
                        return@forEachChildElement
                    }
                    if (child.tagName == "content") {
                        val text = extractText(child)
                        val tabIndex = text.indexOf('\t')
                        if (tabIndex >= 0) {
                            val styleStr = contentRunStyle(child)
                            val preText = text.substring(0, tabIndex).trimEnd('\t', ' ')

                            var postStart = tabIndex
                            while (postStart < text.length && (text[postStart] == '\t' || text[postStart] == ' ')) postStart++
                            val postText = text.substring(postStart)

                            if (preText.isNotEmpty()) {
                                before.append("<span style=\"$styleStr\">${htmlEscape(preText)}</span>")
                            }
                            if (postText.isNotEmpty()) {
                                val trimmedPostText = postText.trim('\n', '\r')
                                after.append("<span style=\"$styleStr\">${htmlEscape(trimmedPostText)}</span>")
                            }
                            splitDone = true
                            return@forEachChildElement
                        }
                    }
                }
                if (splitDone) {
                    after.append(renderInlineElement(child, dataScope, tabState))
                } else {
                    before.append(renderInlineElement(child, dataScope, tabState))
                }
            }

            return if (splitDone) Pair(before.toString(), after.toString()) else null
        }

        private fun numberMarker(n: Int, type: String?): String = when (type) {
            "NUMBER_TYPE_NUMBER_PARENTHESIS" -> "$n)"
            "NUMBER_TYPE_CHAR_SMALL_DOT" -> "${toAlpha(n, false)}."
            "NUMBER_TYPE_CHAR_SMALL_PARENTHESIS" -> "${toAlpha(n, false)})"
            "NUMBER_TYPE_CHAR_BIG_DOT" -> "${toAlpha(n, true)}."
            "NUMBER_TYPE_CHAR_BIG_PARENTHESIS" -> "${toAlpha(n, true)})"
            "NUMBER_TYPE_ROMAN_SMALL_DOT" -> "${toRoman(n).lowercase()}."
            "NUMBER_TYPE_ROMAN_SMALL_PARENTHESIS" -> "${toRoman(n).lowercase()})"
            "NUMBER_TYPE_ROMAN_BIG_DOT" -> "${toRoman(n).uppercase()}."
            "NUMBER_TYPE_ROMAN_BIG_PARENTHESIS" -> "${toRoman(n).uppercase()})"
            else -> "$n."
        }

        private fun bulletMarker(type: String?): String = when (type) {
            "BULLET_TYPE_RECTANGLE" -> "\u25A0"
            "BULLET_TYPE_ARROW" -> "\u27A4"
            "BULLET_TYPE_DIAMOND" -> "\u25C6"
            "BULLET_TYPE_DIAMOND_2" -> "\u25CA"
            "BULLET_TYPE_TRIANGLE" -> "\u25B2"
            "BULLET_TYPE_RECTANGLE_D" -> "\u25A1"
            else -> "\u2022"
        }

        private fun toAlpha(n: Int, upper: Boolean): String {
            var num = n
            val sb = StringBuilder()
            while (num > 0) {
                val rem = (num - 1) % 26
                sb.insert(0, ('a' + rem))
                num = (num - 1) / 26
            }
            return if (upper) sb.toString().uppercase() else sb.toString()
        }

        private fun toRoman(n: Int): String {
            if (n <= 0) return n.toString()
            val numerals = listOf(
                1000 to "M", 900 to "CM", 500 to "D", 400 to "CD",
                100 to "C", 90 to "XC", 50 to "L", 40 to "XL",
                10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I"
            )
            var num = n
            val sb = StringBuilder()
            for ((value, symbol) in numerals) {
                while (num >= value) {
                    sb.append(symbol)
                    num -= value
                }
            }
            return sb.toString()
        }

        private fun renderInlineElement(
            el: Element,
            dataScope: Map<String, String>? = null,
            tabState: TabState? = null
        ): String {
            return try {
                when (el.tagName) {
                    "content" -> renderContentRun(el, tabState)
                    "image" -> renderImage(el)
                    "tab" -> tabState?.nextTabHtml() ?: "<span class=\"udf-tab\">&nbsp;</span>"
                    "space" -> htmlEscape(extractText(el)).ifEmpty { "&nbsp;" }
                    "field" -> renderFieldRun(el, dataScope, tabState)
                    else -> ""
                }
            } catch (e: Exception) {
                ""
            }
        }

        private fun contentRunStyle(el: Element): String {
            val runStyle = StringBuilder()
            val family = el.attrOrNull("family") ?: defaultStyle().family
            val size = el.attrOrNull("size") ?: defaultStyle().size

            family?.let { rawFamily ->
                val safeFamily = sanitizeFontFamily(rawFamily)
                if (safeFamily.isNotEmpty()) {
                    val fontStack = when {
                        safeFamily.equals("Arial", true) -> "Arial, 'Liberation Sans', Helvetica, sans-serif"
                        safeFamily.equals("Times New Roman", true) -> "'Times New Roman', 'Liberation Serif', serif"
                        else -> "'$safeFamily', 'Liberation Serif', serif"
                    }
                    runStyle.append("font-family:$fontStack;")
                }
            }
            size?.toDoubleOrNull()?.let { runStyle.append("font-size:${it}pt;") }
            if (el.attrOrNull("bold")?.toBoolean() == true) runStyle.append("font-weight:bold;")
            if (el.attrOrNull("italic")?.toBoolean() == true) runStyle.append("font-style:italic;")
            if (el.attrOrNull("underline")?.toBoolean() == true) runStyle.append("text-decoration:underline;")
            (colorToHex(el.attrOrNull("foreground")) ?: defaultStyle().foreground)?.let {
                runStyle.append("color:$it;")
            }
            colorToHex(el.attrOrNull("background"))?.let {
                if (it != "#FFFFFF") runStyle.append("background-color:$it;")
            }
            return runStyle.toString()
        }

        private fun renderTextWithTabs(text: String, styleStr: String, tabState: TabState? = null): String {
            if (text.isEmpty()) return ""
            val cleanText = text.trim('\n', '\r')
            if (cleanText.isEmpty()) return ""

            val out = StringBuilder()
            val chunk = StringBuilder()
            var i = 0

            val isUnderlined = styleStr.contains("text-decoration:underline")

            fun flushChunk() {
                if (chunk.isNotEmpty()) {
                    val str = chunk.toString()
                    val escaped = htmlEscape(str)
                    if (isUnderlined && str.isBlank()) {
                        out.append("<span style=\"$styleStr display:inline-block; max-width:100%; vertical-align:bottom;\">$escaped</span>")
                    } else {
                        out.append("<span style=\"$styleStr\">$escaped</span>")
                    }
                    tabState?.addTextLength(str.length)
                    chunk.clear()
                }
            }

            while (i < cleanText.length) {
                if (cleanText[i] == '\t') {
                    flushChunk()
                    val tabHtml = tabState?.nextTabHtml() ?: "<span class=\"udf-tab\">&nbsp;</span>"
                    if (isUnderlined) {
                        out.append("<span style=\"$styleStr display:inline-block; max-width:100%; vertical-align:bottom;\">$tabHtml</span>")
                    } else {
                        out.append(tabHtml)
                    }
                    i++
                } else {
                    chunk.append(cleanText[i])
                    i++
                }
            }
            flushChunk()
            return out.toString()
        }

        private fun renderContentRun(el: Element, tabState: TabState? = null): String {
            val text = extractText(el)
            if (text.isEmpty() || text == "\u200B") return ""
            return renderTextWithTabs(text, contentRunStyle(el), tabState)
        }

        private fun renderFieldRun(
            el: Element,
            dataScope: Map<String, String>? = null,
            tabState: TabState? = null
        ): String {
            val fieldName = el.attrOrNull("fieldName") ?: el.attrOrNull("name") ?: ""
            val mappedValue = dataScope?.get(fieldName) ?: dataMap[fieldName]
            if (!mappedValue.isNullOrEmpty() && mappedValue != fieldName) {
                return renderTextWithTabs(mappedValue, contentRunStyle(el), tabState)
            }
            val valueAttr = el.attrOrNull("value")
            if (!valueAttr.isNullOrEmpty() && valueAttr != fieldName) {
                return renderTextWithTabs(valueAttr, contentRunStyle(el), tabState)
            }
            val defaultAttr = el.attrOrNull("default")
            if (!defaultAttr.isNullOrEmpty() && defaultAttr != fieldName) {
                return renderTextWithTabs(defaultAttr, contentRunStyle(el), tabState)
            }
            val poolText = extractText(el)
            if (poolText.isNotEmpty() && poolText != "\u200B" && poolText != fieldName) {
                return renderTextWithTabs(poolText, contentRunStyle(el), tabState)
            }
            val fallback = valueAttr ?: defaultAttr ?: mappedValue ?: poolText.takeIf { it.isNotEmpty() } ?: "[$fieldName]"
            return renderTextWithTabs(fallback, contentRunStyle(el), tabState)
        }

        private fun renderImage(el: Element): String {
            val rawData = el.attrOrNull("imageData") ?: return ""
            val data = sanitizeBase64(rawData)
            if (data.isEmpty()) return ""
            val width = el.attrOrNull("width")?.toDoubleOrNull()
            val height = el.attrOrNull("height")?.toDoubleOrNull()
            val style = StringBuilder()
            width?.let { style.append("width:${it}pt;") }
            height?.let { style.append("height:${it}pt;") }
            return "<img class=\"udf-image\" style=\"$style\" src=\"data:image/*;base64,$data\" />"
        }

        private fun calculateCellWidthPercentages(cells: List<Element>, spans: List<Double>): List<Double> {
            if (cells.isEmpty()) return emptyList()

            val cellSpans = mutableListOf<Double>()
            var spanIdx = 0

            for (cell in cells) {
                val colspan = cell.attrOrNull("colspan")?.toIntOrNull() ?: 1
                var sumSpan = 0.0
                if (spans.isNotEmpty()) {
                    for (k in 0 until colspan) {
                        val idx = spanIdx + k
                        if (idx < spans.size) {
                            sumSpan += spans[idx]
                        } else if (spans.isNotEmpty()) {
                            sumSpan += spans.last()
                        } else {
                            sumSpan += 1.0
                        }
                    }
                    spanIdx += colspan
                } else {
                    sumSpan = colspan.toDouble()
                }
                cellSpans.add(sumSpan)
            }

            val totalSpan = cellSpans.sum().takeIf { it > 0 } ?: 1.0
            return cellSpans.map { (it / totalSpan) * 100.0 }
        }

        private fun renderTable(
            table: Element,
            dataScope: Map<String, String>? = null
        ): String {
            val hasBorder = table.attrOrNull("border") != "borderNone"
            val tableSpans = table.attrOrNull("columnSpans")
                ?.split(",")
                ?.mapNotNull { it.trim().toDoubleOrNull() }
                ?: emptyList()

            val rowsHtml = StringBuilder()
            forEachChildElement(table) { rowEl ->
                if (rowEl.tagName == "row") {
                    rowsHtml.append(renderRow(rowEl, tableSpans, hasBorder, dataScope))
                }
            }

            return "<table class=\"udf-table\"><tbody>$rowsHtml</tbody></table>"
        }

        private fun renderRow(
            row: Element,
            tableSpans: List<Double>,
            tableHasBorder: Boolean,
            dataScope: Map<String, String>? = null
        ): String {
            val rowStyle = StringBuilder()
            row.attrOrNull("height")?.toDoubleOrNull()?.let {
                if (it > 0) {
                    val heightPt = if (it > 100) it / 100.0 else it
                    rowStyle.append("height:${heightPt}pt;")
                }
            }
            val isHeaderRow = row.attrOrNull("rowType") == "headerRow"
            val isDataRow = row.attrOrNull("rowType") == "dataRow"
            val rowName = row.attrOrNull("rowName")

            val rowSpans = row.attrOrNull("columnSpans")
                ?.split(",")
                ?.mapNotNull { it.trim().toDoubleOrNull() }
                ?.takeIf { it.isNotEmpty() }
                ?: tableSpans

            val cells = mutableListOf<Element>()
            forEachChildElement(row) { child ->
                if (child.tagName == "cell") {
                    cells.add(child)
                }
            }

            if (cells.isEmpty()) return ""

            val cellWidthPcts = calculateCellWidthPercentages(cells, rowSpans)

            fun renderRowWithScope(scope: Map<String, String>?): String {
                val cellsHtml = StringBuilder()
                cells.forEachIndexed { idx, cellEl ->
                    val pct = cellWidthPcts.getOrNull(idx)
                    cellsHtml.append(renderCell(cellEl, isHeaderRow, tableHasBorder, pct, scope))
                }
                return "<tr style=\"$rowStyle\">$cellsHtml</tr>"
            }

            val repeatingRows = if (isDataRow && !rowName.isNullOrEmpty()) dataRowsMap[rowName] else null
            if (!repeatingRows.isNullOrEmpty()) {
                val sb = StringBuilder()
                repeatingRows.forEach { rowData ->
                    sb.append(renderRowWithScope(rowData))
                }
                return sb.toString()
            } else {
                return renderRowWithScope(dataScope)
            }
        }

        private fun renderCell(
            cell: Element,
            isHeaderRow: Boolean,
            tableHasBorder: Boolean,
            widthPct: Double?,
            dataScope: Map<String, String>? = null
        ): String {
            val style = StringBuilder()

            if (widthPct != null && widthPct > 0) {
                style.append("width:${String.format(java.util.Locale.US, "%.2f", widthPct)}%;")
            }

            when (cell.attrOrNull("align")) {
                "vcenter" -> style.append("vertical-align:middle;")
                "bottom" -> style.append("vertical-align:bottom;")
                else -> style.append("vertical-align:top;")
            }

            colorToHex(cell.attrOrNull("fillColor"))?.let { hex ->
                if (hex != "#FFFFFF") style.append("background-color:$hex;")
            }

            val cellBorderAttr = cell.attrOrNull("border")
            val effectiveHasBorder = if (cellBorderAttr != null) {
                cellBorderAttr != "borderNone"
            } else {
                tableHasBorder
            }

            if (effectiveHasBorder) {
                val spec = cell.attrOrNull("borderSpec")?.toIntOrNull() ?: 15
                val width = cell.attrOrNull("borderWidth")?.toDoubleOrNull() ?: 1.0
                val cssBorderStyle = when (cell.attrOrNull("borderStyle")) {
                    "borderStyle-dotted" -> "dotted"
                    "borderStyle-dashed" -> "dashed"
                    "borderStyle-double" -> "double"
                    else -> "solid"
                }
                val color = colorToHex(cell.attrOrNull("borderColor")) ?: "#000000"
                val edge = "${width}pt $cssBorderStyle $color;"
                if (spec and 1 != 0) style.append("border-top:$edge")
                if (spec and 2 != 0) style.append("border-right:$edge")
                if (spec and 4 != 0) style.append("border-bottom:$edge")
                if (spec and 8 != 0) style.append("border-left:$edge")
            }

            if (isHeaderRow) style.append("font-weight:bold;")
            val colspan = cell.attrOrNull("colspan")?.toIntOrNull() ?: 1
            val colspanAttr = if (colspan > 1) " colspan=\"$colspan\"" else ""

            val inner = StringBuilder()
            forEachChildElement(cell) { child ->
                inner.append(renderStructuralElement(child, dataScope))
            }

            return "<td$colspanAttr style=\"$style\">$inner</td>"
        }

        private fun extractText(el: Element): String {
            val start = el.attrOrNull("startOffset")?.toIntOrNull() ?: return ""
            val length = el.attrOrNull("length")?.toIntOrNull() ?: return ""
            if (start < 0 || length <= 0 || start >= contentPool.length) return ""
            val end = (start + length).coerceAtMost(contentPool.length)
            if (end <= start) return ""
            return contentPool.substring(start, end).replace("\r\n", "\n").replace("\r", "\n")
        }
    }

    private fun Element.attrOrNull(name: String): String? {
        if (!hasAttribute(name)) return null
        val v = getAttribute(name)
        return v.ifBlank { null }
    }

    private inline fun forEachChildElement(parent: Element, action: (Element) -> Unit) {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType == Node.ELEMENT_NODE) {
                action(node as Element)
            }
        }
    }

    private fun colorToHex(value: String?): String? {
        if (value.isNullOrBlank()) return null
        return try {
            val v = value.trim().toLong()
            val rgb = (v and 0xFFFFFFL).toInt()
            String.format("#%06X", rgb)
        } catch (e: NumberFormatException) {
            null
        }
    }

    private fun htmlEscape(text: String): String {
        return text
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
            .replace("'", "&#39;")
    }

    private fun sanitizeBase64(value: String): String {
        val sb = StringBuilder(value.length)
        for (c in value) {
            if ((c in 'A'..'Z') || (c in 'a'..'z') || (c in '0'..'9') || c == '+' || c == '/' || c == '=' || c == '-' || c == '_') {
                sb.append(c)
            }
        }
        return sb.toString()
    }

    private fun sanitizeFontFamily(value: String): String {
        val sb = StringBuilder(value.length)
        for (c in value) {
            if (c.isLetterOrDigit() || c == ' ' || c == '-' || c == '_' || c == '.') {
                sb.append(c)
            }
        }
        return sb.toString().trim()
    }
}