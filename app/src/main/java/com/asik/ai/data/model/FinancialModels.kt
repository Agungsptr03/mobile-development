package com.asik.ai.data.model

enum class TransactionType {
    INCOME,
    EXPENSE
}

enum class HealthStatus(val label: String) {
    HEALTHY("Sehat"),
    WARNING("Waspada"),
    CRITICAL("Kritis")
}

enum class RecommendationPriority(val label: String) {
    HIGH("Prioritas Tinggi"),
    MEDIUM("Perlu Perhatian"),
    LOW("Saran Optimasi")
}

data class FinancialTransaction(
    val date: String,
    val category: String,
    val type: TransactionType,
    val amount: Double,
    val description: String = "",
    val customerFeedback: String = ""
)

data class CategoryBreakdown(
    val category: String,
    val totalAmount: Double,
    val percentage: Double
)

data class PeriodCashflow(
    val periodLabel: String,
    val income: Double,
    val expense: Double,
    val netCashflow: Double
)

data class SentimentSummary(
    val totalFeedback: Int,
    val positiveCount: Int,
    val neutralCount: Int,
    val negativeCount: Int,
    val positivePct: Double,
    val neutralPct: Double,
    val negativePct: Double,
    val topPositiveKeywords: List<String>,
    val topNegativeKeywords: List<String>,
    val sampleNegativeNotes: List<String>
)

data class BusinessRecommendation(
    val priority: RecommendationPriority,
    val title: String,
    val detail: String,
    val area: String
)

data class FinancialReport(
    val id: String,
    val sourceName: String,
    val analyzedAtEpochMs: Long,
    val transactionCount: Int,
    val totalIncome: Double,
    val totalExpense: Double,
    val netProfit: Double,
    val profitMarginPct: Double,
    val expenseRatioPct: Double,
    val healthScore: Int,
    val logisticProbability: Double,
    val healthStatus: HealthStatus,
    val topExpenseCategory: String,
    val categoryBreakdowns: List<CategoryBreakdown>,
    val periodCashflows: List<PeriodCashflow>,
    val sentiment: SentimentSummary,
    val recommendations: List<BusinessRecommendation>,
    val warnings: List<String> = emptyList()
)

data class ParseResult(
    val transactions: List<FinancialTransaction>,
    val warnings: List<String> = emptyList()
)