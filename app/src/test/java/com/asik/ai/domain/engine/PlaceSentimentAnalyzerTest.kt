package com.asik.ai.domain.engine

import com.asik.ai.data.model.FinancialTransaction
import com.asik.ai.data.model.PlaceCandidate
import com.asik.ai.data.model.RawReviewInput
import com.asik.ai.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaceSentimentAnalyzerTest {

    @Test
    fun analyzeStructuredReviews_preservesRealAuthorsAndActualRating() {
        val place = PlaceCandidate(name = "Welasih Kopi", address = "Surabaya")
        val reviews = listOf(
            RawReviewInput("Andi Wijaya", "Kopi sangat enak dan wangi, barista ramah sekali.", 5.0),
            RawReviewInput("Sari Putri", "Tempat nyaman bersih dan harga terjangkau.", 5.0),
            RawReviewInput("Budi H", "Antrean kasir agak lama saat akhir pekan.", 3.0)
        )

        val report = PlaceSentimentAnalyzer.analyzeStructuredReviews(
            place = place,
            rawReviews = reviews,
            sourceMode = "Google Maps Live",
            actualRating = 4.7
        )

        assertEquals(3, report.totalReviews)
        assertEquals(2, report.positiveCount)
        assertEquals(1, report.negativeCount)
        assertEquals(4.7, report.estimatedRating, 0.01)
        assertEquals("Andi Wijaya", report.reviews[0].author)
        assertEquals(4, report.aspectBreakdowns.size)
        assertTrue(report.aspectBreakdowns.any { it.aspectName == "Produk & Rasa" && it.mentionCount > 0 })
        assertTrue(report.aspectBreakdowns.any { it.aspectName == "Pelayanan" && it.mentionCount > 0 })
    }

    @Test
    fun analyzePlaceReviews_handlesNegationProperly() {
        val place = PlaceCandidate(name = "Warung Uji", address = "Jawa Timur")
        val reviews = listOf(
            "Rasa tidak enak dan pelayanan kurang ramah",
            "Makanan tiba dingin dan kemasan bocor"
        )

        val report = PlaceSentimentAnalyzer.analyzePlaceReviews(place, reviews, "Test Negation")

        assertEquals(2, report.negativeCount)
        assertEquals(0, report.positiveCount)
        assertTrue(report.estimatedRating <= 2.0)
    }

    @Test
    fun simulateScenario_improvesCriticalBusinessScore() {
        val txs = listOf(
            FinancialTransaction("2026-10-01", "Sales", TransactionType.INCOME, 10_000_000.0),
            FinancialTransaction("2026-10-02", "Bahan Baku", TransactionType.EXPENSE, 12_000_000.0)
        )
        val baseReport = FinancialHealthEngine.analyze("Defisit Uji", txs)
        val simulated = FinancialHealthEngine.simulateScenario(baseReport, expenseReductionPct = 25, revenueGrowthPct = 20)

        assertTrue(simulated.projectedScore > baseReport.healthScore)
        assertTrue(simulated.projectedProfit > baseReport.netProfit)
    }
}