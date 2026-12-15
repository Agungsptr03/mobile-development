package com.asik.ai.domain.engine

import com.asik.ai.data.model.FinancialReport
import com.asik.ai.data.model.HealthStatus
import com.asik.ai.data.model.PlaceSentimentReport
import com.asik.ai.util.FormatUtils
import java.util.Calendar
import java.util.Locale

object LocalAdvisorEngine {

    private val greetingRegex = Regex(
        "\\b(halo|hallo|hai|hey|hei|hi|hello|pagi|siang|sore|malam|assalamualaikum|assalamu|permisi|tes|test|ping)\\b"
    )
    private val thanksRegex = Regex(
        "\\b(terima kasih|terimakasih|makasih|thanks|thank you|thx|oke|ok|siap|sip|mantap|keren|bagus)\\b"
    )
    private val identityRegex = Regex(
        "(siapa kamu|kamu siapa|bisa apa|fitur apa|cara pakai|bantuan|help|tentang kamu)"
    )

    fun buildWelcomeMessage(
        businessName: String,
        report: FinancialReport,
        placeReport: PlaceSentimentReport? = null
    ): String {
        return buildString {
            append("${getTimeGreeting()}! Saya **Asisten Bisnis ASIK AI** untuk **$businessName**.\n\n")
            append("Saat ini saya terhubung dengan laporan **${report.sourceName}** (${report.transactionCount} transaksi) — ")
            append("skor kesehatan **${report.healthScore}/100 (${report.healthStatus.label})**, ")
            append("laba bersih **${FormatUtils.formatRupiah(report.netProfit)}** ")
            append("(margin **${FormatUtils.formatPercent(report.profitMarginPct)}**).")
            if (placeReport != null) {
                append("\n\nData lokasi Google Maps aktif: **${placeReport.placeName}** ")
                append("(${FormatUtils.formatPercent(placeReport.positivePct)} positif dari ${placeReport.totalReviews} ulasan asli).")
            }
            append("\n\nMau mulai bedah margin, pos biaya terbesar, simulasi penghematan, atau sentimen Google Maps?")
        }
    }

    fun generateReply(
        query: String,
        businessName: String,
        report: FinancialReport,
        placeReport: PlaceSentimentReport? = null
    ): String {
        val rawTrimmed = query.trim()
        val q = rawTrimmed.lowercase(Locale.ROOT)
        if (q.isEmpty()) {
            return "Tuliskan pertanyaan seputar laporan keuangan atau sentimen lokasi Maps Anda agar saya dapat membantu."
        }

        val hasBusinessTopic = containsAny(
            q,
            listOf(
                "biaya", "pengeluaran", "boros", "cost", "expense", "efisiensi", "bengkak",
                "sentimen", "ulasan", "pelanggan", "review", "komplain", "keluhan", "feedback",
                "maps", "lokasi", "tempat", "aspek", "arus kas", "cashflow", "tren", "periode",
                "saran", "rekomendasi", "strategi", "solusi", "naikkan", "tingkatkan", "perbaiki",
                "margin", "laba", "profit", "rugi", "untung", "omzet", "pemasukan", "pendapatan",
                "sehat", "skor", "score", "evaluasi", "ringkasan", "kondisi", "status", "simulasi", "hemat"
            )
        )

        // 1. Percakapan natural: Sapaan, Identitas, & Terima Kasih (jika bukan pertanyaan data langsung)
        if (!hasBusinessTopic) {
            if (greetingRegex.containsMatchIn(q)) {
                return buildGreetingResponse(q, businessName, report, placeReport)
            }
            if (identityRegex.containsMatchIn(q)) {
                return buildIdentityResponse(businessName, report)
            }
            if (thanksRegex.containsMatchIn(q)) {
                return buildThanksResponse(businessName, report)
            }
        }

        // 2. Intent analisis bisnis & finansial
        return when {
            containsAny(q, listOf("simulasi", "hemat", "pangkas", "potong", "15%", "20%", "what-if", "what if")) -> {
                buildSimulationResponse(report)
            }
            containsAny(q, listOf("maps", "lokasi", "google maps", "tempat", "aspek")) -> {
                buildMapsSentimentResponse(report, placeReport)
            }
            containsAny(q, listOf("biaya", "pengeluaran", "boros", "cost", "expense", "efisiensi", "bengkak")) -> {
                buildExpenseResponse(report)
            }
            containsAny(q, listOf("sentimen", "ulasan", "pelanggan", "review", "komplain", "keluhan", "feedback", "customer")) -> {
                if (placeReport != null) {
                    buildMapsSentimentResponse(report, placeReport)
                } else {
                    buildSentimentResponse(report)
                }
            }
            containsAny(q, listOf("arus kas", "cashflow", "tren", "periode", "minggu", "bulan", "stabil")) -> {
                buildCashflowResponse(report)
            }
            containsAny(q, listOf("saran", "rekomendasi", "strategi", "solusi", "cara", "naikkan", "tingkatkan", "perbaiki", "aksi")) -> {
                buildRecommendationResponse(report, placeReport)
            }
            containsAny(q, listOf("margin", "laba", "profit", "rugi", "untung", "omzet", "pemasukan", "pendapatan")) -> {
                buildProfitabilityResponse(report)
            }
            containsAny(q, listOf("sehat", "skor", "score", "evaluasi", "ringkasan", "kondisi", "status", "kesehatan", "bagaimana")) -> {
                buildHealthOverviewResponse(businessName, report)
            }
            else -> buildGeneralFallbackResponse(businessName, report)
        }
    }

    fun suggestFollowUpPrompts(lastQuery: String, hasPlaceReport: Boolean): List<String> {
        val q = lastQuery.lowercase(Locale.ROOT)
        return when {
            containsAny(q, listOf("biaya", "boros", "pengeluaran")) -> listOf(
                "Simulasi hemat biaya 15%",
                "Saran naikkan laba bersih",
                "Tren arus kas tiap periode",
                if (hasPlaceReport) "Evaluasi sentimen lokasi Maps" else "Analisis sentimen pelanggan"
            )
            containsAny(q, listOf("sentimen", "maps", "ulasan", "lokasi")) -> listOf(
                "Saran perbaiki keluhan utama",
                "Pos biaya paling boros?",
                "Evaluasi kesehatan bisnis",
                "Simulasi hemat biaya 15%"
            )
            containsAny(q, listOf("simulasi", "hemat")) -> listOf(
                "Pos biaya paling boros?",
                "Analisis margin & profit",
                "Saran aksi prioritas",
                "Tren arus kas tiap periode"
            )
            else -> listOf(
                "Evaluasi kesehatan bisnis",
                "Pos biaya paling boros?",
                "Simulasi hemat biaya 15%",
                if (hasPlaceReport) "Hasil sentimen lokasi Maps" else "Analisis sentimen pelanggan"
            )
        }
    }

    private fun buildGreetingResponse(
        lowerQuery: String,
        businessName: String,
        report: FinancialReport,
        placeReport: PlaceSentimentReport?
    ): String {
        val opener = when {
            lowerQuery.contains("assalam") -> "Waalaikumsalam! ${getTimeGreeting()}."
            else -> "Halo! ${getTimeGreeting()}."
        }
        return buildString {
            append("$opener Ada yang bisa saya bantu untuk **$businessName** hari ini?\n\n")
            append("Saya sedang memantau laporan **${report.sourceName}** (Skor **${report.healthScore}/100**)")
            if (placeReport != null) {
                append(" dan hasil sentimen Google Maps **${placeReport.placeName}**")
            }
            append(". Anda bisa langsung bertanya soal margin, pos pengeluaran boros, tren arus kas, atau saran strategi perbaikan.")
        }
    }

    private fun buildIdentityResponse(businessName: String, report: FinancialReport): String {
        return buildString {
            append("Saya **ASIK AI**, asisten analitik keuangan dan sentimen pelanggan untuk **$businessName**.\n\n")
            append("Hal yang bisa saya bantu langsung dari laporan **${report.sourceName}**:\n")
            append("• Mengevaluasi skor kesehatan bisnis & margin laba bersih\n")
            append("• Mengaudit kategori pengeluaran yang paling boros\n")
            append("• Menjalankan simulasi penghematan biaya & target omzet\n")
            append("• Membedah keluhan & pujian pelanggan dari ulasan Google Maps\n\n")
            append("Silakan ketik pertanyaan Anda atau pilih salah satu tombol cepat di bawah.")
        }
    }

    private fun buildThanksResponse(businessName: String, report: FinancialReport): String {
        return "Sama-sama! Senang bisa membantu menganalisis **$businessName**. Kalau masih ingin cek simulasi penghematan atau detail pengeluaran dari **${report.sourceName}**, tinggal tanyakan saja."
    }

    private fun getTimeGreeting(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 4..10 -> "Selamat pagi"
            in 11..14 -> "Selamat siang"
            in 15..18 -> "Selamat sore"
            else -> "Selamat malam"
        }
    }

    private fun buildSimulationResponse(report: FinancialReport): String {
        val sim = FinancialHealthEngine.simulateScenario(report, expenseReductionPct = 15, revenueGrowthPct = 10)
        val deltaSign = if (sim.scoreDelta >= 0) "+" else ""
        return buildString {
            append("**Simulasi Skenario Efisiensi (-15% Biaya & +10% Omzet)**\n\n")
            append("• Skor Kesehatan: **${report.healthScore}** -> **${sim.projectedScore}/100** ($deltaSign${sim.scoreDelta} poin, status **${sim.projectedStatus.label}**)\n")
            append("• Proyeksi Pemasukan: **${FormatUtils.formatRupiah(sim.projectedIncome)}**\n")
            append("• Proyeksi Pengeluaran: **${FormatUtils.formatRupiah(sim.projectedExpense)}**\n")
            append("• Proyeksi Laba Bersih: **${FormatUtils.formatRupiah(sim.projectedProfit)}** (Margin **${FormatUtils.formatPercent(sim.projectedMarginPct)}**)\n\n")
            append("Anda juga dapat menggeser slider **Simulator Pemulihan Laba** di tab **Beranda** untuk menguji skenario 5% hingga 30% secara langsung.")
        }
    }

    private fun buildMapsSentimentResponse(report: FinancialReport, placeReport: PlaceSentimentReport?): String {
        if (placeReport == null) {
            return buildString {
                append(buildSentimentResponse(report))
                append("\n\nTip: Buka tab **Lokasi** untuk mencari tempat usaha di Google Maps dan mengekstrak ulasan aslinya ke mesin sentimen 4 aspek.")
            }
        }

        val aspectsText = placeReport.aspectBreakdowns
            .filter { it.mentionCount > 0 }
            .joinToString("\n") {
                "• **${it.aspectName}**: Positif ${FormatUtils.formatPercent(it.positivePct)} (${it.mentionCount} sebutan)"
            }

        return buildString {
            append("**Analisis Sentimen Google Maps: ${placeReport.placeName}**\n")
            append("Rating: **${String.format(Locale("id", "ID"), "%.1f", placeReport.estimatedRating)}/5** dari ${placeReport.totalReviews} ulasan asli\n\n")
            append("• Positif: **${FormatUtils.formatPercent(placeReport.positivePct)}** | Netral: **${FormatUtils.formatPercent(placeReport.neutralPct)}** | Negatif: **${FormatUtils.formatPercent(placeReport.negativePct)}**\n\n")
            if (aspectsText.isNotBlank()) {
                append("**Skor per Aspek:**\n$aspectsText\n\n")
            }
            append(placeReport.insightSummary)
        }
    }

    private fun buildHealthOverviewResponse(businessName: String, report: FinancialReport): String {
        val statusAdvice = when (report.healthStatus) {
            HealthStatus.HEALTHY -> "Fondasi usaha tergolong kuat. Fokus utama saat ini adalah menjaga konsistensi layanan dan menyisihkan dana cadangan."
            HealthStatus.WARNING -> "Usaha masih menghasilkan arus kas, namun margin perlu diperlebar agar tahan terhadap fluktuasi harga bahan baku."
            HealthStatus.CRITICAL -> "Diperlukan tindakan segera untuk menghentikan defisit kas, memangkas pos biaya non-esensial, dan membereskan keluhan pelanggan."
        }

        return buildString {
            append("**Evaluasi Kesehatan Bisnis ($businessName)**\n")
            append("Laporan: **${report.sourceName}**\n\n")
            append("• Skor Kesehatan: **${report.healthScore}/100 (${report.healthStatus.label})**\n")
            append("• Total Pemasukan: **${FormatUtils.formatRupiah(report.totalIncome)}**\n")
            append("• Total Pengeluaran: **${FormatUtils.formatRupiah(report.totalExpense)}**\n")
            append("• Laba/Rugi Bersih: **${FormatUtils.formatRupiah(report.netProfit)}**\n")
            append("• Net Profit Margin: **${FormatUtils.formatPercent(report.profitMarginPct)}**\n")
            append("• Pos Biaya Terbesar: **${report.topExpenseCategory}**\n\n")
            append(statusAdvice)
        }
    }

    private fun buildProfitabilityResponse(report: FinancialReport): String {
        val marginAssessment = when {
            report.netProfit < 0.0 -> "Bisnis sedang mengalami defisit bersih **${FormatUtils.formatRupiah(report.netProfit)}**. Pendapatan belum menutup beban operasional."
            report.profitMarginPct < 15.0 -> "Margin bersih **${FormatUtils.formatPercent(report.profitMarginPct)}** masih di bawah batas aman UMKM (15%-25%)."
            else -> "Margin bersih **${FormatUtils.formatPercent(report.profitMarginPct)}** berada pada zona sehat untuk UMKM."
        }

        return buildString {
            append("**Analisis Profitabilitas & Margin**\n\n")
            append("• Pemasukan: **${FormatUtils.formatRupiah(report.totalIncome)}**\n")
            append("• Pengeluaran: **${FormatUtils.formatRupiah(report.totalExpense)}**\n")
            append("• Laba Bersih: **${FormatUtils.formatRupiah(report.netProfit)}**\n")
            append("• Margin Bersih: **${FormatUtils.formatPercent(report.profitMarginPct)}**\n")
            append("• Rasio Beban: **${FormatUtils.formatPercent(report.expenseRatioPct)}**\n\n")
            append(marginAssessment)
        }
    }

    private fun buildExpenseResponse(report: FinancialReport): String {
        if (report.categoryBreakdowns.isEmpty()) {
            return "Belum ada catatan transaksi pengeluaran pada laporan **${report.sourceName}**."
        }

        val topThree = report.categoryBreakdowns.take(3)
        val topOne = topThree.first()
        return buildString {
            append("**Audit Pengeluaran Terbesar**\n")
            append("Total Pengeluaran: **${FormatUtils.formatRupiah(report.totalExpense)}** (${FormatUtils.formatPercent(report.expenseRatioPct)} dari omzet)\n\n")
            topThree.forEachIndexed { idx, item ->
                append("${idx + 1}. **${item.category}**: ${FormatUtils.formatRupiah(item.totalAmount)} (${FormatUtils.formatPercent(item.percentage)})\n")
            }
            append("\nPos paling dominan adalah **${topOne.category}**. ")
            if (topOne.percentage >= 40.0) {
                append("Karena menyerap lebih dari 40% total belanja, audit pembelian mingguan dan bandingkan minimal 2 pemasok alternatif untuk menekan HPP.")
            } else {
                append("Sebaran biaya relatif merata; tetapkan batas anggaran mingguan agar rasio biaya tetap terkendali.")
            }
        }
    }

    private fun buildSentimentResponse(report: FinancialReport): String {
        val s = report.sentiment
        if (s.totalFeedback == 0) {
            return "Laporan **${report.sourceName}** belum memiliki kolom ulasan pelanggan. Tambahkan kolom 'ulasan' di CSV/XLSX atau gunakan tab **Lokasi** untuk menganalisis ulasan Google Maps."
        }

        return buildString {
            append("**Ringkasan Sentimen Pelanggan (${s.totalFeedback} ulasan)**\n\n")
            append("• Positif: **${s.positiveCount}** (${FormatUtils.formatPercent(s.positivePct)})\n")
            append("• Netral: **${s.neutralCount}** (${FormatUtils.formatPercent(s.neutralPct)})\n")
            append("• Negatif: **${s.negativeCount}** (${FormatUtils.formatPercent(s.negativePct)})\n")
            if (s.topPositiveKeywords.isNotEmpty()) {
                append("\nKekuatan utama: **${s.topPositiveKeywords.joinToString(", ")}**.")
            }
            if (s.topNegativeKeywords.isNotEmpty()) {
                append("\nKata kunci keluhan: **${s.topNegativeKeywords.joinToString(", ")}**.")
            }
            val sampleComplaint = s.sampleNegativeNotes.firstOrNull()
            if (!sampleComplaint.isNullOrBlank()) {
                append("\n\nSorotan keluhan:\n\"$sampleComplaint\"")
            }
        }
    }

    private fun buildCashflowResponse(report: FinancialReport): String {
        if (report.periodCashflows.isEmpty()) {
            return "Data arus kas per periode belum tersedia pada laporan ini."
        }

        val deficitCount = report.periodCashflows.count { it.netCashflow < 0.0 }
        val bestPeriod = report.periodCashflows.maxByOrNull { it.netCashflow }
        val worstPeriod = report.periodCashflows.minByOrNull { it.netCashflow }

        return buildString {
            append("**Tren Arus Kas per Periode (${report.periodCashflows.size} periode)**\n\n")
            report.periodCashflows.forEach { p ->
                val sign = if (p.netCashflow >= 0) "+" else ""
                append("• **${p.periodLabel}**: Masuk ${FormatUtils.formatCompactRupiah(p.income)} | Keluar ${FormatUtils.formatCompactRupiah(p.expense)} | Net **$sign${FormatUtils.formatCompactRupiah(p.netCashflow)}**\n")
            }
            append("\n")
            if (bestPeriod != null) {
                append("Periode terkuat: **${bestPeriod.periodLabel}** (${FormatUtils.formatRupiah(bestPeriod.netCashflow)}).\n")
            }
            if (worstPeriod != null && worstPeriod != bestPeriod) {
                append("Periode terlemah: **${worstPeriod.periodLabel}** (${FormatUtils.formatRupiah(worstPeriod.netCashflow)}).\n")
            }
            if (deficitCount > 0) {
                append("Terdapat **$deficitCount periode defisit**; pecah jadwal belanja stok besar agar tidak membebani arus kas di pekan sepi.")
            } else {
                append("Seluruh periode mencatat arus kas positif dan stabil.")
            }
        }
    }

    private fun buildRecommendationResponse(report: FinancialReport, placeReport: PlaceSentimentReport?): String {
        return buildString {
            append("**Rekomendasi Aksi Prioritas (${report.sourceName})**\n\n")
            report.recommendations.forEachIndexed { idx, rec ->
                append("${idx + 1}. **[${rec.priority.label}] ${rec.title}**\n")
                append("${rec.detail}\n\n")
            }
            if (placeReport != null) {
                append("**Catatan Lokasi Google Maps (${placeReport.placeName}):**\n${placeReport.insightSummary}")
            }
        }.trimEnd()
    }

    private fun buildGeneralFallbackResponse(businessName: String, report: FinancialReport): String {
        return buildString {
            append("Saya menangkap pertanyaan Anda, namun masih membutuhkan topik yang lebih spesifik untuk **$businessName**.\n\n")
            append("Coba tanyakan hal seperti:\n")
            append("• \"Evaluasi kesehatan bisnis saya\"\n")
            append("• \"Pos pengeluaran apa yang paling boros?\"\n")
            append("• \"Simulasi hemat biaya 15%\"\n")
            append("• \"Bagaimana hasil sentimen Google Maps?\"")
        }
    }

    private fun containsAny(text: String, keywords: List<String>): Boolean {
        return keywords.any { text.contains(it) }
    }
}