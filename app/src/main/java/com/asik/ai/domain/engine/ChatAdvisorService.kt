package com.asik.ai.domain.engine

import com.asik.ai.data.model.FinancialReport
import com.asik.ai.data.model.PlaceSentimentReport
import com.asik.ai.data.remote.GeminiApiClient

data class AdvisorReply(
    val text: String,
    val engineSource: String
)

object ChatAdvisorService {

    suspend fun reply(
        query: String,
        businessName: String,
        report: FinancialReport,
        geminiApiKey: String,
        placeReport: PlaceSentimentReport? = null
    ): AdvisorReply {
        val cleanKey = geminiApiKey.trim()
        if (cleanKey.isNotEmpty()) {
            val remoteResult = runCatching {
                GeminiApiClient.generateBusinessReply(
                    apiKey = cleanKey,
                    businessName = businessName,
                    report = report,
                    userQuestion = query
                )
            }
            remoteResult.onSuccess { text ->
                return AdvisorReply(text = text, engineSource = "Gemini API")
            }
            val fallback = LocalAdvisorEngine.generateReply(query, businessName, report, placeReport)
            return AdvisorReply(text = fallback, engineSource = "Lokal (Fallback)")
        }

        val localText = LocalAdvisorEngine.generateReply(query, businessName, report, placeReport)
        return AdvisorReply(text = localText, engineSource = "Lokal (On-Device)")
    }
}