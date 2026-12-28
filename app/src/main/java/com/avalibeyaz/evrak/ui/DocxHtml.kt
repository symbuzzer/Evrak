package com.avalibeyaz.evrak.ui

import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

object DocxHtml {
    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val REL = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val DOC = "word/document.xml"
    private const val NUM = "word/numbering.xml"
    private val atomTags = setOf("w:drawing", "w:pict", "w:object", "w:fldChar", "w:instrText", "w:footnoteReference",
        "w:endnoteReference", "w:sym", "w:commentReference", "mc:AlternateContent")
    private val pOrder = listOf("w:pStyle", "w:keepNext", "w:keepLines", "w:pageBreakBefore", "w:framePr", "w:widowControl",
        "w:numPr", "w:suppressLineNumbers", "w:pBdr", "w:shd", "w:tabs", "w:suppressAutoHyphens", "w:spacing", "w:ind",
        "w:contextualSpacing", "w:jc", "w:outlineLvl", "w:rPr", "w:sectPr", "w:pPrChange")
    private val rOrder = listOf("w:rStyle", "w:rFonts", "w:b", "w:bCs", "w:i", "w:iCs", "w:caps", "w:strike", "w:color",
        "w:sz", "w:szCs", "w:highlight", "w:u", "w:shd", "w:vertAlign", "w:lang")

    private val highlights = mapOf("yellow" to "FFFF00", "green" to "00FF00", "cyan" to "00FFFF", "magenta" to "FF00FF", "red" to "FF0000", "blue" to "0000FF", "black" to "000000", "white" to "FFFFFF", "darkBlue" to "000080", "darkCyan" to "008080", "darkGreen" to "008000", "darkMagenta" to "800080", "darkRed" to "800000", "darkYellow" to "808000", "darkGray" to "808080", "lightGray" to "C0C0C0")

    private fun Element.kids() = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
    private fun Element.kid(tag: String) = kids().firstOrNull { it.tagName == tag }
    private fun Element.all(tag: String) = getElementsByTagName(tag).let { l -> (0 until l.length).map { l.item(it) as Element } }
    private fun Element.value(name: String = "w:val") = getAttribute(name).takeIf { it.isNotEmpty() }
    private fun ownRuns(p: Element) = p.all("w:r").filter { run ->
        var node = run.parentNode
        while (node != null && node.nodeName != "w:p") node = node.parentNode
        node === p
    }
    private fun pt(v: String?) = (v?.toDoubleOrNull() ?: 0.0) / 20
    private fun on(e: Element?) = e != null && e.value() !in setOf("0", "false", "none")
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private class Run(val node: Element, val text: String, val atom: Boolean, val b: Boolean, val i: Boolean, val u: Boolean, val css: String)
    private class Para(val runs: List<Run>, val align: Int, val type: String, val style: String, val id: String, val left: Double, val first: Double, val tabs: String)

    private class Docx(file: File) {
        val parts = LinkedHashMap<String, ByteArray>()
        init {
            ZipFile(file).use { zip ->
                zip.entries().asSequence().forEach { e -> parts[e.name] = zip.getInputStream(e).use { it.readBytes() } }
            }
        }
        fun xml(name: String): Element? = parts[name]?.let {
            DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(it.inputStream()).documentElement
        }
        val document = xml(DOC)!!
        val styles = xml("word/styles.xml")
        var numbering = xml(NUM)
        val byId = styles?.all("w:style").orEmpty().associateBy { it.getAttribute("w:styleId") }
        val defaultStyle = byId.values.firstOrNull { it.getAttribute("w:type") == "paragraph" && it.getAttribute("w:default") == "1" }
            ?.getAttribute("w:styleId")
        val paragraphs = document.all("w:p")
        val tabStep = xml("word/settings.xml")?.all("w:defaultTabStop")?.firstOrNull()?.value()?.toDoubleOrNull()
            ?.takeIf { it > 0 }?.div(20) ?: 35.45

        fun chain(id: String?): List<Element> {
            val list = mutableListOf<Element>()
            var s = byId[id]
            while (s != null && s !in list) {
                list.add(0, s)
                s = byId[s.kid("w:basedOn")?.value()]
            }
            return list
        }

        fun merge(into: MutableMap<String, Element>, props: Element?) {
            props?.kids()?.forEach { child ->
                val old = into[child.tagName]
                into[child.tagName] = if (old != null && child.tagName in setOf("w:ind", "w:rFonts", "w:spacing")) {
                    (old.cloneNode(true) as Element).also { c ->
                        for (n in 0 until child.attributes.length) c.setAttribute(child.attributes.item(n).nodeName, child.attributes.item(n).nodeValue)
                    }
                } else child
            }
        }

        fun model(p: Element): Para {
            val direct = p.kid("w:pPr")
            val inherited = chain(direct?.kid("w:pStyle")?.value() ?: defaultStyle)
            val props = mutableMapOf<String, Element>()
            merge(props, styles?.all("w:pPrDefault")?.firstOrNull()?.kid("w:pPr"))
            inherited.forEach { merge(props, it.kid("w:pPr")) }
            val numPr = direct?.kid("w:numPr") ?: props["w:numPr"]
            val numId = numPr?.kid("w:numId")?.value()?.takeIf { it != "0" }
            val level = numPr?.kid("w:ilvl")?.value() ?: "0"
            val abstractId = numbering?.all("w:num")?.firstOrNull { it.getAttribute("w:numId") == numId }?.kid("w:abstractNumId")?.value()
            val lvl = numbering?.all("w:abstractNum")?.firstOrNull { it.getAttribute("w:abstractNumId") == abstractId }
                ?.all("w:lvl")?.firstOrNull { it.getAttribute("w:ilvl") == level }
            merge(props, lvl?.kid("w:pPr"))
            merge(props, direct)

            val tabs = sequenceOf(styles?.all("w:pPrDefault")?.firstOrNull()?.kid("w:pPr"))
                .plus(inherited.map { it.kid("w:pPr") }).plus(direct)
                .flatMap { it?.kid("w:tabs")?.kids().orEmpty().asSequence() }
                .fold(sortedSetOf<Double>()) { set, tab ->
                    val position = pt(tab.value("w:pos"))
                    if (tab.value() == "clear") set.remove(position) else set.add(position)
                    set
                }.joinToString(",")
            var type = "none"
            var listStyle = ""
            if (lvl != null) {
                val format = lvl.kid("w:numFmt")?.value()
                val text = lvl.kid("w:lvlText")?.value().orEmpty()
                if (format == "bullet") {
                    type = "bul"
                    listStyle = "BULLET_TYPE_ELLIPSE"
                } else {
                    type = "num"
                    val kind = when (format) {
                        "lowerLetter" -> "CHAR_SMALL"
                        "upperLetter" -> "CHAR_BIG"
                        "lowerRoman" -> "ROMAN_SMALL"
                        "upperRoman" -> "ROMAN_BIG"
                        else -> "NUMBER"
                    }
                    val end = if (text.endsWith(")")) "PARENTHESIS" else if (text.endsWith("-") && kind == "NUMBER") "TRE" else "DOT"
                    listStyle = "NUMBER_TYPE_${kind}_$end"
                }
            }

            val runs = ownRuns(p).map { r ->
                val own = r.kid("w:rPr")
                val rp = mutableMapOf<String, Element>()
                merge(rp, styles?.all("w:rPrDefault")?.firstOrNull()?.kid("w:rPr"))
                inherited.forEach { merge(rp, it.kid("w:rPr")) }
                chain(own?.kid("w:rStyle")?.value()).forEach { merge(rp, it.kid("w:rPr")) }
                merge(rp, own)
                val text = r.kids().joinToString("") {
                    when (it.tagName) {
                        "w:t" -> it.textContent.replace('\u00a0', ' ')
                        "w:tab" -> "\t"
                        "w:br", "w:cr" -> "\u2028"
                        "w:noBreakHyphen" -> "\u2011"
                        "w:softHyphen" -> "\u00ad"
                        else -> ""
                    }
                }
                val b = on(rp["w:b"])
                val i = on(rp["w:i"])
                val u = on(rp["w:u"])
                var css = "font-family:'${(rp["w:rFonts"]?.value("w:ascii") ?: "Times New Roman").replace("'", "")}';" +
                    "font-size:${(rp["w:sz"]?.value()?.toDoubleOrNull() ?: 20.0) / 2}pt;"
                if (b) css += "font-weight:bold;"
                if (i) css += "font-style:italic;"
                if (u) css += "text-decoration:underline;"
                rp["w:color"]?.value()?.takeIf { it.length == 6 }?.let { css += "color:#$it;" }
                val fill = highlights[rp["w:highlight"]?.value()] ?: rp["w:shd"]?.value("w:fill")?.takeIf { it.length == 6 && it != "auto" }
                fill?.let { css += "background-color:#$it;" }
                Run(r, text, r.kids().any { it.tagName in atomTags || (it.tagName == "w:br" && it.value("w:type") in setOf("page", "column")) }, b, i, u, css)
            }

            val ind = props["w:ind"]
            val align = when (props["w:jc"]?.value()) {
                "center" -> 1
                "right", "end" -> 2
                "both", "distribute" -> 3
                else -> 0
            }
            return Para(runs, align, type, listStyle, numId.orEmpty(), pt(ind?.value("w:left") ?: ind?.value("w:start")),
                ind?.value("w:hanging")?.let { -pt(it) } ?: pt(ind?.value("w:firstLine")), tabs)
        }
    }

    fun toHtml(file: File): String {
        val docx = Docx(file)
        val index = docx.paragraphs.withIndex().associate { it.value to it.index }
        val counters = mutableMapOf<String, Int>()

        fun paragraph(p: Element): String {
            val m = docx.model(p)
            val inner = StringBuilder()
            m.runs.forEachIndexed { r, run ->
                if (run.atom) {
                    val label = if (run.node.all("w:drawing").isNotEmpty() || run.node.all("w:pict").isNotEmpty()) "🖼" else ""
                    inner.append("<span data-r=\"$r\" data-k=\"atom\" contenteditable=\"false\">$label</span>")
                } else {
                    Regex("\t|\u2028|[^\t\u2028]+").findAll(run.text).forEach {
                        inner.append(when (it.value) {
                            "\t" -> "<span data-r=\"$r\" data-k=\"tab\" class=\"udf-tab\" contenteditable=\"false\">&nbsp;</span>"
                            "\u2028" -> "<span data-r=\"$r\" data-k=\"tab\" contenteditable=\"false\"><span style=\"display:none\">\u2028</span><br></span>"
                            else -> "<span data-r=\"$r\" style=\"${esc(run.css)}\">${esc(it.value)}</span>"
                        })
                    }
                }
            }
            if (inner.isEmpty()) inner.append("<br>")
            val list = m.type != "none"
            val align = listOf("left", "center", "right", "justify")[m.align]
            val padding = if (list) (m.left - 25).coerceAtLeast(0.0) else m.left
            val content = if (list) {
                val n = (counters[m.id] ?: 0) + 1
                counters[m.id] = n
                val marker = if (m.type == "bul") "●" else "$n" + if (m.style.endsWith("PARENTHESIS")) ")" else "."
                "<div class=\"udf-list-row\" style=\"grid-template-columns:minmax(25pt,max-content) 1fr\">" +
                    "<div class=\"udf-list-marker\" data-k=\"skip\" contenteditable=\"false\">$marker&nbsp;</div>" +
                    "<div class=\"udf-list-content\">$inner</div></div>"
            } else inner.toString()
            return "<div class=\"udf-paragraph\" data-tabs=\"${m.tabs}\" data-step=\"${docx.tabStep}\" data-p=\"${index[p]}\" data-al=\"${m.align}\" data-lt=\"${m.type}\" " +
                "data-ls=\"${m.style}\" data-lid=\"${m.id}\" data-li=\"${m.left}\" data-ns=\"0\" style=\"text-align:$align;" +
                "padding-left:${padding}pt;text-indent:${if (list) 0.0 else m.first}pt;\">$content</div>"
        }

        fun container(e: Element): String = e.kids().joinToString("") { child ->
            when (child.tagName) {
                "w:p" -> paragraph(child)
                "w:tbl" -> "<table class=\"udf-table\"><tbody>" + child.all("w:tr").filter { it.parentNode === child }.joinToString("") { row ->
                    "<tr>" + row.kids().filter { it.tagName == "w:tc" }.joinToString("") { cell ->
                        val span = cell.kid("w:tcPr")?.kid("w:gridSpan")?.value() ?: "1"
                        "<td colspan=\"$span\" style=\"border:1px solid #888\">${container(cell)}</td>"
                    } + "</tr>"
                } + "</tbody></table>"
                "w:sdt", "w:sdtContent" -> container(child)
                else -> ""
            }
        }

        val section = docx.document.all("w:sectPr").lastOrNull()
        val size = section?.kid("w:pgSz")
        val margins = section?.kid("w:pgMar")
        fun dim(e: Element?, name: String, fallback: Double) = e?.value("w:$name")?.let { pt(it) } ?: fallback
        return UdfToHtmlConverter.wrapUdfHtml(
            container(docx.document.kid("w:body")!!),
            dim(size, "w", 595.3), dim(size, "h", 841.9),
            dim(margins, "top", 70.9), dim(margins, "bottom", 70.9), dim(margins, "left", 70.9), dim(margins, "right", 70.9)
        )
    }

    fun save(file: File, blocksJson: String): Boolean = try {
        val docx = Docx(file)
        val xml = docx.document.ownerDocument
        val json = JSONArray(blocksJson)
        val blocks = (0 until json.length()).map { json.getJSONObject(it) }
            .groupBy { it.getInt("p").coerceIn(0, docx.paragraphs.size - 1) }

        docx.paragraphs.forEachIndexed { index, p ->
            val parent = p.parentNode as Element
            if (parent.tagName !in setOf("w:body", "w:tc", "w:sdtContent")) return@forEachIndexed
            val group = blocks[index]
            if (group == null) {
                val onlyInCell = parent.tagName == "w:tc" && parent.kids().count { it.tagName == "w:p" } <= 1
                if (!onlyInCell && p.kid("w:pPr")?.kid("w:sectPr") == null) parent.removeChild(p)
                return@forEachIndexed
            }
            val model = docx.model(p)
            if (group.size == 1 && unchanged(model, group[0])) return@forEachIndexed
            val template = p.cloneNode(true) as Element
            val next = p.nextSibling
            group.forEachIndexed { k, block ->
                val target = if (k == 0) p else (template.cloneNode(true) as Element).also {
                    parent.insertBefore(it, next)
                    it.kid("w:pPr")?.let { pr -> pr.kid("w:sectPr")?.let { s -> pr.removeChild(s) } }
                }
                fill(docx, target, ownRuns(template), model, block)
            }
        }

        docx.parts[DOC] = bytes(docx.document)
        docx.numbering?.let { addNumberingPart(docx, it) }
        write(file, docx.parts)
    } catch (e: Exception) {
        e.printStackTrace()
        false
    }

    private fun segments(block: JSONObject) = block.getJSONArray("s").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    private fun unchanged(model: Para, block: JSONObject): Boolean {
        val m = block.optJSONObject("m")
        if (m != null) {
            if (!m.isNull("al") && m.optString("al") != model.align.toString()) return false
            if (listOf("lt", "li", "fi").any { !m.isNull(it) }) return false
        }
        val segments = segments(block)
        val before = model.runs.withIndex().filter { it.value.atom || it.value.text.isNotEmpty() }
        val after = segments.groupBy { it.optInt("r", -1) }
        if (after.keys.toList() != before.map { it.index }) return false
        return before.all { (r, run) ->
            val list = after.getValue(r)
            if (run.atom) list.size == 1 else list.joinToString("") { it.optString("t") } == run.text &&
                list.none { s -> listOf("f", "z", "c", "h").any { s.has(it) } } && list.all { !it.has("b") || (it.optBoolean("b") == run.b && it.optBoolean("i") == run.i && it.optBoolean("u") == run.u) }
        }
    }

    private fun ordered(parent: Element, tag: String, order: List<String>): Element {
        parent.kid(tag)?.let { return it }
        val element = parent.ownerDocument.createElement(tag)
        val rank = order.indexOf(tag)
        parent.insertBefore(element, parent.kids().firstOrNull { order.indexOf(it.tagName) > rank })
        return element
    }

    private fun fill(docx: Docx, p: Element, sources: List<Element>, model: Para, block: JSONObject) {
        val xml = p.ownerDocument
        val marker = xml.createElement("marker")
        val first = p.kids().firstOrNull { it.tagName == "w:r" || it.all("w:r").isNotEmpty() }
        p.insertBefore(marker, first)
        ownRuns(p).forEach { run ->
            var parent: Node = run.parentNode
            parent.removeChild(run)
            while (parent !== p && (parent as Element).all("w:r").isEmpty()) {
                val up = parent.parentNode
                up.removeChild(parent)
                parent = up
            }
        }

        var previous = sources.firstOrNull()
        var linkSource: Node? = null
        var link: Element? = null
        fun add(source: Element?, run: Element) {
            val parent = source?.parentNode as? Element
            if (parent?.tagName == "w:hyperlink") {
                if (parent !== linkSource) {
                    link = parent.cloneNode(false) as Element
                    linkSource = parent
                    p.insertBefore(link, marker)
                }
                link!!.appendChild(run)
            } else {
                linkSource = null
                p.insertBefore(run, marker)
            }
        }

        for (segment in segments(block)) {
            val r = segment.optInt("r", -1)
            val source = sources.getOrNull(r) ?: previous
            if (segment.optBoolean("a")) {
                sources.getOrNull(r)?.let { add(it, it.cloneNode(true) as Element) }
                continue
            }
            previous = source
            val run = xml.createElement("w:r")
            source?.kid("w:rPr")?.let { run.appendChild(it.cloneNode(true)) }
            if (segment.has("b")) {
                val original = model.runs.getOrNull(r)
                listOf(Triple("b", "w:b", original?.b), Triple("i", "w:i", original?.i), Triple("u", "w:u", original?.u))
                    .forEach { (key, tag, old) ->
                        val now = segment.optBoolean(key)
                        if (now != (old ?: false)) {
                            val props = run.kid("w:rPr") ?: xml.createElement("w:rPr").also { run.insertBefore(it, run.firstChild) }
                            val e = ordered(props, tag, rOrder)
                            if (tag == "w:u") e.setAttribute("w:val", if (now) "single" else "none")
                            else if (now) e.removeAttribute("w:val") else e.setAttribute("w:val", "0")
                        }
                    }
            }
            if (listOf("f", "z", "c", "h").any { segment.has(it) }) style(run, segment)
            Regex("\t|\u2028|\n|\u2011|\u00ad|[^\t\u2028\n\u2011\u00ad]+").findAll(segment.optString("t")).forEach {
                val child = xml.createElement(when (it.value) { "\t" -> "w:tab"; "\u2028", "\n" -> "w:br"; "\u2011" -> "w:noBreakHyphen"; "\u00ad" -> "w:softHyphen"; else -> "w:t" })
                if (child.tagName == "w:t") {
                    child.setAttribute("xml:space", "preserve")
                    child.textContent = it.value
                }
                run.appendChild(child)
            }
            add(source, run)
        }
        p.removeChild(marker)

        val m = block.optJSONObject("m") ?: return
        fun has(key: String) = !m.isNull(key)
        val align = if (has("al")) m.optString("al").toIntOrNull() else null
        if ((align == null || align == model.align) && !has("lt") && !has("li") && !has("fi")) return
        val pPr = p.kid("w:pPr") ?: xml.createElement("w:pPr").also { p.insertBefore(it, p.firstChild) }
        if (align != null && align != model.align) {
            ordered(pPr, "w:jc", pOrder).setAttribute("w:val", listOf("left", "center", "right", "both")[align.coerceIn(0, 3)])
        }
        if (has("lt")) {
            val numPr = ordered(pPr, "w:numPr", pOrder)
            while (numPr.firstChild != null) numPr.removeChild(numPr.firstChild)
            val type = m.optString("lt")
            val numId = if (type == "none") "0" else numberId(docx, type, m.optString("ls"), m.optString("lid"))
            numPr.appendChild(xml.createElement("w:ilvl")).let { (it as Element).setAttribute("w:val", "0") }
            numPr.appendChild(xml.createElement("w:numId")).let { (it as Element).setAttribute("w:val", numId) }
        }
        if (has("li") || has("fi")) {
            val ind = ordered(pPr, "w:ind", pOrder)
            if (has("li")) ind.setAttribute("w:left", (m.optDouble("li") * 20).toInt().toString())
            if (has("fi")) {
                val value = (m.optDouble("fi") * 20).toInt()
                ind.removeAttribute("w:hanging")
                ind.removeAttribute("w:firstLine")
                ind.setAttribute(if (value < 0) "w:hanging" else "w:firstLine", kotlin.math.abs(value).toString())
            }
        }
    }

    private fun style(run: Element, segment: JSONObject) {
        val xml = run.ownerDocument
        val props = run.kid("w:rPr") ?: xml.createElement("w:rPr").also { run.insertBefore(it, run.firstChild) }
        fun drop(tag: String) { props.kid(tag)?.let { props.removeChild(it) } }
        fun set(tag: String, value: String) {
            drop(tag)
            ordered(props, tag, rOrder).setAttribute("w:val", value)
        }
        if (segment.has("f")) {
            drop("w:rFonts")
            val fonts = ordered(props, "w:rFonts", rOrder)
            listOf("w:ascii", "w:hAnsi", "w:cs", "w:eastAsia").forEach { fonts.setAttribute(it, segment.getString("f")) }
        }
        segment.optString("z").toDoubleOrNull()?.let {
            val half = (it * 2).toInt().toString()
            set("w:sz", half)
            set("w:szCs", half)
        }
        if (segment.has("c")) set("w:color", segment.getString("c").removePrefix("#"))
        if (segment.has("h")) {
            drop("w:highlight")
            drop("w:shd")
            val hex = segment.getString("h").removePrefix("#")
            val named = highlights.entries.firstOrNull { it.value.equals(hex, true) }?.key
            if (named != null) set("w:highlight", named)
            else if (hex.isNotEmpty()) {
                val shade = ordered(props, "w:shd", rOrder)
                shade.setAttribute("w:val", "clear")
                shade.setAttribute("w:fill", hex)
            }
        }
    }

    private val newLists = java.util.WeakHashMap<Docx, MutableMap<String, String>>()

    private fun numberId(docx: Docx, type: String, style: String, listId: String): String {
        val existing = docx.paragraphs.map { docx.model(it) }.firstOrNull { it.id == listId && it.type == type && it.style == style }
        if (existing != null) return existing.id
        return newLists.getOrPut(docx) { mutableMapOf() }.getOrPut("$listId|$style") {
            val root = docx.numbering ?: DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse("<w:numbering xmlns:w=\"$W\"/>".byteInputStream()).documentElement.also { docx.numbering = it }
            val xml = root.ownerDocument
            fun next(tag: String, attr: String) = (root.all(tag).maxOfOrNull { it.getAttribute(attr).toIntOrNull() ?: 0 } ?: 0) + 1
            val abstractId = next("w:abstractNum", "w:abstractNumId").toString()
            val numId = next("w:num", "w:numId").toString()
            fun element(tag: String, value: String? = null) = xml.createElement(tag).also { if (value != null) it.setAttribute("w:val", value) }
            val format = when {
                type == "bul" -> "bullet"
                "CHAR_SMALL" in style -> "lowerLetter"
                "CHAR_BIG" in style -> "upperLetter"
                "ROMAN_SMALL" in style -> "lowerRoman"
                "ROMAN_BIG" in style -> "upperRoman"
                else -> "decimal"
            }
            val text = if (type == "bul") "•" else "%1" + if ("PARENTHESIS" in style) ")" else if ("TRE" in style) "-" else "."
            val abstract = element("w:abstractNum")
            abstract.setAttribute("w:abstractNumId", abstractId)
            val level = element("w:lvl")
            level.setAttribute("w:ilvl", "0")
            listOf(element("w:start", "1"), element("w:numFmt", format), element("w:lvlText", text)).forEach { level.appendChild(it) }
            val ind = element("w:ind")
            ind.setAttribute("w:left", "500")
            ind.setAttribute("w:hanging", "500")
            level.appendChild(element("w:pPr")).appendChild(ind)
            abstract.appendChild(level)
            root.insertBefore(abstract, root.kid("w:num"))
            val num = element("w:num")
            num.setAttribute("w:numId", numId)
            num.appendChild(element("w:abstractNumId", abstractId))
            root.appendChild(num)
            numId
        }
    }

    private fun addNumberingPart(docx: Docx, numbering: Element) {
        val isNew = NUM !in docx.parts
        docx.parts[NUM] = bytes(numbering)
        if (!isNew) return
        fun patch(name: String, end: String, entry: String) {
            docx.parts[name] = docx.parts.getValue(name).toString(Charsets.UTF_8).replace(end, "$entry$end").toByteArray()
        }
        patch("[Content_Types].xml", "</Types>",
            "<Override PartName=\"/$NUM\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.numbering+xml\"/>")
        val rels = "word/_rels/document.xml.rels"
        if (rels !in docx.parts) docx.parts[rels] =
            "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\"></Relationships>".toByteArray()
        patch(rels, "</Relationships>", "<Relationship Id=\"rIdEvrakNum\" Type=\"$REL/numbering\" Target=\"numbering.xml\"/>")
    }

    private fun bytes(root: Element): ByteArray = ByteArrayOutputStream().also {
        TransformerFactory.newInstance().newTransformer().transform(DOMSource(root.ownerDocument), StreamResult(it))
    }.toByteArray()

    private fun write(file: File, parts: Map<String, ByteArray>): Boolean {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.tmp")
        ZipOutputStream(temp.outputStream()).use { zos ->
            parts.forEach { (name, data) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(data)
                zos.closeEntry()
            }
        }
        return temp.renameTo(file)
    }

    fun createEmpty(file: File): Boolean = try {
        val pkg = "http://schemas.openxmlformats.org/package/2006"
        write(file, mapOf(
            "[Content_Types].xml" to ("<Types xmlns=\"$pkg/content-types\"><Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Default Extension=\"xml\" ContentType=\"application/xml\"/><Override PartName=\"/$DOC\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>" +
                "<Override PartName=\"/word/settings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml\"/></Types>").toByteArray(),
            "word/settings.xml" to "<w:settings xmlns:w=\"$W\"><w:defaultTabStop w:val=\"720\"/></w:settings>".toByteArray(),
            "word/_rels/document.xml.rels" to "<Relationships xmlns=\"$pkg/relationships\"><Relationship Id=\"rId1\" Type=\"$REL/settings\" Target=\"settings.xml\"/></Relationships>".toByteArray(),
            "_rels/.rels" to "<Relationships xmlns=\"$pkg/relationships\"><Relationship Id=\"rId1\" Type=\"$REL/officeDocument\" Target=\"$DOC\"/></Relationships>".toByteArray(),
            DOC to ("<w:document xmlns:w=\"$W\"><w:body><w:p><w:r><w:rPr><w:rFonts w:ascii=\"Times New Roman\" w:hAnsi=\"Times New Roman\"/><w:sz w:val=\"24\"/></w:rPr><w:t></w:t></w:r></w:p>" +
                "<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/><w:pgMar w:top=\"850\" w:right=\"850\" w:bottom=\"850\" w:left=\"850\"/></w:sectPr></w:body></w:document>").toByteArray()
        ))
    } catch (e: Exception) {
        e.printStackTrace()
        false
    }
}
