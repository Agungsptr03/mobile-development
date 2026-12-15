package com.asik.ai.domain.parser

import com.asik.ai.data.model.FinancialTransaction
import com.asik.ai.data.model.ParseResult
import com.asik.ai.data.model.TransactionType
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream

object SpreadsheetParser {

    private const val MAX_FILE_BYTES = 5 * 1024 * 1024 // 5 MB
    private const val MAX_ZIP_ENTRIES = 60
    private const val MAX_XML_ENTRY_BYTES = 5 * 1024 * 1024 // 5 MB uncompressed
    private const val MAX_ROWS = 5_000

    fun parseCsv(inputStream: InputStream): ParseResult {
        val rawBytes = readBoundedBytes(inputStream, MAX_FILE_BYTES)
        val rawText = String(rawBytes, StandardCharsets.UTF_8)
        return parseCsvText(rawText)
    }

    fun parseCsvText(rawText: String): ParseResult {
        val cleaned = rawText.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) {
            throw IllegalArgumentException("File CSV kosong dan tidak memiliki data transaksi.")
        }

        val lines = splitLogicalCsvLines(cleaned)
        if (lines.size < 2) {
            throw IllegalArgumentException("File CSV minimal harus memiliki 1 baris header dan 1 baris data.")
        }

        val delimiter = detectDelimiter(lines.first())
        val rows = mutableListOf<List<String>>()
        for (line in lines) {
            if (line.isBlank()) continue
            rows.add(parseCsvRow(line, delimiter))
            if (rows.size > MAX_ROWS + 1) break
        }

        return mapRowsToTransactions(rows)
    }

    fun parseXlsx(inputStream: InputStream): ParseResult {
        val zipBytes = readBoundedBytes(inputStream, MAX_FILE_BYTES)
        var sharedStringsXml: ByteArray? = null
        var firstSheetXml: ByteArray? = null
        var entryCount = 0

        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                entryCount++
                if (entryCount > MAX_ZIP_ENTRIES) {
                    throw IllegalArgumentException("Struktur file XLSX terlalu kompleks atau melebihi batas keamanan.")
                }

                val name = entry.name.lowercase(Locale.ROOT)
                if (!entry.isDirectory) {
                    when {
                        name == "xl/sharedstrings.xml" -> {
                            sharedStringsXml = readBoundedBytes(zis, MAX_XML_ENTRY_BYTES)
                        }
                        name == "xl/worksheets/sheet1.xml" -> {
                            firstSheetXml = readBoundedBytes(zis, MAX_XML_ENTRY_BYTES)
                        }
                        firstSheetXml == null && name.startsWith("xl/worksheets/sheet") && name.endsWith(".xml") -> {
                            firstSheetXml = readBoundedBytes(zis, MAX_XML_ENTRY_BYTES)
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }

        val sheetBytes = firstSheetXml
            ?: throw IllegalArgumentException("Worksheet tidak ditemukan di dalam file XLSX.")

        val sharedStrings = sharedStringsXml?.let { parseSharedStrings(it) } ?: emptyList()
        val rows = parseWorksheetRows(sheetBytes, sharedStrings)
        if (rows.size < 2) {
            throw IllegalArgumentException("File XLSX minimal harus berisi header dan minimal 1 baris transaksi.")
        }

        return mapRowsToTransactions(rows)
    }

    private fun mapRowsToTransactions(rows: List<List<String>>): ParseResult {
        val warnings = mutableListOf<String>()
        if (rows.size > MAX_ROWS + 1) {
            warnings.add("Data melebihi $MAX_ROWS baris; hanya $MAX_ROWS baris pertama yang diproses.")
        }

        val headers = rows.first().map { normalizeHeader(it) }
        val dateIdx = findColumnIndex(headers, listOf("tanggal", "date", "tgl", "waktu", "periode", "bulan", "month"))
        val categoryIdx = findColumnIndex(headers, listOf("kategori", "category", "pos", "akun", "divisi", "item"))
        val typeIdx = findColumnIndex(headers, listOf("tipe", "jenis", "type", "arus", "flow", "status"))
        val amountIdx = findColumnIndex(headers, listOf("nominal", "jumlah", "amount", "total", "nilai", "harga", "rp"))
        val incomeColIdx = findColumnIndex(headers, listOf("pemasukan", "pendapatan", "omzet", "income", "revenue", "masuk", "kredit"))
        val expenseColIdx = findColumnIndex(headers, listOf("pengeluaran", "biaya", "beban", "expense", "cost", "keluar", "debit"))
        val descIdx = findColumnIndex(headers, listOf("deskripsi", "keterangan", "catatan", "description", "note", "uraian"))
        val feedbackIdx = findColumnIndex(headers, listOf("ulasan", "feedback", "review", "sentimen", "komentar", "pelanggan", "customer"))

        val hasDualAmountColumns = incomeColIdx >= 0 || expenseColIdx >= 0
        if (amountIdx < 0 && !hasDualAmountColumns) {
            throw IllegalArgumentException(
                "Kolom nominal tidak ditemukan. Gunakan header seperti: tanggal, kategori, tipe, nominal (atau pemasukan & pengeluaran)."
            )
        }

        val transactions = mutableListOf<FinancialTransaction>()
        var skippedRows = 0

        for (rowIndex in 1 until minOf(rows.size, MAX_ROWS + 1)) {
            val row = rows[rowIndex]
            if (row.all { it.isBlank() }) continue

            val date = sanitizeCell(cellAt(row, dateIdx)).ifBlank { "Baris $rowIndex" }
            val rawCategory = sanitizeCell(cellAt(row, categoryIdx)).ifBlank { "Operasional Umum" }
            val description = sanitizeCell(cellAt(row, descIdx))
            val feedback = sanitizeCell(cellAt(row, feedbackIdx))

            if (amountIdx >= 0) {
                val parsedAmount = parseNumber(cellAt(row, amountIdx))
                if (parsedAmount == null || parsedAmount == 0.0) {
                    skippedRows++
                    continue
                }

                val rawType = cellAt(row, typeIdx)
                val resolvedType = resolveTransactionType(rawType, rawCategory, parsedAmount)
                transactions.add(
                    FinancialTransaction(
                        date = date,
                        category = rawCategory,
                        type = resolvedType,
                        amount = kotlin.math.abs(parsedAmount),
                        description = description,
                        customerFeedback = feedback
                    )
                )
            } else {
                val incVal = parseNumber(cellAt(row, incomeColIdx)) ?: 0.0
                val expVal = parseNumber(cellAt(row, expenseColIdx)) ?: 0.0
                if (incVal == 0.0 && expVal == 0.0) {
                    skippedRows++
                    continue
                }
                if (incVal > 0.0) {
                    transactions.add(
                        FinancialTransaction(
                            date = date,
                            category = rawCategory,
                            type = TransactionType.INCOME,
                            amount = incVal,
                            description = description,
                            customerFeedback = feedback
                        )
                    )
                }
                if (expVal > 0.0) {
                    transactions.add(
                        FinancialTransaction(
                            date = date,
                            category = rawCategory,
                            type = TransactionType.EXPENSE,
                            amount = expVal,
                            description = description,
                            customerFeedback = if (incVal > 0.0) "" else feedback
                        )
                    )
                }
            }
        }

        if (transactions.isEmpty()) {
            throw IllegalArgumentException("Tidak ada baris transaksi valid yang berhasil dibaca dari file.")
        }

        if (skippedRows > 0) {
            warnings.add("$skippedRows baris dilewati karena nilai nominal kosong atau tidak valid.")
        }

        return ParseResult(transactions = transactions, warnings = warnings)
    }

    private fun resolveTransactionType(rawType: String, category: String, amount: Double): TransactionType {
        val normType = rawType.trim().lowercase(Locale.ROOT)
        val normCat = category.trim().lowercase(Locale.ROOT)

        val incomeTokens = listOf("pemasukan", "pendapatan", "penjualan", "income", "revenue", "masuk", "sales", "omzet", "in", "kredit")
        val expenseTokens = listOf("pengeluaran", "biaya", "beban", "expense", "cost", "keluar", "beli", "pembelian", "out", "debit", "gaji", "sewa")

        return when {
            incomeTokens.any { normType.contains(it) } -> TransactionType.INCOME
            expenseTokens.any { normType.contains(it) } -> TransactionType.EXPENSE
            amount < 0.0 -> TransactionType.EXPENSE
            incomeTokens.any { normCat.contains(it) } -> TransactionType.INCOME
            else -> TransactionType.EXPENSE
        }
    }

    internal fun parseNumber(raw: String): Double? {
        var cleaned = raw.trim()
        if (cleaned.isEmpty()) return null

        val isParenthesesNegative = cleaned.startsWith("(") && cleaned.endsWith(")")
        cleaned = cleaned
            .replace("Rp", "", ignoreCase = true)
            .replace("IDR", "", ignoreCase = true)
            .replace("$", "")
            .replace(" ", "")
            .replace("(", "")
            .replace(")", "")

        if (cleaned.isEmpty()) return null

        val hasDot = cleaned.contains('.')
        val hasComma = cleaned.contains(',')

        cleaned = when {
            hasDot && hasComma -> {
                if (cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.')) {
                    // Format Indonesia: 1.500.000,50
                    cleaned.replace(".", "").replace(",", ".")
                } else {
                    // Format US: 1,500,000.50
                    cleaned.replace(",", "")
                }
            }
            hasDot -> {
                val parts = cleaned.split('.')
                if (parts.size > 2 || (parts.size == 2 && parts[1].length == 3)) {
                    cleaned.replace(".", "")
                } else {
                    cleaned
                }
            }
            hasComma -> {
                val parts = cleaned.split(',')
                if (parts.size > 2 || (parts.size == 2 && parts[1].length == 3)) {
                    cleaned.replace(",", "")
                } else {
                    cleaned.replace(",", ".")
                }
            }
            else -> cleaned
        }

        val value = cleaned.toDoubleOrNull() ?: return null
        return if (isParenthesesNegative) -kotlin.math.abs(value) else value
    }

    private fun sanitizeCell(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return ""
        val first = trimmed.first()
        return if (first == '=' || first == '+' || first == '@' || (first == '-' && trimmed.length > 1 && !trimmed[1].isDigit())) {
            trimmed.drop(1).trim()
        } else {
            trimmed
        }
    }

    private fun normalizeHeader(header: String): String {
        return header.trim()
            .lowercase(Locale.ROOT)
            .replace("_", " ")
            .replace("-", " ")
    }

    private fun findColumnIndex(headers: List<String>, candidates: List<String>): Int {
        for (candidate in candidates) {
            val exact = headers.indexOfFirst { it == candidate }
            if (exact >= 0) return exact
        }
        for (candidate in candidates) {
            val partial = headers.indexOfFirst { it.contains(candidate) }
            if (partial >= 0) return partial
        }
        return -1
    }

    private fun cellAt(row: List<String>, index: Int): String {
        return if (index in row.indices) row[index] else ""
    }

    private fun detectDelimiter(headerLine: String): Char {
        val commaCount = headerLine.count { it == ',' }
        val semicolonCount = headerLine.count { it == ';' }
        val tabCount = headerLine.count { it == '\t' }
        return when {
            semicolonCount > commaCount && semicolonCount >= tabCount -> ';'
            tabCount > commaCount && tabCount > semicolonCount -> '\t'
            else -> ','
        }
    }

    private fun splitLogicalCsvLines(text: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '"') {
                inQuotes = !inQuotes
                current.append(ch)
            } else if ((ch == '\n' || ch == '\r') && !inQuotes) {
                if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') {
                    i++
                }
                result.add(current.toString())
                current.setLength(0)
            } else {
                current.append(ch)
            }
            i++
        }
        if (current.isNotEmpty()) {
            result.add(current.toString())
        }
        return result
    }

    private fun parseCsvRow(line: String, delimiter: Char): List<String> {
        val fields = mutableListOf<String>()
        val sb = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        sb.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    fields.add(sb.toString().trim())
                    sb.setLength(0)
                }
                else -> sb.append(ch)
            }
            i++
        }
        fields.add(sb.toString().trim())
        return fields
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        var insideSi = false
        var insideText = false
        val buffer = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "si" -> {
                            insideSi = true
                            buffer.setLength(0)
                        }
                        "t" -> if (insideSi) insideText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideSi && insideText) {
                        buffer.append(parser.text.orEmpty())
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "t" -> insideText = false
                        "si" -> {
                            strings.add(buffer.toString())
                            insideSi = false
                        }
                    }
                }
            }
            event = parser.next()
        }
        return strings
    }

    private fun parseWorksheetRows(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rows = mutableListOf<List<String>>()
        val factory = XmlPullParserFactory.newInstance()
        val parser = factory.newPullParser()
        parser.setInput(ByteArrayInputStream(xmlBytes), "UTF-8")

        var currentRow: MutableList<String>? = null
        var currentColIdx = 0
        var currentCellType: String? = null
        var insideValue = false
        var insideInlineText = false
        val cellText = StringBuilder()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> {
                            currentRow = mutableListOf()
                            currentColIdx = 0
                        }
                        "c" -> {
                            val cellRef = parser.getAttributeValue(null, "r")
                            currentColIdx = cellRef?.let { columnRefToIndex(it) } ?: currentColIdx
                            currentCellType = parser.getAttributeValue(null, "t")
                            cellText.setLength(0)
                        }
                        "v" -> insideValue = true
                        "t" -> if (currentCellType == "inlineStr") insideInlineText = true
                    }
                }
                XmlPullParser.TEXT -> {
                    if (insideValue || insideInlineText) {
                        cellText.append(parser.text.orEmpty())
                    }
                }
                XmlPullParser.END_TAG -> {
                    when (parser.name) {
                        "v" -> insideValue = false
                        "t" -> insideInlineText = false
                        "c" -> {
                            val row = currentRow
                            if (row != null) {
                                while (row.size < currentColIdx) {
                                    row.add("")
                                }
                                val rawVal = cellText.toString()
                                val resolved = when (currentCellType) {
                                    "s" -> {
                                        val idx = rawVal.toIntOrNull()
                                        if (idx != null && idx in sharedStrings.indices) sharedStrings[idx] else ""
                                    }
                                    "b" -> if (rawVal == "1") "TRUE" else "FALSE"
                                    else -> rawVal
                                }
                                if (currentColIdx < row.size) {
                                    row[currentColIdx] = resolved
                                } else {
                                    row.add(resolved)
                                }
                                currentColIdx++
                            }
                        }
                        "row" -> {
                            val row = currentRow
                            if (row != null && row.any { it.isNotBlank() }) {
                                rows.add(row)
                                if (rows.size > MAX_ROWS + 1) break
                            }
                            currentRow = null
                        }
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun columnRefToIndex(cellRef: String): Int {
        var index = 0
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                index = index * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                index = index * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return (index - 1).coerceAtLeast(0)
    }

    private fun readBoundedBytes(inputStream: InputStream, maxBytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = inputStream.read(buffer)
            if (read == -1) break
            total += read
            if (total > maxBytes) {
                throw IllegalArgumentException("Ukuran file melebihi batas aman maksimal (${maxBytes / (1024 * 1024)} MB).")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}