package com.asik.ai.data.remote

import com.asik.ai.data.model.FinancialReport
import com.asik.ai.util.FormatUtils
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.Header
import retrofit2.http.POST
import java.util.concurrent.TimeUnit

data class GeminiPart(val text: String? = null)
data class GeminiContent(val role: String? = null, val parts: List<GeminiPart>)
data class GeminiRequest(val contents: List<GeminiContent>)
data class GeminiCandidate(val content: GeminiContent? = null)
data class GeminiResponse(val candidates: List<GeminiCandidate>? = null)

interface GeminiService {
    @POST("v1beta/models/gemini-2.0-flash:generateContent")
    suspend fun generateContent(
        @Header("x-goog-api-key") apiKey: String,
        @Body request: GeminiRequest
    ): GeminiResponse
}

object GeminiApiClient {

    private const val BASE_URL = "https://generativelanguage.googleapis.com/"

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .writeTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    private val service: GeminiService by lazy {
        Retrofit.Builder()
            .baseUrl(BASE_URL)
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(GeminiService::class.java)
    }

    suspend fun generateBusinessReply(
        apiKey: String,
        businessName: String,
        report: FinancialReport,
        userQuestion: String
    ): String {
        val topCategories = report.categoryBreakdowns.take(3).joinToString("; ") {
            "${it.category}: ${FormatUtils.formatRupiah(it.totalAmount)} (${FormatUtils.formatPercent(it.percentage)})"
        }.ifBlank { "Tidak ada" }

        val sentimentSummary = if (report.sentiment.totalFeedback > 0) {
            "Total ${report.sentiment.totalFeedback} ulasan (Positif ${FormatUtils.formatPercent(report.sentiment.positivePct)}, Negatif ${FormatUtils.formatPercent(report.sentiment.negativePct)}, keluhan utama: ${report.sentiment.topNegativeKeywords.joinToString(", ").ifBlank { "-" }})"
        } else {
            "Belum ada data ulasan"
        }

        val prompt = buildString {
            append("Kamu adalah konsultan keuangan dan bisnis UMKM profesional bernama ASIK AI. ")
            append("Jawab dalam Bahasa Indonesia yang ringkas, langsung ke inti, dan hanya merujuk pada data faktual berikut tanpa mengarang angka baru.\n\n")
            append("DATA LAPORAN AKTIF:\n")
            append("- Nama Usaha: $businessName\n")
            append("- Sumber File: ${report.sourceName} (${report.transactionCount} transaksi)\n")
            append("- Skor Kesehatan: ${report.healthScore}/100 (${report.healthStatus.label})\n")
            append("- Total Pemasukan: ${FormatUtils.formatRupiah(report.totalIncome)}\n")
            append("- Total Pengeluaran: ${FormatUtils.formatRupiah(report.totalExpense)}\n")
            append("- Laba/Rugi Bersih: ${FormatUtils.formatRupiah(report.netProfit)}\n")
            append("- Margin Bersih: ${FormatUtils.formatPercent(report.profitMarginPct)}\n")
            append("- Rasio Pengeluaran: ${FormatUtils.formatPercent(report.expenseRatioPct)}\n")
            append("- 3 Pengeluaran Terbesar: $topCategories\n")
            append("- Sentimen Pelanggan: $sentimentSummary\n\n")
            append("PERTANYAAN PENGGUNA:\n")
            append(userQuestion.trim())
        }

        val request = GeminiRequest(
            contents = listOf(
                GeminiContent(
                    role = "user",
                    parts = listOf(GeminiPart(text = prompt))
                )
            )
        )

        val response = service.generateContent(apiKey = apiKey, request = request)
        val text = response.candidates
            ?.firstOrNull()
            ?.content
            ?.parts
            ?.mapNotNull { it.text }
            ?.joinToString("\n")
            ?.trim()

        if (text.isNullOrBlank()) {
            throw IllegalStateException("Respons Gemini API kosong.")
        }
        return text
    }
}