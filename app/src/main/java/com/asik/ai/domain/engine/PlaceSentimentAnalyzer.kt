package com.asik.ai.domain.engine

import com.asik.ai.data.model.AnalyzedReviewItem
import com.asik.ai.data.model.AspectSentiment
import com.asik.ai.data.model.PlaceCandidate
import com.asik.ai.data.model.PlaceSentimentReport
import com.asik.ai.data.model.RawReviewInput
import com.asik.ai.util.FormatUtils
import java.util.Locale

object PlaceSentimentAnalyzer {

    private val positiveLexicon = setOf(
        "enak", "ramah", "cepat", "murah", "mantap", "bagus", "puas", "nyaman", "bersih",
        "segar", "wangi", "rapi", "recommended", "rekomen", "langganan", "lezat", "gurih",
        "terjangkau", "memuaskan", "suka", "mantul", "juara", "pas", "konsisten", "oke",
        "lengkap", "adem", "asik", "cozy", "estetik", "aesthetic", "nikmat", "juicy",
        "good", "great", "fast", "friendly", "delicious", "fresh", "clean", "worth", "nice", "best"
    )

    private val negativeLexicon = setOf(
        "lama", "mahal", "dingin", "basi", "kecewa", "lambat", "antri", "antre",
        "antrean", "kotor", "asin", "hambar", "habis", "kosong", "jutek", "kasar", "salah",
        "bocor", "tumpah", "telat", "terlambat", "kecil", "komplain", "complain", "panas",
        "sempit", "kering", "buruk", "jelek", "pahit", "kecut", "bau", "berisik", "susah",
        "bad", "slow", "cold", "expensive", "rude", "dirty", "worst", "disappointed"
    )

    private val negations = setOf("tidak", "tak", "nggak", "gak", "ga", "belum", "bukan", "kurang", "not", "never")

    private val aspectKeywords: Map<String, Set<String>> = linkedMapOf(
        "Produk & Rasa" to setOf(
            "rasa", "enak", "kopi", "coffee", "makanan", "minuman", "menu", "porsi", "segar", "gurih",
            "lezat", "wangi", "pastry", "kuah", "ayam", "sambal", "dingin", "hambar", "basi",
            "kering", "asin", "habis", "kosong", "lengkap", "kualitas", "produk", "nikmat", "latte", "espresso"
        ),
        "Pelayanan" to setOf(
            "pelayanan", "ramah", "cepat", "lambat", "lama", "antri", "antre", "antrean",
            "kasir", "barista", "staff", "staf", "jutek", "kasar", "salah", "pengiriman",
            "telat", "terlambat", "service", "penyajian", "menunggu", "karyawan", "waiter"
        ),
        "Harga & Nilai" to setOf(
            "harga", "murah", "mahal", "terjangkau", "worth", "promo", "diskon", "meriah", "value", "price", "kantong"
        ),
        "Tempat & Kemasan" to setOf(
            "tempat", "bersih", "nyaman", "kotor", "rapi", "kemasan", "bocor", "tumpah",
            "parkir", "parkiran", "sempit", "panas", "suasana", "meja", "colokan", "lokasi",
            "cozy", "adem", "estetik", "aesthetic", "wifi", "toilet", "indoor", "outdoor"
        )
    )

    fun analyzePlaceReviews(
        place: PlaceCandidate,
        rawReviews: List<String>,
        sourceMode: String,
        actualRating: Double? = null
    ): PlaceSentimentReport {
        val mapped = rawReviews
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .mapIndexed { idx, text ->
                RawReviewInput(author = "Ulasan #${idx + 1}", text = text, starRating = null)
            }
        return analyzeStructuredReviews(place, mapped, sourceMode, actualRating)
    }

    fun analyzeStructuredReviews(
        place: PlaceCandidate,
        rawReviews: List<RawReviewInput>,
        sourceMode: String,
        actualRating: Double? = null
    ): PlaceSentimentReport {
        val cleanedReviews = rawReviews
            .map { it.copy(author = it.author.trim().ifBlank { "Pengulas Google" }, text = it.text.trim()) }
            .filter { it.text.isNotEmpty() }

        require(cleanedReviews.isNotEmpty()) { "Minimal harus ada 1 ulasan asli untuk dianalisis." }

        var positiveCount = 0
        var neutralCount = 0
        var negativeCount = 0

        val posWordFreq = mutableMapOf<String, Int>()
        val negWordFreq = mutableMapOf<String, Int>()

        val aspectPos = mutableMapOf<String, Int>()
        val aspectNeg = mutableMapOf<String, Int>()
        val aspectTotal = mutableMapOf<String, Int>()
        aspectKeywords.keys.forEach { key ->
            aspectPos[key] = 0
            aspectNeg[key] = 0
            aspectTotal[key] = 0
        }

        val analyzedItems = mutableListOf<AnalyzedReviewItem>()

        for (review in cleanedReviews) {
            val tokens = review.text.lowercase(Locale.ROOT)
                .replace(Regex("[^a-z0-9\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.isNotBlank() }

            var score = 0
            for (i in tokens.indices) {
                val word = tokens[i]
                val prevNegated = i > 0 && tokens[i - 1] in negations
                when {
                    word in positiveLexicon -> {
                        if (prevNegated) {
                            score -= 1
                            val phrase = "kurang $word"
                            negWordFreq[phrase] = (negWordFreq[phrase] ?: 0) + 1
                        } else {
                            score += 1
                            posWordFreq[word] = (posWordFreq[word] ?: 0) + 1
                        }
                    }
                    word in negativeLexicon -> {
                        if (prevNegated) {
                            score += 1
                        } else {
                            score -= 1
                            negWordFreq[word] = (negWordFreq[word] ?: 0) + 1
                        }
                    }
                }
            }

            // Jika teks netral tetapi ada rating bintang asli dari Google Maps, gunakan bintang sebagai tie-breaker
            if (score == 0 && review.starRating != null) {
                if (review.starRating >= 4.0) score = 1
                else if (review.starRating <= 2.0) score = -1
            }

            val label = when {
                score > 0 -> {
                    positiveCount++
                    "Positif"
                }
                score < 0 -> {
                    negativeCount++
                    "Negatif"
                }
                else -> {
                    neutralCount++
                    "Netral"
                }
            }

            val matchedAspects = mutableListOf<String>()
            for ((aspectName, keywords) in aspectKeywords) {
                if (tokens.any { it in keywords }) {
                    matchedAspects.add(aspectName)
                    aspectTotal[aspectName] = (aspectTotal[aspectName] ?: 0) + 1
                    if (score > 0) {
                        aspectPos[aspectName] = (aspectPos[aspectName] ?: 0) + 1
                    } else if (score < 0) {
                        aspectNeg[aspectName] = (aspectNeg[aspectName] ?: 0) + 1
                    }
                }
            }

            analyzedItems.add(
                AnalyzedReviewItem(
                    author = review.author,
                    text = review.text,
                    sentimentLabel = label,
                    detectedAspects = matchedAspects.ifEmpty { listOf("Umum") },
                    starRating = review.starRating
                )
            )
        }

        val total = cleanedReviews.size.toDouble()
        val posPct = (positiveCount / total) * 100.0
        val neuPct = (neutralCount / total) * 100.0
        val negPct = (negativeCount / total) * 100.0

        val computedRating = actualRating?.coerceIn(1.0, 5.0)
            ?: (1.5 + ((posPct * 1.0 + neuPct * 0.55) / 100.0) * 3.5).coerceIn(1.5, 5.0)

        val aspectList = aspectKeywords.keys.map { aspectName ->
            val mentions = aspectTotal[aspectName] ?: 0
            val p = aspectPos[aspectName] ?: 0
            val n = aspectNeg[aspectName] ?: 0
            AspectSentiment(
                aspectName = aspectName,
                mentionCount = mentions,
                positivePct = if (mentions > 0) (p.toDouble() / mentions) * 100.0 else 0.0,
                negativePct = if (mentions > 0) (n.toDouble() / mentions) * 100.0 else 0.0
            )
        }

        val topPos = posWordFreq.entries.sortedByDescending { it.value }.take(4).map { it.key }
        val topNeg = negWordFreq.entries.sortedByDescending { it.value }.take(4).map { it.key }

        val weakestAspect = aspectList
            .filter { it.mentionCount > 0 && it.negativePct > 0.0 }
            .maxByOrNull { it.negativePct }

        val insight = buildString {
            append("${place.name} mencatat ${FormatUtils.formatPercent(posPct)} sentimen positif ")
            append("dan ${FormatUtils.formatPercent(negPct)} sentimen negatif dari ${cleanedReviews.size} ulasan asli. ")
            if (weakestAspect != null) {
                append("Prioritas perbaikan utama ada pada aspek ${weakestAspect.aspectName} ")
                append("(keluhan ${FormatUtils.formatPercent(weakestAspect.negativePct)}).")
            } else {
                append("Reputasi pelanggan pada lokasi ini terjaga positif.")
            }
        }

        return PlaceSentimentReport(
            placeName = place.name,
            address = place.address,
            lat = place.lat,
            lon = place.lon,
            sourceMode = sourceMode,
            analyzedAtEpochMs = System.currentTimeMillis(),
            estimatedRating = computedRating,
            totalReviews = cleanedReviews.size,
            positiveCount = positiveCount,
            neutralCount = neutralCount,
            negativeCount = negativeCount,
            positivePct = posPct,
            neutralPct = neuPct,
            negativePct = negPct,
            aspectBreakdowns = aspectList,
            topPositiveKeywords = topPos,
            topNegativeKeywords = topNeg,
            reviews = analyzedItems,
            insightSummary = insight
        )
    }
}