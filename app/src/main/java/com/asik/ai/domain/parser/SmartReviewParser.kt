package com.asik.ai.domain.parser

import com.asik.ai.data.model.RawReviewInput
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.charset.StandardCharsets
import java.util.Locale

object SmartReviewParser {

    private const val MAX_CSV_BYTES = 5 * 1024 * 1024

    private val exactNoiseLines = setOf(
        "suka", "bagikan", "like", "share", "lainnya", "more", "selengkapnya",
        "lihat terjemahan", "see translation", "asli", "original", "baru", "new",
        "makan di tempat", "bawa pulang", "pesan antar", "dine in", "takeout", "delivery",
        "tanggapan dari pemilik", "response from the owner"
    )

    private val noisePatterns = listOf(
        Regex("^local guide.*", RegexOption.IGNORE_CASE),
        Regex("^\\d+\\s*(ulasan|review|foto|photo).*", RegexOption.IGNORE_CASE),
        Regex("^(diedit\\s+)?(sebulan|setahun|seminggu|sehari|\\d+)\\s*(menit|jam|hari|minggu|bulan|tahun)\\s+lalu$", RegexOption.IGNORE_CASE),
        Regex("^(edited\\s+)?(a|\\d+)\\s*(minute|hour|day|week|month|year)s?\\s+ago$", RegexOption.IGNORE_CASE),
        Regex("^(makanan|layanan|suasana|food|service|atmosphere|harga per orang|price per person)\\s*:?.*", RegexOption.IGNORE_CASE),
        Regex("^rp\\s?[\\d.,]+.*", RegexOption.IGNORE_CASE),
        Regex("^[★⭐\\d\\s/.,]+$"),
        Regex("^\\+\\d+$")
    )

    private val ownerReplyTrigger = Regex("^(tanggapan dari pemilik|response from the owner)", RegexOption.IGNORE_CASE)

    /**
     * Membersihkan teks tempelan mentah dari halaman/aplikasi Google Maps maupun daftar 1-baris-per-ulasan.
     */
    fun parseRawPastedText(rawText: String): List<RawReviewInput> {
        val rawLines = rawText.replace("\r\n", "\n").replace("\r", "\n").lines()
        val results = mutableListOf<RawReviewInput>()
        val seen = HashSet<String>()

        var pendingAuthor: String? = null
        var skipOwnerReplyLines = 0

        for (raw in rawLines) {
            val line = raw.trim()
            if (line.isEmpty()) {
                skipOwnerReplyLines = 0
                continue
            }

            if (ownerReplyTrigger.containsMatchIn(line)) {
                skipOwnerReplyLines = 3
                pendingAuthor = null
                continue
            }

            if (skipOwnerReplyLines > 0) {
                skipOwnerReplyLines--
                continue
            }

            if (isNoiseLine(line)) {
                continue
            }

            // Deteksi baris nama pengulas pendek sebelum komentar (mis. "Rizky Pratama" diikuti "Local Guide" lalu komentar)
            if (looksLikeAuthorHeader(line) && !line.contains(".") && !line.contains(",")) {
                pendingAuthor = line
                continue
            }

            val cleanReview = sanitizeText(line)
            if (cleanReview.length < 4) continue

            val key = cleanReview.lowercase(Locale.ROOT)
            if (seen.add(key)) {
                val author = pendingAuthor ?: "Ulasan #${results.size + 1}"
                results.add(RawReviewInput(author = author, text = cleanReview, starRating = null))
                pendingAuthor = null
            }
        }

        // Jika seluruh baris terdeteksi pendek sehingga terlewat sebagai pendingAuthor, fallback ambil baris bersih apa adanya
        if (results.isEmpty()) {
            rawLines.map { sanitizeText(it) }
                .filter { it.length >= 4 && !isNoiseLine(it) }
                .forEachIndexed { idx, txt ->
                    if (seen.add(txt.lowercase(Locale.ROOT))) {
                        results.add(RawReviewInput(author = "Ulasan #${idx + 1}", text = txt, starRating = null))
                    }
                }
        }

        return results
    }

    /**
     * Membaca file CSV berisi ulasan (mengenali kolom ulasan/review/komentar/text/snippet & opsional nama/rating).
     */
    fun parseReviewsCsv(inputStream: InputStream): List<RawReviewInput> {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val read = inputStream.read(buf)
            if (read == -1) break
            total += read
            if (total > MAX_CSV_BYTES) {
                throw IllegalArgumentException("Ukuran file CSV ulasan melebihi batas aman 5 MB.")
            }
            out.write(buf, 0, read)
        }
        return parseReviewsCsvText(String(out.toByteArray(), StandardCharsets.UTF_8))
    }

    fun parseReviewsCsvText(rawCsv: String): List<RawReviewInput> {
        val cleaned = rawCsv.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) throw IllegalArgumentException("File CSV ulasan kosong.")

        val lines = splitLogicalLines(cleaned).filter { it.isNotBlank() }
        if (lines.size < 2) throw IllegalArgumentException("File CSV ulasan minimal harus memiliki 1 baris header dan 1 baris data.")

        val delimiter = detectDelimiter(lines.first())
        val headers = parseRow(lines.first(), delimiter).map { it.trim().lowercase(Locale.ROOT) }

        val textIdx = findCol(headers, listOf("ulasan", "review", "komentar", "feedback", "snippet", "text", "comment", "isi"))
        if (textIdx < 0) {
            throw IllegalArgumentException("Kolom ulasan tidak ditemukan. Gunakan nama header seperti: ulasan, review, komentar, atau text.")
        }
        val authorIdx = findCol(headers, listOf("nama", "author", "user", "pelanggan", "pengulas", "reviewer"))
        val ratingIdx = findCol(headers, listOf("rating", "bintang", "stars", "skor", "score"))

        val results = mutableListOf<RawReviewInput>()
        val seen = HashSet<String>()

        for (i in 1 until minOf(lines.size, 2001)) {
            val row = parseRow(lines[i], delimiter)
            val text = sanitizeText(row.getOrNull(textIdx).orEmpty())
            if (text.length < 3) continue
            if (!seen.add(text.lowercase(Locale.ROOT))) continue

            val author = sanitizeText(row.getOrNull(authorIdx).orEmpty()).ifBlank { "Ulasan #${results.size + 1}" }
            val rating = row.getOrNull(ratingIdx)?.replace(",", ".")?.trim()?.toDoubleOrNull()?.coerceIn(1.0, 5.0)
            results.add(RawReviewInput(author = author, text = text, starRating = rating))
        }

        if (results.isEmpty()) {
            throw IllegalArgumentException("Tidak ada komentar ulasan valid yang ditemukan di dalam file CSV.")
        }
        return results
    }

    private fun isNoiseLine(line: String): Boolean {
        val lower = line.lowercase(Locale.ROOT).trim()
        if (lower in exactNoiseLines) return true
        return noisePatterns.any { it.matches(lower) }
    }

    private fun looksLikeAuthorHeader(line: String): Boolean {
        val words = line.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (words.size !in 1..3) return false
        if (line.length > 26) return false
        // Baris nama biasanya diawali huruf kapital dan tidak mengandung kata sifat ulasan umum
        val sentimentHints = setOf("enak", "ramah", "bagus", "mantap", "jelek", "lama", "mahal", "murah", "kecewa", "nyaman", "kopi", "tempat", "rasa")
        if (words.any { it.lowercase(Locale.ROOT) in sentimentHints }) return false
        return words.all { it.first().isUpperCase() }
    }

    private fun sanitizeText(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val first = trimmed.first()
        return if (first == '=' || first == '+' || first == '@') trimmed.drop(1).trim() else trimmed
    }

    private fun detectDelimiter(header: String): Char {
        val commas = header.count { it == ',' }
        val semis = header.count { it == ';' }
        return if (semis > commas) ';' else ','
    }

    private fun findCol(headers: List<String>, candidates: List<String>): Int {
        for (c in candidates) {
            val exact = headers.indexOfFirst { it == c }
            if (exact >= 0) return exact
        }
        for (c in candidates) {
            val partial = headers.indexOfFirst { it.contains(c) }
            if (partial >= 0) return partial
        }
        return -1
    }

    private fun splitLogicalLines(text: String): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            if (ch == '"') {
                inQuotes = !inQuotes
                cur.append(ch)
            } else if ((ch == '\n' || ch == '\r') && !inQuotes) {
                if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                out.add(cur.toString())
                cur.setLength(0)
            } else {
                cur.append(ch)
            }
            i++
        }
        if (cur.isNotEmpty()) out.add(cur.toString())
        return out
    }

    private fun parseRow(line: String, delimiter: Char): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val ch = line[i]
            when {
                ch == '"' -> {
                    if (inQuotes && i + 1 < line.length && line[i + 1] == '"') {
                        cur.append('"')
                        i++
                    } else {
                        inQuotes = !inQuotes
                    }
                }
                ch == delimiter && !inQuotes -> {
                    out.add(cur.toString().trim())
                    cur.setLength(0)
                }
                else -> cur.append(ch)
            }
            i++
        }
        out.add(cur.toString().trim())
        return out
    }
}