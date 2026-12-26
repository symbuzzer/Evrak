package com.avalibeyaz.evrak.ui

import android.content.Context
import com.avalibeyaz.evrak.R
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.File
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

object UdfToHtmlConverter {

    data class UdfSignatureDetail(
        val name: String,
        val subject: String,
        val issuer: String,
        val serialNumber: String,
        val notBefore: String,
        val notAfter: String,
        val signatureAlgorithm: String,
        val version: String,
        val publicKeyAlgorithm: String,
        val rawInfo: String = ""
    )

    data class UdfSignatureInfo(
        val hasSignature: Boolean,
        val signers: List<String> = emptyList(),
        val signatureDetails: List<UdfSignatureDetail> = emptyList()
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
                val details = parseSignatureDetailsFromBytes(signBytes)
                val signers = details.map { it.name }
                UdfSignatureInfo(hasSignature = true, signers = signers, signatureDetails = details)
            }
        } catch (_: Exception) {
            UdfSignatureInfo(hasSignature = false)
        }
    }

    private fun parseSignersFromBytes(bytes: ByteArray): List<String> {
        return parseSignatureDetailsFromBytes(bytes).map { it.name }
    }

    private fun parseSignatureDetailsFromBytes(bytes: ByteArray): List<UdfSignatureDetail> {
        val details = mutableListOf<UdfSignatureDetail>()
        try {
            val cf = java.security.cert.CertificateFactory.getInstance("X.509")
            val certs = cf.generateCertificates(bytes.inputStream())
            for (cert in certs) {
                val x509 = cert as? java.security.cert.X509Certificate ?: continue
                if (x509.basicConstraints < 0) {
                    val subject = x509.subjectX500Principal.name.ifBlank { x509.subjectDN?.name ?: "" }
                    val issuer = x509.issuerX500Principal.name.ifBlank { x509.issuerDN?.name ?: "" }
                    val cn = extractCnFromDn(subject) ?: extractCnFromDn(x509.subjectDN?.name.orEmpty()) ?: "Bilinmeyen İmza"
                    val serialNumber = x509.serialNumber?.toString(16)?.uppercase() ?: ""
                    val notBefore = x509.notBefore?.toString() ?: ""
                    val notAfter = x509.notAfter?.toString() ?: ""
                    val sigAlg = x509.sigAlgName ?: ""
                    val version = "v${x509.version}"
                    val pubKeyAlg = x509.publicKey?.algorithm ?: ""
                    val pubKeySize = try {
                        (x509.publicKey as? java.security.interfaces.RSAKey)?.modulus?.bitLength()?.let { " ($it bit)" } ?: ""
                    } catch (_: Exception) { "" }

                    details.add(
                        UdfSignatureDetail(
                            name = cn,
                            subject = subject,
                            issuer = issuer,
                            serialNumber = serialNumber,
                            notBefore = notBefore,
                            notAfter = notAfter,
                            signatureAlgorithm = sigAlg,
                            version = version,
                            publicKeyAlgorithm = "$pubKeyAlg$pubKeySize"
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }

        if (details.isEmpty()) {
            try {
                val text = bytes.toString(Charsets.UTF_8)
                val matches = Regex("""CN\s*=\s*([^,\r\n\t]+)""", RegexOption.IGNORE_CASE).findAll(text)
                for (match in matches) {
                    val name = match.groupValues[1].trim()
                    if (name.isNotEmpty() && !isKnownCaName(name)) {
                        details.add(
                            UdfSignatureDetail(
                                name = name,
                                subject = "CN=$name",
                                issuer = "",
                                serialNumber = "",
                                notBefore = "",
                                notAfter = "",
                                signatureAlgorithm = "",
                                version = "",
                                publicKeyAlgorithm = "",
                                rawInfo = text
                            )
                        )
                    }
                }
                if (details.isEmpty() && text.isNotBlank()) {
                    details.add(
                        UdfSignatureDetail(
                            name = "E-İmza",
                            subject = "",
                            issuer = "",
                            serialNumber = "",
                            notBefore = "",
                            notAfter = "",
                            signatureAlgorithm = "",
                            version = "",
                            publicKeyAlgorithm = "",
                            rawInfo = text
                        )
                    )
                }
            } catch (_: Exception) {}
        }

        return details.distinctBy { it.name + it.serialNumber }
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
                        tab-size: 72pt;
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
                    }
                    .udf-page-break { border-top: 1px dashed #bbbbbb; margin: 24pt 0; }
                    table.udf-table { border-collapse: collapse; margin: 8pt 0; width: 100%; table-layout: fixed; }
                    table.udf-table td > table.udf-table { margin: -3pt -5.4pt; width: calc(100% + 10.8pt); }
                    table.udf-table td { padding: 3pt 5.4pt; vertical-align: top; word-break: break-word; overflow-wrap: break-word; }
                    .udf-tab { display: inline-block; min-width: 14pt; white-space: pre; }
                    .udf-list-row { display: grid; width: 100%; align-items: flex-start; }
                    .udf-list-marker { grid-column: 1; padding-right: 8pt; word-break: break-word; }
                    .udf-list-content { grid-column: 2; min-width: 0; overflow-wrap: anywhere; }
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
        private val paragraphIds = java.util.IdentityHashMap<Element, Int>()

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

            elementsEl?.let { elements ->
                val all = elements.getElementsByTagName("paragraph")
                for (i in 0 until all.length) paragraphIds[all.item(i) as Element] = i
            }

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
                val verificationBar = "<div class='udf-verification-bar' data-k='skip' contenteditable='false'>" +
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
            val tabSetAttr = p.attrOrNull("TabSet") ?: return emptyList()
            return tabSetAttr.split(",")
                .mapNotNull { token ->
                    val parts = token.trim().split(":")
                    parts.firstOrNull()?.toDoubleOrNull()
                }
                .filter { it > 0 }
        }

        private fun runIndex(el: Element): Int {
            var index = 0
            var node = el.previousSibling
            while (node != null) {
                if (node.nodeType == Node.ELEMENT_NODE) index++
                node = node.previousSibling
            }
            return index
        }

        private fun runAttr(el: Element): String = " data-r=\"${runIndex(el)}\""

        private fun renderParagraph(
            p: Element,
            dataScope: Map<String, String>? = null
        ): String {
            val style = StringBuilder()
            val listType = when {
                p.attrOrNull("Numbered")?.toBoolean() == true -> "num"
                p.attrOrNull("Bulleted")?.toBoolean() == true -> "bul"
                else -> "none"
            }
            val listStyle = if (listType == "num") p.attrOrNull("NumberType") else p.attrOrNull("BulletType")
            val paragraphText = buildString {
                forEachChildElement(p) { child ->
                    when (child.tagName) {
                        "tab" -> append('\t')
                        "content" -> append(extractText(child))
                    }
                }
            }
            val hasTabBeforeColon = Regex("\t+\\s*:").containsMatchIn(paragraphText)
            val tabStopsAttr = p.attrOrNull("TabSet").orEmpty().split(",").mapNotNull { entry ->
                val parts = entry.split(":")
                parts[0].trim().toDoubleOrNull()?.let { "$it:${parts.getOrNull(1) ?: "0"}" }
            }.joinToString(",")
            val pAttr = " data-tabs=\"$tabStopsAttr\" data-p=\"${paragraphIds[p] ?: -1}\" data-lt=\"$listType\"" +
                    " data-ls=\"${htmlEscape(listStyle ?: "")}\" data-lid=\"${htmlEscape(p.attrOrNull("ListId") ?: "")}\"" +
                    " data-li=\"${p.attrOrNull("LeftIndent")?.toDoubleOrNull() ?: 0.0}\"" +
                    " data-ns=\"${p.attrOrNull("NumberStart")?.toIntOrNull() ?: 0}\""
            when (p.attrOrNull("Alignment")) {
                "1" -> style.append("text-align:center;")
                "2" -> style.append("text-align:right;")
                "3" -> if (hasTabBeforeColon) style.append("text-align:left;") else style.append("text-align:justify; text-justify:inter-word; text-align-last:left;")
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

            val tabStops = parseTabStops(p)
            val tabState = TabState(tabStops)

            if (isNumbered || isBulleted || hangingAttr > 0) {
                val marker: String
                val markerWidth: Double
                var body: String
                var markerAttr = ""
                var contentAttr = ""
                var markerTail = "<span data-k=\"skip\">&nbsp;</span>"

                if (isNumbered || isBulleted) {
                    val listId = p.attrOrNull("ListId") ?: "default"
                    val levelCounters = numberedListCounters.getOrPut(listId) { mutableMapOf() }

                    marker = if (isBulleted) {
                        htmlEscape(bulletMarker(secListType ?: p.attrOrNull("BulletType")))
                    } else {
                        val n = p.attrOrNull("NumberStart")?.toIntOrNull()?.takeIf { it > 0 }
                            ?: ((levelCounters[listLevel] ?: 0) + 1)
                        levelCounters[listLevel] = n

                        val levelsToRemove = levelCounters.keys.filter { it > listLevel }
                        levelsToRemove.forEach { levelCounters.remove(it) }

                        htmlEscape(numberMarker(n, secListType ?: p.attrOrNull("NumberType")))
                    }

                    markerWidth = 25.0
                    markerAttr = " data-k=\"skip\" contenteditable=\"false\""
                    markerTail = "&nbsp;"
                    val effectivePadding = (leftIndentAttr - markerWidth).coerceAtLeast(0.0)

                    style.setLength(0)
                    when (p.attrOrNull("Alignment")) {
                        "1" -> style.append("text-align:center;")
                        "2" -> style.append("text-align:right;")
                        "3" -> if (hasTabBeforeColon) style.append("text-align:left;") else style.append("text-align:justify; text-justify:inter-word; text-align-last:left;")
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
                    body = if (inner.isEmpty()) "<br>" else inner.toString()
                } else {
                    val split = renderParagraphWithHangingSplit(p, dataScope, tabState)
                    if (split != null) {
                        marker = split.first
                        contentAttr = split.third
                        val plainMarker = marker.replace(Regex("<[^>]*>"), "").replace("&nbsp;", "").trim()
                        val isIndentOnly = plainMarker.isEmpty()

                        markerWidth = if (isIndentOnly) 28.0 else hangingAttr
                        body = if (split.second.isEmpty()) "<br>" else split.second
                    } else {
                        val inner = StringBuilder()
                        forEachChildElement(p) { child -> inner.append(renderInlineElement(child, dataScope, tabState)) }
                        var innerStr = inner.toString()
                        if (innerStr.isEmpty()) innerStr = "<br>"
                        return "<div class=\"udf-paragraph\"$pAttr style=\"$style padding-left:${hangingAttr}pt; text-indent:-${hangingAttr}pt;\">$innerStr</div>"
                    }
                }

                if (body.isEmpty()) body = "<br>"
                val gridCols = "minmax(${markerWidth}pt, max-content) 1fr"
                return "<div class=\"udf-paragraph\"$pAttr style=\"$style\"><div class=\"udf-list-row\" style=\"grid-template-columns: $gridCols;\"><div class=\"udf-list-marker\"$markerAttr>$marker$markerTail</div><div class=\"udf-list-content\"$contentAttr>$body</div></div></div>"
            }

            val innerSb = StringBuilder()
            forEachChildElement(p) { child ->
                if (hasTabBeforeColon && tabStops.isEmpty()) {
                    when (child.tagName) {
                        "content" -> innerSb.append(
                            "<span${runAttr(child)} style=\"${contentRunStyle(child)}\">${htmlEscape(extractText(child))}</span>"
                        )
                        "tab" -> innerSb.append("<span${runAttr(child)}>\t</span>")
                        else -> innerSb.append(renderInlineElement(child, dataScope, null))
                    }
                } else {
                    innerSb.append(renderInlineElement(child, dataScope, tabState))
                }
            }

            var inner = innerSb.toString()
            if (inner.isEmpty()) inner = "<br>"

            return "<div class=\"udf-paragraph\"$pAttr style=\"$style\">$inner</div>"
        }

        private class TabState(val tabStops: List<Double>) {
            var tabIndex = 0
            var currentPosPt = 0.0

            fun nextTabWidth(): Double {
                val width = if (tabIndex < tabStops.size) {
                    val targetPos = tabStops[tabIndex]
                    (targetPos - currentPosPt).coerceAtLeast(14.0).also { currentPosPt = targetPos }
                } else {
                    (72.0 - (currentPosPt % 72.0)).also { currentPosPt += it }
                }
                tabIndex++
                return width
            }

            fun nextTabHtml(attr: String, kind: String): String {
                val width = nextTabWidth()
                val data = "data-k=\"$kind\" contenteditable=\"false\"$attr"
                return "<span class=\"udf-tab\" $data style=\"display:inline-block; width:${width}pt;\">&nbsp;</span>"
            }

            fun addTextLength(len: Int) {
                currentPosPt += len * 6.0
            }
        }

        private fun renderParagraphWithHangingSplit(
            p: Element,
            dataScope: Map<String, String>?,
            tabState: TabState
        ): Triple<String, String, String>? {
            val before = StringBuilder()
            val after = StringBuilder()
            var splitDone = false
            var separator = ""

            fun appendTabColumnWidth(width: Double) {
                val contentWidth = (width - 8.0).coerceAtLeast(0.0)
                before.append("<span data-k=\"skip\" contenteditable=\"false\" style=\"display:block;width:${contentWidth}pt;height:1px;\"></span>")
            }

            forEachChildElement(p) { child ->
                if (!splitDone) {
                    if (child.tagName == "tab") {
                        splitDone = true
                        separator = " data-sepr=\"${runIndex(child)}\" data-sepa=\"1\""
                        tabState.nextTabWidth()
                        appendTabColumnWidth(tabState.currentPosPt)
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
                            val sep = text.substring(preText.length, postStart)
                            separator = " data-sepr=\"${runIndex(child)}\" data-sep=\"${htmlEscape(sep)}\""

                            tabState.addTextLength(preText.length)
                            sep.forEach { char ->
                                if (char == '\t') tabState.nextTabWidth() else tabState.addTextLength(1)
                            }
                            appendTabColumnWidth(tabState.currentPosPt)

                            if (preText.isNotEmpty()) {
                                before.append("<span${runAttr(child)} style=\"$styleStr\">${htmlEscape(preText)}</span>")
                            }
                            if (postText.isNotEmpty()) {
                                val trimmedPostText = postText.trim('\n', '\r')
                                after.append("<span${runAttr(child)} style=\"$styleStr\">${htmlEscape(trimmedPostText)}</span>")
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

            return if (splitDone) Triple(before.toString(), after.toString(), separator) else null
        }

        private fun numberMarker(n: Int, type: String?): String = when (type) {
            "NUMBER_TYPE_NUMBER_PARENTHESIS" -> "$n)"
            "NUMBER_TYPE_NUMBER_TRE" -> "$n-"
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
            "BULLET_TYPE_ELLIPSE" -> "\u25CF"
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
                    "tab" -> tabState?.nextTabHtml(runAttr(el), "atom")
                        ?: "<span class=\"udf-tab\" data-k=\"atom\"${runAttr(el)}>&nbsp;</span>"
                    "space" -> "<span${runAttr(el)}>${htmlEscape(extractText(el)).ifEmpty { "&nbsp;" }}</span>"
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

        private fun renderTextWithTabs(text: String, styleStr: String, tabState: TabState? = null, attr: String = ""): String {
            if (text.isEmpty()) return ""
            val cleanText = text.trim('\n', '\r')
            if (cleanText.isEmpty()) return ""

            val out = StringBuilder()
            val chunk = StringBuilder()
            var i = 0

            fun flushChunk() {
                if (chunk.isNotEmpty()) {
                    val str = chunk.toString()
                    out.append("<span$attr style=\"$styleStr\">${htmlEscape(str)}</span>")
                    tabState?.addTextLength(str.length)
                    chunk.clear()
                }
            }

            while (i < cleanText.length) {
                if (cleanText[i] == '\t') {
                    flushChunk()
                    val tabHtml = tabState?.nextTabHtml(attr, "tab")
                        ?: "<span class=\"udf-tab\" data-k=\"tab\"$attr>&nbsp;</span>"
                    out.append(tabHtml)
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
            return renderTextWithTabs(text, contentRunStyle(el), tabState, runAttr(el))
        }

        private fun renderFieldRun(
            el: Element,
            dataScope: Map<String, String>? = null,
            tabState: TabState? = null
        ): String {
            val fieldName = el.attrOrNull("fieldName") ?: el.attrOrNull("name") ?: ""
            val mappedValue = dataScope?.get(fieldName) ?: dataMap[fieldName]
            fun fieldAttr(shown: String) = "${runAttr(el)} data-o=\"${htmlEscape(shown)}\""
            if (!mappedValue.isNullOrEmpty() && mappedValue != fieldName) {
                return renderTextWithTabs(mappedValue, contentRunStyle(el), tabState, fieldAttr(mappedValue))
            }
            val valueAttr = el.attrOrNull("value")
            if (!valueAttr.isNullOrEmpty() && valueAttr != fieldName) {
                return renderTextWithTabs(valueAttr, contentRunStyle(el), tabState, fieldAttr(valueAttr))
            }
            val defaultAttr = el.attrOrNull("default")
            if (!defaultAttr.isNullOrEmpty() && defaultAttr != fieldName) {
                return renderTextWithTabs(defaultAttr, contentRunStyle(el), tabState, fieldAttr(defaultAttr))
            }
            val poolText = extractText(el)
            if (poolText.isNotEmpty() && poolText != "\u200B" && poolText != fieldName) {
                return renderTextWithTabs(poolText, contentRunStyle(el), tabState, fieldAttr(poolText))
            }
            val fallback = valueAttr ?: defaultAttr ?: mappedValue ?: poolText.takeIf { it.isNotEmpty() } ?: "[$fieldName]"
            return renderTextWithTabs(fallback, contentRunStyle(el), tabState, fieldAttr(fallback))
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
            return "<img class=\"udf-image\" data-k=\"atom\"${runAttr(el)} style=\"$style\" src=\"data:image/*;base64,$data\" />"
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

    fun updateUdfFile(file: File, updatedHtml: String): Boolean {
        return try {
            val tempFile = File(file.parentFile, "${file.name}.tmp")
            ZipFile(file).use { zip ->
                java.util.zip.ZipOutputStream(tempFile.outputStream()).use { zos ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val entryName = entry.name.substringAfterLast('/')

                        if (entryName.equals("sign.sgn", ignoreCase = true)) {
                            continue
                        }

                        if (entryName.equals("content.xml", ignoreCase = true)) {
                            val originalXml = zip.getInputStream(entry).use { it.readBytes().toString(Charsets.UTF_8) }
                            val updatedXml = updateContentXmlWithHtml(originalXml, updatedHtml)

                            val newEntry = java.util.zip.ZipEntry(entry.name)
                            zos.putNextEntry(newEntry)
                            zos.write(updatedXml.toByteArray(Charsets.UTF_8))
                            zos.closeEntry()
                            continue
                        }

                        val newEntry = java.util.zip.ZipEntry(entry.name)
                        zos.putNextEntry(newEntry)
                        zip.getInputStream(entry).use { input -> input.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
            if (tempFile.exists() && tempFile.length() > 0) {
                if (file.exists()) file.delete()
                val success = tempFile.renameTo(file) || run {
                    tempFile.copyTo(file, overwrite = true)
                    tempFile.delete()
                    true
                }
                success
            } else {
                tempFile.delete()
                false
            }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun updateContentXmlWithHtml(originalXml: String, updatedHtml: String): String {
        return try {
            val cleanText = android.text.Html.fromHtml(updatedHtml, android.text.Html.FROM_HTML_MODE_LEGACY).toString()
            val contentPattern = Regex("""<content>[\s\S]*?</content>""", RegexOption.IGNORE_CASE)
            val escapedText = cleanText.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            if (contentPattern.containsMatchIn(originalXml)) {
                contentPattern.replace(originalXml, "<content>$escapedText</content>")
            } else {
                originalXml
            }
        } catch (_: Exception) {
            originalXml
        }
    }

    val EDITED_BLOCKS_SCRIPT = """
        (function () {
            var blocks = [], cur = null, lastP = -1;
            function start(p, m) {
                m = m || (cur && cur.m) || {};
                cur = { p: p, s: [], sep: false, m: m };
                blocks.push(cur);
            }
            function add(r, t, a, o, node) {
                if (!cur) start(lastP);
                var s = { r: r, t: t, a: a, o: o };
                if (node) {
                    var cs = getComputedStyle(node), u = false;
                    s.b = cs.fontWeight === 'bold' || parseInt(cs.fontWeight, 10) >= 600;
                    s.i = cs.fontStyle === 'italic';
                    for (var x = node; x && x.getAttribute('data-p') === null && x !== document.body; x = x.parentNode) {
                        if (getComputedStyle(x).textDecorationLine.indexOf('underline') >= 0) u = true;
                    }
                    s.u = u;
                    for (var y = node; y && y.getAttribute('data-p') === null && y !== document.body; y = y.parentNode) {
                        ['f', 'z', 'c', 'h'].forEach(function (k) {
                            if (s[k] === undefined && y.getAttribute('data-' + k) !== null) s[k] = y.getAttribute('data-' + k);
                        });
                    }
                }
                cur.s.push(s);
            }
            function isLast(n) {
                while (n && !(n.getAttribute && n.getAttribute('data-p') !== null)) {
                    if (n.nextSibling) return false;
                    n = n.parentNode;
                }
                return true;
            }
            function walk(n, r, o, inside) {
                if (n.nodeType === 3) {
                    var t = n.nodeValue.replace(/\r/g, '').replace(/\u00a0/g, ' ').replace(/\u200b/g, '');
                    if (!inside && !t.trim()) return;
                    if (t.charAt(t.length - 1) === '\n' && isLast(n)) t = t.slice(0, -1);
                    var parts = t.split('\n');
                    for (var i = 0; i < parts.length; i++) {
                        if (i > 0) start(cur ? cur.p : lastP);
                        if (parts[i]) add(r, parts[i], false, o, n.parentNode);
                    }
                    return;
                }
                if (n.nodeType !== 1) return;
                var tag = n.tagName, kind = n.getAttribute('data-k'), cls = n.classList;
                if (kind === 'skip' || tag === 'STYLE' || tag === 'SCRIPT') return;
                if (tag === 'BR') {
                    if (!isLast(n)) start(cur ? cur.p : lastP);
                    return;
                }
                if (n.getAttribute('data-r') !== null) {
                    r = parseInt(n.getAttribute('data-r'), 10);
                    o = n.getAttribute('data-o');
                }
                if (kind === 'tab') {
                    add(r, n.textContent.replace('\u00a0', '\t'), false, o);
                    return;
                }
                if (kind === 'atom') {
                    add(r, '', true, null);
                    return;
                }
                var p = n.getAttribute('data-p');
                var container = cls.contains('udf-page') || cls.contains('udf-header') ||
                    cls.contains('udf-footer') || /^(TABLE|TBODY|TR|TD)$/.test(tag);
                if (p !== null) {
                    lastP = parseInt(p, 10);
                    start(lastP, {
                        al: n.getAttribute('data-al'),
                        lt: n.getAttribute('data-nlt'),
                        ls: n.getAttribute('data-ls'),
                        lid: n.getAttribute('data-lid'),
                        li: n.getAttribute('data-nli'),
                        fi: n.getAttribute('data-nfi'),
                        ns: n.getAttribute('data-ns')
                    });
                    inside = true;
                } else if (container) {
                    cur = null;
                    inside = false;
                } else if (tag === 'DIV' || tag === 'P') {
                    var structural = cls.contains('udf-list-row') || cls.contains('udf-list-marker') ||
                        (cls.contains('udf-list-content') &&
                            !(n.previousElementSibling && n.previousElementSibling.classList.contains('udf-list-content')));
                    if (!inside) {
                        start(lastP);
                        inside = true;
                        p = lastP;
                    } else if (!structural && cur && cur.s.length) {
                        start(cur.p);
                    }
                }
                for (var c = n.firstChild; c; c = c.nextSibling) walk(c, r, o, inside);
                var sr = n.getAttribute('data-sepr');
                if (sr !== null && cur && !cur.sep) {
                    cur.sep = true;
                    var atom = n.getAttribute('data-sepa') !== null;
                    add(parseInt(sr, 10), atom ? '' : n.getAttribute('data-sep'), atom, null);
                }
                if (p !== null || container) cur = null;
            }
            walk(document.body, -1, null, false);
            return blocks;
        })();
    """.trimIndent()

    private const val TAB_LAYOUT = """
            function layoutTabs() {
                document.querySelectorAll('[data-p]').forEach(function (p) {
                    var stops = (p.getAttribute('data-tabs') || '').split(',').map(function (entry) {
                        var parts = entry.split(':');
                        return { pos: parseFloat(parts[0]), align: parts[1] || '0' };
                    }).filter(function (stop) { return stop.pos > 0; });
                    var step = Number(p.getAttribute('data-step'));
                    var tabs = Array.prototype.slice.call(p.querySelectorAll('.udf-tab'));
                    tabs.forEach(function (tab) {
                        tab.style.display = 'inline-block';
                        tab.style.minWidth = '0';
                        tab.style.width = '0';
                    });
                    tabs.forEach(function (tab, index) {
                        var x = (tab.getBoundingClientRect().left - p.getBoundingClientRect().left) * 0.75;
                        var stop = stops.filter(function (item) { return item.pos > x + 0.1; })[0];
                        var width;
                        if (stop) {
                            width = stop.pos - x;
                            if (stop.align === '1' || stop.align === '2') {
                                var range = document.createRange();
                                range.setStartAfter(tab);
                                if (tabs[index + 1]) range.setEndBefore(tabs[index + 1]);
                                else range.setEnd(p, p.childNodes.length);
                                var following = range.getBoundingClientRect().width * 0.75;
                                width -= stop.align === '2' ? following / 2 : following;
                            }
                        } else if (stops.length && !step) {
                            width = 5;
                        } else {
                            var size = step || 72;
                            width = (Math.floor((x + 0.1) / size) + 1) * size - x;
                        }
                        tab.style.width = Math.max(width, 0) + 'pt';
                    });
                });
            }
            if (document.fonts) document.fonts.ready.then(layoutTabs);
"""

    const val TAB_SCRIPT = "(function () {" + TAB_LAYOUT + "layoutTabs(); })();"

    val EDITOR_SCRIPT = """
        (function () {
            if (window.udfCmd) return;
            var style = document.createElement('style');
            style.textContent = 'html{height:auto!important}body{display:block!important;min-height:0!important;padding-bottom:50vh!important}.udf-page{outline:none;white-space:pre-wrap;tab-size:72pt;font-family:"Times New Roman","Liberation Serif",serif;font-size:12pt}';
            document.head.appendChild(style);
            document.querySelectorAll('.udf-page').forEach(function (page) { page.contentEditable = 'true'; });
            document.querySelectorAll('.udf-verification-bar').forEach(function (bar) { bar.contentEditable = 'false'; });
            var saved = null;
            document.addEventListener('selectionchange', function () {
                var s = window.getSelection();
                if (s.rangeCount) saved = s.getRangeAt(0).cloneRange();
            });
            function hostOf(node) {
                var el = node.nodeType === 1 ? node : node.parentElement;
                return el ? el.closest('.udf-page') : null;
            }
            function restore() {
                var page = (saved && hostOf(saved.startContainer)) || document.querySelector('.udf-page');
                if (!page) return false;
                if (document.activeElement !== page) page.focus({ preventScroll: true });
                var s = window.getSelection();
                if (!saved || !hostOf(saved.startContainer)) {
                    saved = document.createRange();
                    saved.selectNodeContents(page.querySelector('[data-p]') || page);
                    saved.collapse(true);
                } else if (s.rangeCount && hostOf(s.anchorNode)) {
                    return true;
                }
                s.removeAllRanges();
                s.addRange(saved);
                return true;
            }
            function keepSelection(action) {
                var r = saved.cloneRange();
                var sc = r.startContainer, so = r.startOffset, ec = r.endContainer, eo = r.endOffset;
                action();
                if (!sc.isConnected || !ec.isConnected) return;
                var s = window.getSelection(), n = document.createRange();
                try {
                    n.setStart(sc, so);
                    n.setEnd(ec, eo);
                } catch (e) {
                    n.selectNodeContents(sc.querySelector('.udf-list-content') || sc);
                    n.collapse(false);
                }
                s.removeAllRanges();
                s.addRange(n);
                saved = n.cloneRange();
            }
            function caretRect() {
                var s = window.getSelection();
                if (!s.rangeCount || !hostOf(s.focusNode)) return null;
                var r = document.createRange();
                r.setStart(s.focusNode, s.focusOffset);
                r.collapse(true);
                var rects = r.getClientRects();
                if (rects.length) return rects[0];
                var node = s.focusNode, offset = s.focusOffset;
                if (node.nodeType === 1) {
                    var child = node.childNodes[offset] || node.childNodes[offset - 1];
                    if (child && child.nodeType === 1) return child.getBoundingClientRect();
                    if (child) {
                        r.selectNodeContents(child);
                        r.collapse(child === node.childNodes[offset]);
                        if (r.getClientRects().length) return r.getClientRects()[0];
                    }
                }
                return (node.nodeType === 1 ? node : node.parentElement).getBoundingClientRect();
            }
            function reveal() {
                var rect = caretRect();
                if (!rect || !window.UdfBridge) return;
                var root = document.documentElement;
                UdfBridge.onCaret(rect.left + window.scrollX, rect.top + window.scrollY, rect.bottom + window.scrollY,
                    root.scrollWidth, root.scrollHeight);
            }
            function rgbHex(value) {
                var m = value.match(/[0-9.]+/g);
                if (!m || (m.length > 3 && Number(m[3]) === 0)) return '';
                return '#' + m.slice(0, 3).map(function (n) { return ('0' + Number(n).toString(16)).slice(-2); }).join('').toUpperCase();
            }
            function backgroundAt(el) {
                for (var x = el; x && x.getAttribute('data-p') === null && !x.classList.contains('udf-page'); x = x.parentElement) {
                    var color = rgbHex(getComputedStyle(x).backgroundColor);
                    if (color) return color;
                }
                return '';
            }
            function report() {
                var s = window.getSelection();
                if (!window.UdfBridge || !s.rangeCount || !hostOf(s.anchorNode)) return;
                var el = s.anchorNode.nodeType === 1 ? s.anchorNode : s.anchorNode.parentElement;
                var p = el.closest('[data-p]');
                var align = p ? getComputedStyle(p).textAlign : '';
                UdfBridge.onState(JSON.stringify({
                    b: document.queryCommandState('bold'),
                    i: document.queryCommandState('italic'),
                    u: document.queryCommandState('underline'),
                    f: getComputedStyle(el).fontFamily.split(',')[0].replace(/["']/g, '').trim(),
                    z: Math.round(parseFloat(getComputedStyle(el).fontSize) * 0.75),
                    c: rgbHex(getComputedStyle(el).color),
                    h: backgroundAt(el),
                    al: align === 'center' ? 1 : align === 'right' ? 2 : align === 'justify' ? 3 : 0,
                    lt: p ? p.getAttribute('data-lt') : 'none',
                    ls: p ? p.getAttribute('data-ls') : '',
                    ln: p ? numberFor(p) : 1,
                    li: p ? (parseFloat(p.getAttribute('data-li')) || 0) / 28.3 : 0
                }));
            }
            function follow() {
                requestAnimationFrame(function () {
                    reveal();
                    report();
                });
            }
            window.udfReveal = follow;
            document.addEventListener('selectionchange', report);
            document.addEventListener('input', follow);
            document.addEventListener('keyup', follow);
            function selected() {
                return Array.prototype.filter.call(document.querySelectorAll('[data-p]'), function (p) {
                    return saved.intersectsNode(p);
                });
            }
            function insertTab() {
                var s = window.getSelection();
                if (!s.rangeCount) return;
                var range = s.getRangeAt(0);
                var node = range.startContainer.nodeType === 1 ? range.startContainer : range.startContainer.parentElement;
                var p = node && node.closest("[data-p]");
                var stops = p ? (p.getAttribute("data-tabs") || "").split(",").map(parseFloat).filter(function (n) { return n > 0; }) : [];
                var currentPos = 0, tabIndex = 0;
                function advanceTab() {
                    if (tabIndex < stops.length) {
                        var stop = stops[tabIndex++];
                        currentPos = stop;
                    } else {
                        currentPos += 72 - (currentPos % 72);
                        tabIndex++;
                    }
                }
                function measure(n) {
                    if (n.nodeType === 3) {
                        n.nodeValue.replace(/\u00a0/g, " ").split("").forEach(function (ch) {
                            if (ch === "\t") advanceTab();
                            else currentPos += 6;
                        });
                        return;
                    }
                    if (n.nodeType !== 1 && n.nodeType !== 11) return;
                    var isElement = n.nodeType === 1;
                    if (isElement && n.getAttribute("data-k") === "skip") return;
                    var kind = isElement ? n.getAttribute("data-k") : null;
                    if (kind === "tab" || kind === "atom") {
                        var tabWidth = parseFloat(n.style.width);
                        if (tabWidth > 0) {
                            currentPos += tabWidth;
                            tabIndex++;
                        } else {
                            advanceTab();
                        }
                        return;
                    }
                    for (var child = n.firstChild; child; child = child.nextSibling) measure(child);
                    if (isElement && n.hasAttribute("data-sepr")) {
                        if (n.hasAttribute("data-sepa")) advanceTab();
                        else (n.getAttribute("data-sep") || "").split("").forEach(function (ch) {
                            if (ch === "\t") advanceTab();
                            else currentPos += 6;
                        });
                    }
                }
                if (p) {
                    var beforeCaret = document.createRange();
                    beforeCaret.selectNodeContents(p);
                    beforeCaret.setEnd(range.startContainer, range.startOffset);
                    measure(beforeCaret.cloneContents());
                }
                var target = stops[tabIndex];
                var width = target !== undefined ? Math.max(target - currentPos, 14) : 72 - (currentPos % 72);
                range.deleteContents();
                var tab = document.createElement("span");
                tab.className = "udf-tab";
                tab.setAttribute("data-k", "tab");
                tab.setAttribute("contenteditable", "false");
                tab.style.cssText = "display:inline-block;width:" + width + "pt;";
                tab.textContent = "\u00a0";
                range.insertNode(tab);
                var gap = document.createTextNode('\u200b');
                tab.after(gap);
                layoutTabs();
                range.setStart(gap, 1);
                range.collapse(true);
                s.removeAllRanges();
                s.addRange(range);
                saved = range.cloneRange();
                follow();
            }
            function alpha(n) {
                var s = '';
                while (n > 0) { s = String.fromCharCode(97 + (n - 1) % 26) + s; n = Math.floor((n - 1) / 26); }
                return s;
            }
            function roman(n) {
                var t = [[1000,'M'],[900,'CM'],[500,'D'],[400,'CD'],[100,'C'],[90,'XC'],[50,'L'],[40,'XL'],[10,'X'],[9,'IX'],[5,'V'],[4,'IV'],[1,'I']], s = '';
                t.forEach(function (x) { while (n >= x[0]) { s += x[1]; n -= x[0]; } });
                return s;
            }
            function marker(p, n) {
                var type = p.getAttribute('data-ls') || '';
                if (p.getAttribute('data-lt') === 'bul') {
                    if (type === 'BULLET_TYPE_RECTANGLE') return '\u25A0';
                    if (type === 'BULLET_TYPE_RECTANGLE_D') return '\u25A1';
                    return type === 'BULLET_TYPE_ELLIPSE' ? '\u25CF' : '\u2022';
                }
                var v = String(n);
                if (type.indexOf('CHAR_SMALL') >= 0) v = alpha(n);
                if (type.indexOf('CHAR_BIG') >= 0) v = alpha(n).toUpperCase();
                if (type.indexOf('ROMAN_SMALL') >= 0) v = roman(n).toLowerCase();
                if (type.indexOf('ROMAN_BIG') >= 0) v = roman(n);
                return v + (type.indexOf('PARENTHESIS') >= 0 ? ')' : type.indexOf('TRE') >= 0 ? '-' : '.');
            }
            function numberFor(target) {
                var id = target.getAttribute('data-lid'), number = 0;
                var paragraphs = document.querySelectorAll('[data-p]');
                for (var i = 0; i < paragraphs.length; i++) {
                    var p = paragraphs[i];
                    if (p.getAttribute('data-lid') === id && p.getAttribute('data-lt') === 'num') {
                        number = parseInt(p.getAttribute('data-ns'), 10) || number + 1;
                    }
                    if (p === target) break;
                }
                return number || 1;
            }
            function renumber() {
                var counts = {};
                document.querySelectorAll('[data-p]').forEach(function (p) {
                    var lt = p.getAttribute('data-lt'), el = p.querySelector('.udf-list-marker[data-k="skip"]');
                    if (lt === 'none' || !el) return;
                    var id = p.getAttribute('data-lid');
                    counts[id] = lt === 'num' ? (parseInt(p.getAttribute('data-ns'), 10) || (counts[id] || 0) + 1) : (counts[id] || 0) + 1;
                    el.textContent = marker(p, counts[id]) + '\u00a0';
                });
            }
            function move(from, to) { while (from.firstChild) to.appendChild(from.firstChild); }
            function div(cls) { var d = document.createElement('div'); d.className = cls; return d; }
            function unwrap(p) {
                var row = p.querySelector('.udf-list-row');
                if (!row) return;
                var m = row.querySelector('.udf-list-marker'), body = row.querySelector('.udf-list-content');
                if (m && m.getAttribute('data-k') !== 'skip') {
                    var skip = m.querySelector('[data-k="skip"]');
                    if (skip) skip.remove();
                    move(m, p);
                    var tab = document.createElement('span');
                    tab.className = 'udf-tab';
                    tab.setAttribute('data-k', 'tab');
                    tab.contentEditable = 'false';
                    tab.innerHTML = '&nbsp;';
                    p.appendChild(tab);
                }
                if (body) move(body, p);
                row.remove();
            }
            function wrap(p) {
                unwrap(p);
                var row = div('udf-list-row'), m = div('udf-list-marker'), body = div('udf-list-content');
                m.setAttribute('data-k', 'skip');
                m.contentEditable = 'false';
                row.style.gridTemplateColumns = 'minmax(25pt, max-content) 1fr';
                move(p, body);
                if (!body.firstChild) body.appendChild(document.createElement('br'));
                row.appendChild(m);
                row.appendChild(body);
                p.appendChild(row);
                p.style.textIndent = '0';
            }
            function setIndent(p, value) {
                p.setAttribute('data-li', value);
                p.setAttribute('data-nli', value);
                var list = p.getAttribute('data-lt') !== 'none';
                p.style.paddingLeft = Math.max(value - (list ? 25 : 0), 0) + 'pt';
            }
            function setHangingIndent(p, value) {
                p.setAttribute('data-li', value);
                p.setAttribute('data-nli', value);
                var list = p.getAttribute('data-lt') !== 'none';
                p.style.paddingLeft = Math.max(value - (list ? 25 : 0), 0) + 'pt';
                if (parseFloat(p.style.textIndent) < 0) {
                    p.setAttribute('data-nfi', 0);
                    p.style.textIndent = '0pt';
                }
                layoutTabs();
            }
            function setList(p, type, ls) {
                var previous = p.previousElementSibling;
                var join = previous && previous.getAttribute('data-lt') === type && previous.getAttribute('data-ls') === ls;
                var id = join ? previous.getAttribute('data-lid') : String(Date.now() % 1000000);
                var was = p.getAttribute('data-lt');
                p.setAttribute('data-lt', type);
                p.setAttribute('data-nlt', type);
                p.setAttribute('data-ls', ls);
                p.setAttribute('data-lid', id);
                if (type === 'none') {
                    unwrap(p);
                    if (was !== 'none') setIndent(p, 0);
                } else {
                    wrap(p);
                    setIndent(p, Math.max(parseFloat(p.getAttribute('data-li')) || 0, 25));
                }
            }
            $TAB_LAYOUT
            function tabBefore(range) {
                var node = range.startContainer, previous;
                if (node.nodeType === 3) {
                    if (node.nodeValue.slice(0, range.startOffset).replace(/\u200b/g, '')) return null;
                    previous = node.previousSibling;
                } else {
                    previous = node.childNodes[range.startOffset - 1];
                    if (!previous) previous = node.previousSibling;
                }
                while (true) {
                    while (!previous) {
                        node = node.parentNode;
                        if (!node || !node.getAttribute || node.getAttribute('data-p') !== null) return null;
                        previous = node.previousSibling;
                    }
                    if (previous.nodeType === 1 && previous.classList.contains('udf-tab')) return previous;
                    if (previous.nodeType === 3 && previous.nodeValue.replace(/\u200b/g, '')) return null;
                    if (previous.lastChild && previous.getAttribute('data-k') !== 'skip') previous = previous.lastChild;
                    else {
                        var next = previous.previousSibling;
                        if (!next) node = previous;
                        previous = next;
                    }
                }
            }
            function leaveList(p) {
                setList(p, 'none', '');
                renumber();
                layoutTabs();
                var range = document.createRange();
                range.selectNodeContents(p);
                range.collapse(true);
                var s = window.getSelection();
                s.removeAllRanges();
                s.addRange(range);
                saved = range.cloneRange();
                follow();
            }
            document.addEventListener('beforeinput', function (event) {
                var s = window.getSelection();
                if (!s.rangeCount || !s.isCollapsed) return;
                var back = event.inputType === 'deleteContentBackward';
                if (!back && event.inputType !== 'insertParagraph') return;
                var range = s.getRangeAt(0);
                var el = range.startContainer.nodeType === 1 ? range.startContainer : range.startContainer.parentElement;
                var p = el && el.closest('[data-p]');
                if (p && p.getAttribute('data-lt') !== 'none') {
                    var content = p.querySelector('.udf-list-content') || p;
                    var test = document.createRange();
                    test.selectNodeContents(content);
                    if (back) test.setEnd(range.startContainer, range.startOffset);
                    if (!test.toString().replace(/\u200b/g, '') && !test.cloneContents().querySelector('.udf-tab')) {
                        event.preventDefault();
                        leaveList(p);
                        return;
                    }
                }
                var tab = back && tabBefore(range);
                if (tab) {
                    event.preventDefault();
                    tab.remove();
                    layoutTabs();
                    follow();
                }
            });
            document.addEventListener('input', layoutTabs);
            layoutTabs();
            document.addEventListener('keydown', function (ev) {
                if (ev.key === 'Tab') { ev.preventDefault(); insertTab(); }
            });
            document.addEventListener('input', function (ev) {
                if (ev.inputType !== 'insertParagraph') return;
                document.querySelectorAll('[data-p]').forEach(function (p) {
                    var parts = p.querySelectorAll('.udf-list-row > .udf-list-content');
                    var last = p;
                    for (var i = 1; i < parts.length; i++) {
                        var copy = p.cloneNode(false);
                        move(parts[i], copy);
                        parts[i].remove();
                        last.after(copy);
                        last = copy;
                        if (copy.getAttribute('data-lt') !== 'none') wrap(copy);
                        var range = document.createRange();
                        range.selectNodeContents(copy.querySelector('.udf-list-content') || copy);
                        range.collapse(true);
                        var s = window.getSelection();
                        s.removeAllRanges();
                        s.addRange(range);
                    }
                });
                renumber();
            });
            var chosen = {};
            var props = { f: 'fontFamily', z: 'fontSize', c: 'color', h: 'backgroundColor' };
            function css(k, v) {
                if (k === 'f') return "'" + v + "'";
                if (k === 'z') return v + 'pt';
                return v || 'transparent';
            }
            function applyMarks() {
                var found = [];
                document.querySelectorAll('.udf-page font, .udf-page [style*="background-color"]').forEach(function (e) {
                    if (e.getAttribute('size') === '7') { e.removeAttribute('size'); found.push([e, 'z']); }
                    if (e.getAttribute('face') === 'udfFont') { e.removeAttribute('face'); found.push([e, 'f']); }
                    if (e.getAttribute('color') === '#010203') { e.removeAttribute('color'); found.push([e, 'c']); }
                    if (e.style.backgroundColor === 'rgb(3, 2, 1)') found.push([e, 'h']);
                });
                found.forEach(function (item) {
                    var e = item[0], k = item[1];
                    if (chosen[k] === undefined) return;
                    e.setAttribute('data-' + k, chosen[k]);
                    e.style[props[k]] = css(k, chosen[k]);
                    e.querySelectorAll('*').forEach(function (child) {
                        child.removeAttribute('data-' + k);
                        if (child.getAttribute('data-k') !== 'skip') child.style[props[k]] = css(k, chosen[k]);
                    });
                });
            }
            document.addEventListener('input', applyMarks);
            function caretElement() {
                var s = window.getSelection();
                if (!s.rangeCount) return null;
                var el = s.anchorNode.nodeType === 1 ? s.anchorNode : s.anchorNode.parentElement;
                return el && el.closest('.udf-page') ? el : null;
            }
            function markCaret(k, v) {
                var el = caretElement();
                if (!el) return;
                var s = window.getSelection();
                var mark = el.closest('[data-mark]');
                if (!mark || mark.textContent !== '\u200b') {
                    mark = document.createElement('span');
                    mark.setAttribute('data-mark', '');
                    mark.textContent = '\u200b';
                    s.getRangeAt(0).insertNode(mark);
                }
                mark.setAttribute('data-' + k, v);
                mark.style[props[k]] = css(k, v);
                var range = document.createRange();
                range.setStart(mark.firstChild, 1);
                range.collapse(true);
                s.removeAllRanges();
                s.addRange(range);
            }
            var kept = null;
            document.addEventListener('beforeinput', function (event) {
                var el = caretElement();
                if (!el || event.inputType.indexOf('delete') !== 0) { kept = null; return; }
                var style = getComputedStyle(el);
                kept = {
                    f: style.fontFamily.split(',')[0].replace(/["']/g, '').trim(),
                    z: String(Math.round(parseFloat(style.fontSize) * 0.75))
                };
                ['c', 'h'].forEach(function (k) {
                    var owner = el.closest('[data-' + k + ']');
                    if (owner) kept[k] = owner.getAttribute('data-' + k);
                });
            });
            document.addEventListener('input', function (event) {
                var el = caretElement();
                if (!el || !kept || event.inputType.indexOf('delete') !== 0) return;
                var p = el.closest('[data-p]') || el;
                var content = p.querySelector('.udf-list-content') || p;
                if (content.textContent.replace(/\u200b/g, '')) return;
                Object.keys(kept).forEach(function (k) { markCaret(k, kept[k]); });
                follow();
            });
            window.udfCmd = function (command, value) {
                if (!restore()) return;
                if (command === 'bold' || command === 'italic' || command === 'underline') {
                    document.execCommand(command);
                } else if (props[command]) {
                    chosen[command] = value;
                    if (window.getSelection().isCollapsed) {
                        markCaret(command, value);
                        saved = window.getSelection().getRangeAt(0).cloneRange();
                        follow();
                        return;
                    }
                    if (command === 'z') document.execCommand('fontSize', false, '7');
                    else if (command === 'f') document.execCommand('fontName', false, 'udfFont');
                    else if (command === 'c') document.execCommand('foreColor', false, '#010203');
                    else document.execCommand('hiliteColor', false, '#030201');
                    applyMarks();
                    follow();
                } else if (command === 'tab') {
                    insertTab();
                } else {
                    saved = window.getSelection().getRangeAt(0).cloneRange();
                    var targets = selected();
                    keepSelection(function () {
                        targets.forEach(function (p) {
                            if (command === 'align') {
                                p.setAttribute('data-al', value);
                                p.style.textAlign = ['left', 'center', 'right', 'justify'][value];
                                p.style.textAlignLast = value === 3 ? 'left' : 'auto';
                            } else if (command === 'hangingIndent') {
                                setHangingIndent(p, Math.max(Math.min(value, 18), 0) * 28.3);
                            } else if (command === 'setIndent') {
                                setIndent(p, Math.max(Math.min(value, 200), 0));
                            } else if (command === 'indent') {
                                setIndent(p, Math.max((parseFloat(p.getAttribute('data-li')) || 0) + value, 0));
                            } else if (command === 'numberStart') {
                                if (p.getAttribute('data-lt') === 'num') p.setAttribute('data-ns', value);
                            } else {
                                setList(p, value === '' ? 'none' : command, value);
                            }
                        });
                        renumber();
                    });
                }
                if (command === 'hangingIndent') report(); else follow();
            };
        })();
    """.trimIndent()

    fun updateUdfFileWithBlocks(file: File, blocksJson: String): Boolean {
        return try {
            val originalXml = ZipFile(file).use { zip ->
                val contentEntry = zip.entries().asSequence().firstOrNull {
                    !it.isDirectory && it.name.substringAfterLast('/').equals("content.xml", ignoreCase = true)
                } ?: return false
                zip.getInputStream(contentEntry).use { it.readBytes().toString(Charsets.UTF_8) }
            }

            val updatedXml = updateXmlWithBlocks(originalXml, org.json.JSONArray(blocksJson))

            val tempFile = File(file.parentFile, "${file.name}.tmp")
            ZipFile(file).use { zip ->
                java.util.zip.ZipOutputStream(tempFile.outputStream()).use { zos ->
                    val entries = zip.entries()
                    while (entries.hasMoreElements()) {
                        val entry = entries.nextElement()
                        val entryName = entry.name.substringAfterLast('/')

                        if (entryName.equals("sign.sgn", ignoreCase = true)) {
                            continue
                        }

                        zos.putNextEntry(java.util.zip.ZipEntry(entry.name))
                        if (entryName.equals("content.xml", ignoreCase = true)) {
                            zos.write(updatedXml.toByteArray(Charsets.UTF_8))
                        } else {
                            zip.getInputStream(entry).use { input -> input.copyTo(zos) }
                        }
                        zos.closeEntry()
                    }
                }
            }
            if (tempFile.exists() && tempFile.length() > 0) {
                if (file.exists()) file.delete()
                tempFile.renameTo(file) || run {
                    tempFile.copyTo(file, overwrite = true)
                    tempFile.delete()
                    true
                }
            } else {
                tempFile.delete()
                false
            }
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun createEmptyUdfFile(file: File): Boolean {
        return try {
            val xmlContent = """<?xml version="1.0" encoding="UTF-8"?>
<template format_id="1.8">
    <content><![CDATA[]]></content>
    <properties>
        <pageFormat mediaSizeName="1" leftMargin="42.525" rightMargin="42.525" topMargin="42.525" bottomMargin="42.525" paperOrientation="1" headerFOffset="20.0" footerFOffset="20.0" />
    </properties>
    <elements resolver="hvl-default">
        <paragraph><content startOffset="0" length="0" /></paragraph>
    </elements>
    <styles>
        <style name="default" description="Geçerli" family="Dialog" size="12" bold="false" italic="false" FONT_ATTRIBUTE_KEY="javax.swing.plaf.FontUIResource[family=Dialog,name=Dialog,style=plain,size=12]" foreground="-13421773" />
        <style name="hvl-default" family="Times New Roman" size="12" description="Gövde" />
    </styles>
</template>"""
            file.parentFile?.mkdirs()
            java.util.zip.ZipOutputStream(file.outputStream()).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("content.xml"))
                zos.write(xmlContent.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun updateXmlWithBlocks(originalXml: String, blocks: org.json.JSONArray): String {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val doc = builder.parse(originalXml.byteInputStream(Charsets.UTF_8))
        val root = doc.documentElement

        var contentNode: Element? = null
        var elementsNode: Element? = null
        forEachChildElement(root) { child ->
            if (child.tagName == "content") contentNode = child
            if (child.tagName == "elements") elementsNode = child
        }
        val content = contentNode ?: throw IllegalStateException("content")
        val elements = elementsNode ?: throw IllegalStateException("elements")
        val pool = content.textContent

        val nodeList = elements.getElementsByTagName("paragraph")
        val paragraphs = (0 until nodeList.length).map { nodeList.item(it) as Element }
        val templates = paragraphs.map { it.cloneNode(true) as Element }
        require(paragraphs.isNotEmpty() && blocks.length() > 0)

        val newTexts = java.util.IdentityHashMap<Element, String>()
        val used = mutableSetOf<Int>()
        var previous: Element? = null

        for (i in 0 until blocks.length()) {
            val block = blocks.getJSONObject(i)
            val index = block.getInt("p").coerceIn(0, paragraphs.size - 1)
            val original = paragraphs[index]
            if (isDataRowParagraph(original)) {
                used.add(index)
                previous = original
                continue
            }
            val target: Element
            if (used.add(index)) {
                target = original
            } else {
                target = templates[index].cloneNode(true) as Element
                val anchor = previous ?: original
                anchor.parentNode.insertBefore(target, anchor.nextSibling)
            }
            fillParagraph(doc, target, templates[index], block.getJSONArray("s"), pool, newTexts)
            applyParagraphFormat(target, block.optJSONObject("m"))
            previous = target
        }

        paragraphs.forEachIndexed { index, para ->
            if (index in used || isDataRowParagraph(para) || !isRendered(para, elements)) return@forEachIndexed
            val parent = para.parentNode as Element
            var siblings = 0
            forEachChildElement(parent) { if (it.tagName == "paragraph") siblings++ }
            if (parent.tagName == "cell" && siblings <= 1) {
                fillParagraph(doc, para, templates[index], org.json.JSONArray(), pool, newTexts)
            } else {
                parent.removeChild(para)
            }
        }

        val newPool = StringBuilder()
        var originalEnd = 0
        templates.forEach { template ->
            forEachChildElement(template) { run ->
                val start = run.getAttribute("startOffset").toIntOrNull() ?: return@forEachChildElement
                val length = run.getAttribute("length").toIntOrNull() ?: return@forEachChildElement
                originalEnd = maxOf(originalEnd, start + length)
            }
        }
        val all = elements.getElementsByTagName("*")
        for (i in 0 until all.length) {
            val el = all.item(i) as Element
            if (!el.hasAttribute("startOffset")) continue
            val text = newTexts[el] ?: poolSlice(pool, el)
            el.setAttribute("startOffset", newPool.length.toString())
            el.setAttribute("length", text.length.toString())
            newPool.append(text)
        }
        if (originalEnd < pool.length) newPool.append(pool.substring(originalEnd.coerceAtLeast(0)))
        content.textContent = newPool.toString()

        val transformer = javax.xml.transform.TransformerFactory.newInstance().newTransformer()
        transformer.setOutputProperty(javax.xml.transform.OutputKeys.ENCODING, "UTF-8")
        transformer.setOutputProperty(javax.xml.transform.OutputKeys.INDENT, "no")
        val writer = java.io.StringWriter()
        transformer.transform(javax.xml.transform.dom.DOMSource(doc), javax.xml.transform.stream.StreamResult(writer))

        val safeText = newPool.toString().replace("]]>", "]]]]><![CDATA[>")
        return Regex("""<content>[\s\S]*?</content>""")
            .replace(writer.toString()) { "<content><![CDATA[$safeText]]></content>" }
    }

    private fun applyParagraphFormat(para: Element, format: org.json.JSONObject?) {
        if (format == null) return
        fun value(key: String): String? = if (format.isNull(key)) null else format.optString(key)

        value("al")?.let { para.setAttribute("Alignment", it) }
        value("lt")?.let { type ->
            val names = mutableListOf("Numbered", "Bulleted", "NumberType", "BulletType", "ListId", "ListLevel", "NumberStart")
            val attributes = para.attributes
            for (i in 0 until attributes.length) {
                val name = attributes.item(i).nodeName
                if (name.startsWith("SecListTypeLevel")) names.add(name)
            }
            names.forEach { para.removeAttribute(it) }
            if (type != "none") {
                para.setAttribute(if (type == "num") "Numbered" else "Bulleted", "true")
                para.setAttribute(if (type == "num") "NumberType" else "BulletType", value("ls") ?: "")
                para.setAttribute("ListLevel", "1")
                para.setAttribute("ListId", value("lid") ?: "1")
                value("ns")?.toIntOrNull()?.takeIf { it > 0 }?.let { para.setAttribute("NumberStart", it.toString()) }
            }
        }
        value("li")?.let { para.setAttribute("LeftIndent", it) }
        value("fi")?.let { para.setAttribute("FirstLineIndent", it) }
    }

    private fun poolSlice(pool: String, el: Element): String {
        val start = el.getAttribute("startOffset").toIntOrNull() ?: return ""
        val length = el.getAttribute("length").toIntOrNull() ?: return ""
        if (start < 0 || length <= 0 || start >= pool.length) return ""
        return pool.substring(start, (start + length).coerceAtMost(pool.length))
    }

    private fun isDataRowParagraph(paragraph: Element): Boolean {
        var node: Node? = paragraph.parentNode
        while (node is Element) {
            if (node.tagName == "row" && node.getAttribute("rowType") == "dataRow") return true
            node = node.parentNode
        }
        return false
    }

    private fun isRendered(paragraph: Element, elements: Element): Boolean {
        val containers = setOf("header", "footer", "page-break", "table", "row", "cell")
        var node: Node? = paragraph.parentNode
        while (node is Element && node !== elements) {
            if (node.tagName !in containers) return false
            node = node.parentNode
        }
        return true
    }

    private fun fillParagraph(
        doc: org.w3c.dom.Document,
        target: Element,
        template: Element,
        segments: org.json.JSONArray,
        pool: String,
        newTexts: MutableMap<Element, String>
    ) {
        val sources = mutableListOf<Element>()
        forEachChildElement(template) { sources.add(it) }
        val defaultSource = sources.firstOrNull { it.tagName == "content" }

        while (target.firstChild != null) target.removeChild(target.firstChild)

        fun textRun(source: Element?): Element {
            val run = doc.createElement("content")
            if (source != null) {
                val attributes = source.attributes
                val skipped = setOf("startOffset", "length", "fieldName", "name", "value", "default")
                for (i in 0 until attributes.length) {
                    val attribute = attributes.item(i)
                    if (attribute.nodeName !in skipped) run.setAttribute(attribute.nodeName, attribute.nodeValue)
                }
            }
            run.setAttribute("startOffset", "0")
            run.setAttribute("length", "0")
            return run
        }

        var lastRun: Element? = null
        var lastSource: Element? = null
        var lastFormat = ""
        var format: org.json.JSONObject? = null

        fun appendText(source: Element?, text: String) {
            if (text.isEmpty()) return
            val current = lastRun
            val key = listOf("b", "i", "u", "f", "z", "c", "h").joinToString { format?.optString(it).orEmpty() }
            if (current != null && source === lastSource && key == lastFormat) {
                newTexts[current] = newTexts[current].orEmpty() + text
                return
            }
            val run = textRun(source)
            format?.let { f ->
                listOf("b" to "bold", "i" to "italic", "u" to "underline").forEach { (k, name) ->
                    if (f.has(k)) {
                        if (f.optBoolean(k)) run.setAttribute(name, "true") else run.removeAttribute(name)
                    }
                }
            }
            format?.let { f ->
                if (f.has("f")) run.setAttribute("family", f.getString("f"))
                if (f.has("z")) run.setAttribute("size", f.getString("z"))
                listOf("c" to "foreground", "h" to "background").forEach { (k, name) ->
                    if (f.has(k)) {
                        val rgb = f.getString(k).removePrefix("#").toIntOrNull(16)
                        if (rgb != null) run.setAttribute(name, (rgb or (0xFF shl 24)).toString()) else run.removeAttribute(name)
                    }
                }
            }
            lastFormat = key
            target.appendChild(run)
            newTexts[run] = text
            lastRun = run
            lastSource = source
        }

        fun appendCopy(source: Element) {
            val copy = source.cloneNode(true) as Element
            target.appendChild(copy)
            newTexts[copy] = poolSlice(pool, source)
            lastRun = null
            lastSource = null
        }

        var previousSource = defaultSource
        for (i in 0 until segments.length()) {
            val segment = segments.getJSONObject(i)
            val source = sources.getOrNull(segment.optInt("r", -1))
            val text = segment.optString("t")
            format = if (segment.has("b")) segment else null
            if (segment.optBoolean("a")) {
                if (source != null) appendCopy(source)
                continue
            }
            when (source?.tagName) {
                null -> appendText(previousSource, text)
                "content" -> {
                    appendText(source, text)
                    previousSource = source
                }
                "field" -> {
                    if (!segment.isNull("o") && segment.optString("o") == text) appendCopy(source)
                    else appendText(source, text)
                }
                else -> appendText(previousSource, text)
            }
        }

        format = null
        val tail = lastRun
        if (tail != null) {
            newTexts[tail] = newTexts[tail].orEmpty() + "\n"
        } else {
            appendText(defaultSource, "\n")
        }
    }
}
