package com.asik.ai.domain.engine

import com.asik.ai.data.model.FinancialTransaction
import com.asik.ai.data.model.SentimentSummary
import java.util.Locale

object SentimentAnalyzer {

    private val positiveLexicon = setOf(
        "enak", "ramah", "cepat", "murah", "mantap", "bagus", "puas", "nyaman", "bersih",
        "segar", "wangi", "rapi", "recommended", "rekomen", "langganan", "lezat", "gurih",
        "terjangkau", "memuaskan", "suka", "mantul", "juara", "ramai", "stabil", "lancar",
        "good", "great", "fast", "friendly", "delicious", "fresh", "clean", "satisfied"
    )

    private val negativeLexicon = setOf(
        "lama", "mahal", "dingin", "basi", "kurang", "kecewa", "lambat", "antri", "antre",
        "antrean", "kotor", "asin", "hambar", "habis", "kosong", "jutek", "kasar", "salah",
        "bocor", "tumpah", "telat", "terlambat", "porsi", "kecil", "mahal", "complain",
        "komplain", "buruk", "jelek", "rugi", "sepi", "bad", "slow", "cold", "expensive", "rude"
    )

    private val negations = setOf("tidak", "tak", "nggak", "gak", "ga", "belum", "bukan", "kurang", "not", "never")

    fun analyze(transactions: List<FinancialTransaction>): SentimentSummary {
        val feedbacks = transactions.map { it.customerFeedback.trim() }.filter { it.isNotEmpty() }
        if (feedbacks.isEmpty()) {
            return SentimentSummary(
                totalFeedback = 0,
                positiveCount = 0,
                neutralCount = 0,
                negativeCount = 0,
                positivePct = 0.0,
                neutralPct = 0.0,
                negativePct = 0.0,
                topPositiveKeywords = emptyList(),
                topNegativeKeywords = emptyList(),
                sampleNegativeNotes = emptyList()
            )
        }

        var positive = 0
        var neutral = 0
        var negative = 0
        val posWordFreq = mutableMapOf<String, Int>()
        val negWordFreq = mutableMapOf<String, Int>()
        val negativeNotes = mutableListOf<String>()

        for (note in feedbacks) {
            val tokens = note.lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }

            var score = 0
            for (i in tokens.indices) {
                val word = tokens[i]
                val isNegated = i > 0 && tokens[i - 1] in negations

                when {
                    word in positiveLexicon -> {
                        if (isNegated) {
                            score -= 1
                            negWordFreq["kurang $word"] = (negWordFreq["kurang $word"] ?: 0) + 1
                        } else {
                            score += 1
                            posWordFreq[word] = (posWordFreq[word] ?: 0) + 1
                        }
                    }
                    word in negativeLexicon -> {
                        if (isNegated && word != "kurang") {
                            score += 1
                        } else if (word != "kurang") {
                            score -= 1
                            negWordFreq[word] = (negWordFreq[word] ?: 0) + 1
                        }
                    }
                }
            }

            when {
                score > 0 -> positive++
                score < 0 -> {
                    negative++
                    if (negativeNotes.size < 3) {
                        negativeNotes.add(note)
                    }
                }
                else -> neutral++
            }
        }

        val total = feedbacks.size.toDouble()
        return SentimentSummary(
            totalFeedback = feedbacks.size,
            positiveCount = positive,
            neutralCount = neutral,
            negativeCount = negative,
            positivePct = (positive / total) * 100.0,
            neutralPct = (neutral / total) * 100.0,
            negativePct = (negative / total) * 100.0,
            topPositiveKeywords = posWordFreq.entries.sortedByDescending { it.value }.take(4).map { it.key },
            topNegativeKeywords = negWordFreq.entries.sortedByDescending { it.value }.take(4).map { it.key },
            sampleNegativeNotes = negativeNotes
        )
    }
}