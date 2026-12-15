package com.asik.ai.domain.engine

import com.asik.ai.data.model.FinancialTransaction
import com.asik.ai.data.model.HealthStatus
import com.asik.ai.data.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FinancialHealthEngineTest {

    @Test
    fun analyze_classifiesHealthyBusinessCorrectly() {
        val txs = listOf(
            FinancialTransaction("2026-10-01", "Penjualan", TransactionType.INCOME, 10_000_000.0, customerFeedback = "Enak cepat ramah"),
            FinancialTransaction("2026-10-08", "Penjualan", TransactionType.INCOME, 10_000_000.0, customerFeedback = "Puas bersih nyaman"),
            FinancialTransaction("2026-10-02", "Bahan Baku", TransactionType.EXPENSE, 5_000_000.0),
            FinancialTransaction("2026-10-09", "Gaji", TransactionType.EXPENSE, 3_000_000.0),
            FinancialTransaction("2026-10-10", "Operasional", TransactionType.EXPENSE, 2_000_000.0)
        )

        val report = FinancialHealthEngine.analyze("Kedai Sehat", txs)

        assertEquals(20_000_000.0, report.totalIncome, 0.01)
        assertEquals(10_000_000.0, report.totalExpense, 0.01)
        assertEquals(10_000_000.0, report.netProfit, 0.01)
        assertEquals(50.0, report.profitMarginPct, 0.01)
        assertEquals(HealthStatus.HEALTHY, report.healthStatus)
        assertTrue(report.healthScore >= 70)
        assertEquals("Bahan Baku", report.topExpenseCategory)
        assertTrue(report.recommendations.isNotEmpty())
    }

    @Test
    fun analyze_classifiesDeficitBusinessAsCritical() {
        val txs = listOf(
            FinancialTransaction("2026-10-01", "Penjualan", TransactionType.INCOME, 4_000_000.0, customerFeedback = "Lambat dingin kecewa"),
            FinancialTransaction("2026-10-02", "Bahan Baku", TransactionType.EXPENSE, 3_500_000.0),
            FinancialTransaction("2026-10-05", "Sewa", TransactionType.EXPENSE, 2_500_000.0),
            FinancialTransaction("2026-10-10", "Pemasaran", TransactionType.EXPENSE, 1_500_000.0)
        )

        val report = FinancialHealthEngine.analyze("Usaha Defisit", txs)

        assertTrue(report.netProfit < 0.0)
        assertEquals(HealthStatus.CRITICAL, report.healthStatus)
        assertTrue(report.healthScore < 45)
    }

    @Test
    fun analyze_healthyScoreAlwaysExceedsCriticalScore() {
        val healthy = FinancialHealthEngine.analyze(
            "A",
            listOf(
                FinancialTransaction("2026-10-01", "Sales", TransactionType.INCOME, 8_000_000.0, customerFeedback = "Enak puas"),
                FinancialTransaction("2026-10-02", "HPP", TransactionType.EXPENSE, 3_500_000.0)
            )
        )
        val critical = FinancialHealthEngine.analyze(
            "B",
            listOf(
                FinancialTransaction("2026-10-01", "Sales", TransactionType.INCOME, 3_000_000.0, customerFeedback = "Kecewa lambat mahal"),
                FinancialTransaction("2026-10-02", "HPP", TransactionType.EXPENSE, 5_000_000.0)
            )
        )

        assertTrue(healthy.healthScore > critical.healthScore)
    }
}