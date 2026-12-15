package com.asik.ai.domain.engine

import com.asik.ai.data.model.BusinessRecommendation
import com.asik.ai.data.model.CategoryBreakdown
import com.asik.ai.data.model.FinancialReport
import com.asik.ai.data.model.FinancialTransaction
import com.asik.ai.data.model.HealthStatus
import com.asik.ai.data.model.PeriodCashflow
import com.asik.ai.data.model.RecommendationPriority
import com.asik.ai.data.model.SentimentSummary
import com.asik.ai.data.model.TransactionType
import com.asik.ai.util.FormatUtils
import java.util.UUID
import kotlin.math.exp
import kotlin.math.roundToInt

object FinancialHealthEngine {

    fun analyze(
        sourceName: String,
        transactions: List<FinancialTransaction>,
        warnings: List<String> = emptyList()
    ): FinancialReport {
        require(transactions.isNotEmpty()) { "Daftar transaksi tidak boleh kosong." }

        val totalIncome = transactions
            .filter { it.type == TransactionType.INCOME }
            .sumOf { it.amount }

        val totalExpense = transactions
            .filter { it.type == TransactionType.EXPENSE }
            .sumOf { it.amount }

        val netProfit = totalIncome - totalExpense
        val profitMarginPct = if (totalIncome > 0.0) {
            (netProfit / totalIncome) * 100.0
        } else if (totalExpense > 0.0) {
            -100.0
        } else {
            0.0
        }

        val expenseRatioPct = if (totalIncome > 0.0) {
            (totalExpense / totalIncome) * 100.0
        } else if (totalExpense > 0.0) {
            100.0
        } else {
            0.0
        }

        // Breakdown pengeluaran per kategori
        val expenseByCategory = transactions
            .filter { it.type == TransactionType.EXPENSE }
            .groupBy { it.category.ifBlank { "Lainnya" } }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries
            .sortedByDescending { it.value }

        val categoryBreakdowns = expenseByCategory.map { (cat, sum) ->
            CategoryBreakdown(
                category = cat,
                totalAmount = sum,
                percentage = if (totalExpense > 0.0) (sum / totalExpense) * 100.0 else 0.0
            )
        }
        val topExpenseCategory = categoryBreakdowns.firstOrNull()?.category ?: "Belum ada pengeluaran"

        // Tren arus kas per periode (minggu/bulan berdasarkan tanggal)
        val periodCashflows = buildPeriodCashflows(transactions)

        // Analisis sentimen pelanggan
        val sentiment = SentimentAnalyzer.analyze(transactions)

        // Logistic Regression scoring model berbasis fitur rasio keuangan & sentimen
        val probability = computeLogisticHealthProbability(
            profitMarginPct = profitMarginPct,
            expenseRatioPct = expenseRatioPct,
            periodCashflows = periodCashflows,
            categoryBreakdowns = categoryBreakdowns,
            sentiment = sentiment
        )
        val healthScore = (probability * 100.0).roundToInt().coerceIn(5, 99)
        val healthStatus = when {
            healthScore >= 70 -> HealthStatus.HEALTHY
            healthScore >= 45 -> HealthStatus.WARNING
            else -> HealthStatus.CRITICAL
        }

        val recommendations = buildRecommendations(
            totalIncome = totalIncome,
            totalExpense = totalExpense,
            netProfit = netProfit,
            profitMarginPct = profitMarginPct,
            expenseRatioPct = expenseRatioPct,
            categoryBreakdowns = categoryBreakdowns,
            periodCashflows = periodCashflows,
            sentiment = sentiment
        )

        return FinancialReport(
            id = UUID.randomUUID().toString(),
            sourceName = sourceName,
            analyzedAtEpochMs = System.currentTimeMillis(),
            transactionCount = transactions.size,
            totalIncome = totalIncome,
            totalExpense = totalExpense,
            netProfit = netProfit,
            profitMarginPct = profitMarginPct,
            expenseRatioPct = expenseRatioPct,
            healthScore = healthScore,
            logisticProbability = probability,
            healthStatus = healthStatus,
            topExpenseCategory = topExpenseCategory,
            categoryBreakdowns = categoryBreakdowns,
            periodCashflows = periodCashflows,
            sentiment = sentiment,
            recommendations = recommendations,
            warnings = warnings
        )
    }

    /**
     * Model skoring berbasis Logistic Regression:
     * z = b0 + w1*marginNorm + w2*expenseBuffer + w3*positivePeriodRatio + w4*diversification + w5*sentimentIndex
     * p = 1 / (1 + e^-z)
     */
    internal fun computeLogisticHealthProbability(
        profitMarginPct: Double,
        expenseRatioPct: Double,
        periodCashflows: List<PeriodCashflow>,
        categoryBreakdowns: List<CategoryBreakdown>,
        sentiment: SentimentSummary
    ): Double {
        val marginNorm = (profitMarginPct / 30.0).coerceIn(-2.0, 2.0)
        val expenseBuffer = ((80.0 - expenseRatioPct) / 30.0).coerceIn(-2.0, 2.0)

        val positivePeriods = periodCashflows.count { it.netCashflow >= 0.0 }
        val stabilityNorm = if (periodCashflows.isNotEmpty()) {
            ((positivePeriods.toDouble() / periodCashflows.size) * 2.0) - 1.0
        } else {
            0.0
        }

        val topShare = categoryBreakdowns.firstOrNull()?.percentage ?: 0.0
        val diversificationNorm = ((55.0 - topShare) / 30.0).coerceIn(-1.0, 1.0)

        val sentimentNorm = if (sentiment.totalFeedback > 0) {
            ((sentiment.positivePct - sentiment.negativePct) / 100.0).coerceIn(-1.0, 1.0)
        } else {
            0.15
        }

        val intercept = -0.10
        val z = intercept +
            (1.65 * marginNorm) +
            (1.15 * expenseBuffer) +
            (0.65 * stabilityNorm) +
            (0.25 * diversificationNorm) +
            (0.55 * sentimentNorm)

        return 1.0 / (1.0 + exp(-z))
    }

    private fun buildPeriodCashflows(transactions: List<FinancialTransaction>): List<PeriodCashflow> {
        val grouped = LinkedHashMap<String, MutableList<FinancialTransaction>>()
        for (tx in transactions) {
            val key = extractPeriodKey(tx.date)
            grouped.getOrPut(key) { mutableListOf() }.add(tx)
        }

        val periods = grouped.entries.map { (label, list) ->
            val inc = list.filter { it.type == TransactionType.INCOME }.sumOf { it.amount }
            val exp = list.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amount }
            PeriodCashflow(
                periodLabel = label,
                income = inc,
                expense = exp,
                netCashflow = inc - exp
            )
        }

        // Batasi maksimal 6 bucket periode terbaru agar grafik tetap terbaca rapi di layar ponsel
        return if (periods.size <= 6) {
            periods
        } else {
            val chunkSize = (periods.size + 5) / 6
            periods.chunked(chunkSize).mapIndexed { idx, chunk ->
                val inc = chunk.sumOf { it.income }
                val exp = chunk.sumOf { it.expense }
                val label = if (chunk.size == 1) chunk.first().periodLabel else "P${idx + 1}"
                PeriodCashflow(label, inc, exp, inc - exp)
            }
        }
    }

    private fun extractPeriodKey(dateText: String): String {
        val clean = dateText.trim()
        val isoRegex = Regex("^(\\d{4})[-/](\\d{1,2})[-/](\\d{1,2})")
        val match = isoRegex.find(clean)
        if (match != null) {
            val year = match.groupValues[1].toIntOrNull() ?: 2026
            val month = (match.groupValues[2].toIntOrNull() ?: 1).coerceIn(1, 12)
            val day = (match.groupValues[3].toIntOrNull() ?: 1).coerceIn(1, 31)
            val monthNames = arrayOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
            val mLabel = monthNames[month - 1]
            val maxDay = when (month) {
                2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
                4, 6, 9, 11 -> 30
                else -> 31
            }
            return when {
                day <= 7 -> "1-7 $mLabel"
                day <= 14 -> "8-14 $mLabel"
                day <= 21 -> "15-21 $mLabel"
                else -> "22-$maxDay $mLabel"
            }
        }
        return clean.take(10).ifBlank { "Periode 1" }
    }

    private fun buildRecommendations(
        totalIncome: Double,
        totalExpense: Double,
        netProfit: Double,
        profitMarginPct: Double,
        expenseRatioPct: Double,
        categoryBreakdowns: List<CategoryBreakdown>,
        periodCashflows: List<PeriodCashflow>,
        sentiment: SentimentSummary
    ): List<BusinessRecommendation> {
        val list = mutableListOf<BusinessRecommendation>()

        // 1. Evaluasi profitabilitas & margin
        when {
            netProfit < 0.0 -> {
                list.add(
                    BusinessRecommendation(
                        priority = RecommendationPriority.HIGH,
                        title = "Hentikan Defisit Arus Kas Segera",
                        detail = "Usaha mencatat rugi bersih ${FormatUtils.formatRupiah(netProfit)} dengan rasio biaya ${FormatUtils.formatPercent(expenseRatioPct)}. Pangkas pengeluaran non-esensial dan evaluasi ulang harga jual produk utama.",
                        area = "Keuangan"
                    )
                )
            }
            profitMarginPct < 15.0 -> {
                list.add(
                    BusinessRecommendation(
                        priority = RecommendationPriority.HIGH,
                        title = "Perlebar Margin Laba Bersih",
                        detail = "Margin bersih saat ini ${FormatUtils.formatPercent(profitMarginPct)} masih berada di bawah batas aman UMKM (15%-20%). Pertimbangkan bundling menu atau negosiasi ulang pemasok bahan baku.",
                        area = "Margin"
                    )
                )
            }
            else -> {
                list.add(
                    BusinessRecommendation(
                        priority = RecommendationPriority.LOW,
                        title = "Sisihkan Dana Cadangan dari Surplus",
                        detail = "Margin bersih tergolong sehat di ${FormatUtils.formatPercent(profitMarginPct)} (laba ${FormatUtils.formatRupiah(netProfit)}). Alokasikan 15%-20% laba untuk dana darurat operasional dan pengadaan stok.",
                        area = "Pertumbuhan"
                    )
                )
            }
        }

        // 2. Evaluasi konsentrasi pos pengeluaran terbesar
        val topCategory = categoryBreakdowns.firstOrNull()
        if (topCategory != null && totalExpense > 0.0) {
            val priority = if (topCategory.percentage >= 45.0) {
                RecommendationPriority.HIGH
            } else {
                RecommendationPriority.MEDIUM
            }
            list.add(
                BusinessRecommendation(
                    priority = priority,
                    title = "Audit Pos Biaya: ${topCategory.category}",
                    detail = "Kategori ${topCategory.category} menyerap ${FormatUtils.formatPercent(topCategory.percentage)} dari total pengeluaran (${FormatUtils.formatRupiah(topCategory.totalAmount)}). Terapkan batas anggaran mingguan dan pantau pemborosan bahan.",
                    area = "Efisiensi Biaya"
                )
            )
        }

        // 3. Evaluasi sentimen pelanggan
        if (sentiment.totalFeedback > 0) {
            if (sentiment.negativePct >= 30.0) {
                val issues = sentiment.topNegativeKeywords.take(3).joinToString(", ").ifBlank { "kualitas layanan" }
                list.add(
                    BusinessRecommendation(
                        priority = RecommendationPriority.HIGH,
                        title = "Perbaiki Titik Keluhan Pelanggan",
                        detail = "${FormatUtils.formatPercent(sentiment.negativePct)} ulasan bernada negatif dengan kata kunci dominan: $issues. Tangani akar masalah ini sebelum menaikkan belanja promosi.",
                        area = "Sentimen Pelanggan"
                    )
                )
            } else if (sentiment.positivePct >= 60.0) {
                val strengths = sentiment.topPositiveKeywords.take(3).joinToString(", ").ifBlank { "kualitas produk" }
                list.add(
                    BusinessRecommendation(
                        priority = RecommendationPriority.LOW,
                        title = "Manfaatkan Keunggulan Layanan untuk Retensi",
                        detail = "${FormatUtils.formatPercent(sentiment.positivePct)} ulasan pelanggan bernilai positif (keunggulan utama: $strengths). Dorong program repeat order untuk meningkatkan pendapatan tanpa biaya akuisisi mahal.",
                        area = "Sentimen Pelanggan"
                    )
                )
            }
        }

        // 4. Evaluasi konsistensi arus kas antar periode
        val deficitPeriods = periodCashflows.count { it.netCashflow < 0.0 }
        if (deficitPeriods > 0 && periodCashflows.size > 1) {
            list.add(
                BusinessRecommendation(
                    priority = RecommendationPriority.MEDIUM,
                    title = "Stabilkan Arus Kas Mingguan",
                    detail = "Terdapat $deficitPeriods dari ${periodCashflows.size} periode yang mengalami arus kas negatif. Sesuaikan jadwal pembelian stok besar agar tidak menumpuk di satu periode sepi.",
                    area = "Arus Kas"
                )
            )
        }

        return list.take(4)
    }

    fun simulateScenario(
        report: FinancialReport,
        expenseReductionPct: Int,
        revenueGrowthPct: Int
    ): SimulatedScenario {
        val incFactor = 1.0 + (revenueGrowthPct.coerceIn(0, 40) / 100.0)
        val expFactor = 1.0 - (expenseReductionPct.coerceIn(0, 40) / 100.0)

        val projIncome = report.totalIncome * incFactor
        val projExpense = report.totalExpense * expFactor
        val projProfit = projIncome - projExpense
        val projMargin = if (projIncome > 0.0) (projProfit / projIncome) * 100.0 else -100.0
        val projExpRatio = if (projIncome > 0.0) (projExpense / projIncome) * 100.0 else 100.0

        val adjustedPeriods = report.periodCashflows.map { p ->
            val pInc = p.income * incFactor
            val pExp = p.expense * expFactor
            p.copy(income = pInc, expense = pExp, netCashflow = pInc - pExp)
        }

        val prob = computeLogisticHealthProbability(
            profitMarginPct = projMargin,
            expenseRatioPct = projExpRatio,
            periodCashflows = adjustedPeriods,
            categoryBreakdowns = report.categoryBreakdowns,
            sentiment = report.sentiment
        )
        val projScore = (prob * 100.0).roundToInt().coerceIn(5, 99)
        val projStatus = when {
            projScore >= 70 -> HealthStatus.HEALTHY
            projScore >= 45 -> HealthStatus.WARNING
            else -> HealthStatus.CRITICAL
        }

        return SimulatedScenario(
            projectedIncome = projIncome,
            projectedExpense = projExpense,
            projectedProfit = projProfit,
            projectedMarginPct = projMargin,
            projectedExpenseRatioPct = projExpRatio,
            projectedScore = projScore,
            projectedStatus = projStatus,
            scoreDelta = projScore - report.healthScore
        )
    }
}

data class SimulatedScenario(
    val projectedIncome: Double,
    val projectedExpense: Double,
    val projectedProfit: Double,
    val projectedMarginPct: Double,
    val projectedExpenseRatioPct: Double,
    val projectedScore: Int,
    val projectedStatus: HealthStatus,
    val scoreDelta: Int
)