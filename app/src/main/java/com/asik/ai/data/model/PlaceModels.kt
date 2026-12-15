package com.asik.ai.data.model

data class PlaceCandidate(
    val name: String,
    val address: String,
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val category: String = "Google Maps",
    val sourceLabel: String = "Google Maps Live"
)

data class RawReviewInput(
    val author: String,
    val text: String,
    val starRating: Double? = null
)

data class AspectSentiment(
    val aspectName: String,
    val mentionCount: Int,
    val positivePct: Double,
    val negativePct: Double
)

data class AnalyzedReviewItem(
    val author: String,
    val text: String,
    val sentimentLabel: String,
    val detectedAspects: List<String>,
    val starRating: Double? = null
)

data class PlaceSentimentReport(
    val placeName: String,
    val address: String,
    val lat: Double,
    val lon: Double,
    val sourceMode: String,
    val analyzedAtEpochMs: Long,
    val estimatedRating: Double,
    val totalReviews: Int,
    val positiveCount: Int,
    val neutralCount: Int,
    val negativeCount: Int,
    val positivePct: Double,
    val neutralPct: Double,
    val negativePct: Double,
    val aspectBreakdowns: List<AspectSentiment>,
    val topPositiveKeywords: List<String>,
    val topNegativeKeywords: List<String>,
    val reviews: List<AnalyzedReviewItem>,
    val insightSummary: String
)