package com.nob.flymacro.core.inspection

import java.io.ByteArrayOutputStream
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

// Writes small Excel files. Not CSV, because there Excel reads commas and points in a different way in each country.

/** A cell can be a text, a number, a [Moment], a [Share], some [Degrees], or null for an empty one. */
internal class Sheet(val name: String, val header: List<String>, val rows: List<List<Any?>>)

internal class Moment(val timeMs: Long)

internal class Share(val percent: Int)

internal class Degrees(val value: Double)

internal fun workbook(zone: TimeZone, vararg sheets: Sheet): ByteArray {
    val bytes = ByteArrayOutputStream()
    ZipOutputStream(bytes).use { zip ->
        fun add(name: String, content: String) {
            zip.putNextEntry(ZipEntry(name))
            zip.write((XML + content).encodeToByteArray())
            zip.closeEntry()
        }

        fun <T> each(items: Iterable<T>, write: (T) -> String) = items.joinToString("", transform = write)
        val numbers = 1..sheets.size
        add(
            "[Content_Types].xml",
            "<Types xmlns=\"$PACKAGE/content-types\">" +
                "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>" +
                "<Override PartName=\"/xl/workbook.xml\" ContentType=\"$CONTENT.sheet.main+xml\"/>" +
                "<Override PartName=\"/xl/styles.xml\" ContentType=\"$CONTENT.styles+xml\"/>" +
                each(numbers) { "<Override PartName=\"/xl/worksheets/sheet$it.xml\" ContentType=\"$CONTENT.worksheet+xml\"/>" } +
                "</Types>",
        )
        add(
            "_rels/.rels",
            "<Relationships xmlns=\"$PACKAGE/relationships\">" +
                "<Relationship Id=\"rId1\" Type=\"$RELATION/officeDocument\" Target=\"xl/workbook.xml\"/></Relationships>",
        )
        add(
            "xl/workbook.xml",
            "<workbook xmlns=\"$MAIN\" xmlns:r=\"$RELATION\"><sheets>" +
                each(numbers) { "<sheet name=\"${xml(sheets[it - 1].name)}\" sheetId=\"$it\" r:id=\"rId$it\"/>" } +
                "</sheets></workbook>",
        )
        add(
            "xl/_rels/workbook.xml.rels",
            "<Relationships xmlns=\"$PACKAGE/relationships\">" +
                each(numbers) { "<Relationship Id=\"rId$it\" Type=\"$RELATION/worksheet\" Target=\"worksheets/sheet$it.xml\"/>" } +
                "<Relationship Id=\"rId${sheets.size + 1}\" Type=\"$RELATION/styles\" Target=\"styles.xml\"/></Relationships>",
        )
        add("xl/styles.xml", STYLES)
        sheets.forEachIndexed { i, sheet -> add("xl/worksheets/sheet${i + 1}.xml", contentOf(sheet, zone)) }
    }
    return bytes.toByteArray()
}

/** A text that is safe inside XML. */
internal fun xml(text: String) = text.filter { it >= ' ' || it == '\t' || it == '\n' }
    .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun contentOf(sheet: Sheet, zone: TimeZone) = buildString {
    append("<worksheet xmlns=\"$MAIN\"><sheetViews><sheetView workbookViewId=\"0\">")
    append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/></sheetView></sheetViews><cols>")
    sheet.header.forEachIndexed { i, title ->
        val longest = sheet.rows.maxOfOrNull { (it.getOrNull(i) as? String)?.length ?: 0 } ?: 0
        val width = maxOf(title.length, longest, SMALLEST_WIDTH).coerceAtMost(LARGEST_WIDTH) + 2
        append("<col min=\"${i + 1}\" max=\"${i + 1}\" width=\"$width\" customWidth=\"1\"/>")
    }
    append("</cols><sheetData>")
    (listOf(sheet.header) + sheet.rows).forEachIndexed { i, row ->
        append("<row r=\"${i + 1}\">")
        row.forEachIndexed { column, cell ->
            val place = "${'A' + column}${i + 1}"
            when (cell) {
                null -> append("<c r=\"$place\"/>")
                is String -> text(place, cell, if (i == 0) HEADER else PLAIN)
                is Moment -> number(place, (cell.timeMs + zone.getOffset(cell.timeMs)) / MS_PER_DAY + DAYS_BEFORE_1970, TIME)
                is Share -> number(place, cell.percent / 100.0, PERCENT)
                is Degrees -> number(place, cell.value, COORDINATE)
                else -> number(place, cell, PLAIN)
            }
        }
        append("</row>")
    }
    append("</sheetData></worksheet>")
}

private fun StringBuilder.text(place: String, value: String, style: Int) {
    append("<c r=\"$place\" s=\"$style\" t=\"inlineStr\"><is><t xml:space=\"preserve\">").append(xml(value)).append("</t></is></c>")
}

private fun StringBuilder.number(place: String, value: Any, style: Int) {
    append("<c r=\"$place\" s=\"$style\"><v>").append(value).append("</v></c>")
}

private const val XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>\n"
private const val PACKAGE = "http://schemas.openxmlformats.org/package/2006"
private const val MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
private const val RELATION = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
private const val CONTENT = "application/vnd.openxmlformats-officedocument.spreadsheetml"
private const val SMALLEST_WIDTH = 10
private const val LARGEST_WIDTH = 50

/** Excel counts time in days since the end of 1899. */
private const val MS_PER_DAY = 86_400_000.0
private const val DAYS_BEFORE_1970 = 25_569

// Positions in cellXfs, below.
private const val PLAIN = 0
private const val HEADER = 1
private const val TIME = 2
private const val PERCENT = 3
private const val COORDINATE = 4

private const val STYLES = "<styleSheet xmlns=\"$MAIN\">" +
    "<numFmts count=\"2\"><numFmt numFmtId=\"164\" formatCode=\"yyyy\\-mm\\-dd\\ hh:mm:ss\"/>" +
    "<numFmt numFmtId=\"165\" formatCode=\"0.0000000\"/></numFmts>" +
    "<fonts count=\"2\"><font><sz val=\"11\"/><name val=\"Calibri\"/></font>" +
    "<font><b/><sz val=\"11\"/><name val=\"Calibri\"/></font></fonts>" +
    "<fills count=\"2\"><fill><patternFill patternType=\"none\"/></fill><fill><patternFill patternType=\"gray125\"/></fill></fills>" +
    "<borders count=\"1\"><border><left/><right/><top/><bottom/><diagonal/></border></borders>" +
    "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>" +
    "<cellXfs count=\"5\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>" +
    "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyFont=\"1\"/>" +
    "<xf numFmtId=\"164\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
    "<xf numFmtId=\"9\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/>" +
    "<xf numFmtId=\"165\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\" applyNumberFormat=\"1\"/></cellXfs></styleSheet>"
