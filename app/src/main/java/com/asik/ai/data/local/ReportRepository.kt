package com.asik.ai.data.local

import android.content.Context
import android.content.SharedPreferences
import com.asik.ai.data.model.FinancialReport
import com.asik.ai.domain.engine.FinancialHealthEngine
import com.asik.ai.domain.parser.SpreadsheetParser
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

data class SampleDatasetMeta(
    val assetPath: String,
    val title: String,
    val subtitle: String,
    val expectedProfile: String
)

class ReportRepository(private val context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    fun saveActiveReport(report: FinancialReport) {
        val history = getReportHistory().toMutableList()
        history.removeAll { it.sourceName == report.sourceName }
        history.add(0, report)
        val trimmed = history.take(MAX_HISTORY)

        prefs.edit()
            .putString(KEY_ACTIVE_REPORT, gson.toJson(report))
            .putString(KEY_HISTORY, gson.toJson(trimmed))
            .apply()
    }

    fun getActiveReport(): FinancialReport? {
        val raw = prefs.getString(KEY_ACTIVE_REPORT, null) ?: return null
        val loaded = runCatching {
            gson.fromJson(raw, FinancialReport::class.java)
        }.getOrNull() ?: return null

        val hasLegacyLabels = loaded.periodCashflows.any { it.periodLabel.matches(Regex("^B\\d{2}-M\\d$")) }
        if (!hasLegacyLabels) return loaded

        val migrated = loaded.copy(
            periodCashflows = loaded.periodCashflows.map { p ->
                p.copy(periodLabel = normalizeLegacyPeriodLabel(p.periodLabel))
            }
        )
        saveActiveReport(migrated)
        return migrated
    }

    private fun normalizeLegacyPeriodLabel(label: String): String {
        val m = Regex("^B(\\d{2})-M(\\d)$").find(label) ?: return label
        val monthIdx = (m.groupValues[1].toIntOrNull() ?: 10).coerceIn(1, 12) - 1
        val week = m.groupValues[2].toIntOrNull() ?: 1
        val months = arrayOf("Jan", "Feb", "Mar", "Apr", "Mei", "Jun", "Jul", "Agu", "Sep", "Okt", "Nov", "Des")
        val mName = months[monthIdx]
        return when (week) {
            1 -> "1-7 $mName"
            2 -> "8-14 $mName"
            3 -> "15-21 $mName"
            else -> "22-31 $mName"
        }
    }

    fun getOrSeedDefaultReport(): FinancialReport {
        getActiveReport()?.let { return it }
        return analyzeSampleAsset(AVAILABLE_SAMPLES.first())
    }

    fun getReportHistory(): List<FinancialReport> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        val type = object : TypeToken<List<FinancialReport>>() {}.type
        return runCatching {
            gson.fromJson<List<FinancialReport>>(raw, type) ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun analyzeSampleAsset(sample: SampleDatasetMeta): FinancialReport {
        val parseResult = context.assets.open(sample.assetPath).use { inputStream ->
            SpreadsheetParser.parseCsv(inputStream)
        }
        val report = FinancialHealthEngine.analyze(
            sourceName = sample.title,
            transactions = parseResult.transactions,
            warnings = parseResult.warnings
        )
        saveActiveReport(report)
        return report
    }

    companion object {
        private const val PREFS_NAME = "asik_ai_reports_prefs"
        private const val KEY_ACTIVE_REPORT = "active_financial_report"
        private const val KEY_HISTORY = "financial_report_history"
        private const val MAX_HISTORY = 5

        val AVAILABLE_SAMPLES = listOf(
            SampleDatasetMeta(
                assetPath = "samples/kedai_kopi_sehat.csv",
                title = "Kedai Kopi Nusantara (Sehat)",
                subtitle = "24 transaksi F&B, margin bersih stabil dan sentimen positif",
                expectedProfile = "Sehat"
            ),
            SampleDatasetMeta(
                assetPath = "samples/warung_retail_waspada.csv",
                title = "Toko Kelontong Maju (Waspada)",
                subtitle = "22 transaksi retail, beban stok tinggi dengan margin tipis",
                expectedProfile = "Waspada"
            ),
            SampleDatasetMeta(
                assetPath = "samples/kuliner_defisit_kritis.csv",
                title = "Dapur Sambal Express (Kritis)",
                subtitle = "20 transaksi kuliner, arus kas defisit dan komplain layanan",
                expectedProfile = "Kritis"
            )
        )
    }
}