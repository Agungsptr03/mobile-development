package com.asik.ai.domain.engine

import com.asik.ai.data.model.FinancialTransaction
import com.asik.ai.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalAdvisorEngineTest {

    private fun createSampleReport() = FinancialHealthEngine.analyze(
        sourceName = "Laporan Uji",
        transactions = listOf(
            FinancialTransaction("2026-10-01", "Penjualan", TransactionType.INCOME, 12_000_000.0, customerFeedback = "Kopinya enak dan ramah"),
            FinancialTransaction("2026-10-02", "Bahan Baku", TransactionType.EXPENSE, 5_000_000.0),
            FinancialTransaction("2026-10-09", "Sewa", TransactionType.EXPENSE, 2_000_000.0)
        )
    )

    @Test
    fun generateReply_greetsBackNaturallyWhenUserSaysHalo() {
        val report = createSampleReport()
        val reply = LocalAdvisorEngine.generateReply("halo", "Kedai Uji", report)

        assertTrue(reply.contains("Halo!"))
        assertTrue(reply.contains("Kedai Uji"))
    }

    @Test
    fun periodLabels_useHumanReadableDateRanges() {
        val report = createSampleReport()

        assertEquals("1-7 Okt", report.periodCashflows[0].periodLabel)
        assertEquals("8-14 Okt", report.periodCashflows[1].periodLabel)
    }

    @Test
    fun generateReply_mentionsTopExpenseCategoryWhenAskedAboutCosts() {
        val report = createSampleReport()
        val reply = LocalAdvisorEngine.generateReply("Pos pengeluaran apa yang paling boros?", "Kedai Uji", report)

        assertTrue(reply.contains("Bahan Baku"))
        assertTrue(reply.contains("5.000.000"))
    }

    @Test
    fun generateReply_mentionsSentimentMetricsWhenAskedAboutCustomers() {
        val report = createSampleReport()
        val reply = LocalAdvisorEngine.generateReply("Bagaimana sentimen ulasan pelanggan?", "Kedai Uji", report)

        assertTrue(reply.contains("Positif"))
        assertTrue(reply.contains("enak"))
    }

    @Test
    fun generateReply_mentionsHealthScoreWhenAskedAboutOverview() {
        val report = createSampleReport()
        val reply = LocalAdvisorEngine.generateReply("Evaluasi kesehatan bisnis saya", "Kedai Uji", report)

        assertTrue(reply.contains("${report.healthScore}/100"))
        assertTrue(reply.contains("Kedai Uji"))
    }
}