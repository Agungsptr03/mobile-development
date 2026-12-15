package com.asik.ai.domain.engine

import com.asik.ai.data.model.FinancialTransaction
import com.asik.ai.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SentimentAnalyzerTest {

    @Test
    fun analyze_classifiesPositiveNegativeAndNegatedFeedback() {
        val transactions = listOf(
            FinancialTransaction("2026-10-01", "Sales", TransactionType.INCOME, 100.0, customerFeedback = "Kopinya enak dan pelayanan ramah"),
            FinancialTransaction("2026-10-02", "Sales", TransactionType.INCOME, 100.0, customerFeedback = "Pengiriman lambat dan makanan dingin"),
            FinancialTransaction("2026-10-03", "Sales", TransactionType.INCOME, 100.0, customerFeedback = "Rasa tidak enak dan kurang ramah"),
            FinancialTransaction("2026-10-04", "Sales", TransactionType.INCOME, 100.0, customerFeedback = "Beli dua bungkus untuk kantor")
        )

        val summary = SentimentAnalyzer.analyze(transactions)

        assertEquals(4, summary.totalFeedback)
        assertEquals(1, summary.positiveCount)
        assertEquals(2, summary.negativeCount)
        assertEquals(1, summary.neutralCount)
        assertTrue(summary.topPositiveKeywords.contains("enak"))
        assertTrue(summary.sampleNegativeNotes.isNotEmpty())
    }

    @Test
    fun analyze_returnsZeroSummaryWhenNoFeedbackPresent() {
        val transactions = listOf(
            FinancialTransaction("2026-10-01", "Sales", TransactionType.INCOME, 500_000.0, customerFeedback = "")
        )

        val summary = SentimentAnalyzer.analyze(transactions)

        assertEquals(0, summary.totalFeedback)
        assertEquals(0.0, summary.positivePct, 0.01)
        assertEquals(0.0, summary.negativePct, 0.01)
    }
}