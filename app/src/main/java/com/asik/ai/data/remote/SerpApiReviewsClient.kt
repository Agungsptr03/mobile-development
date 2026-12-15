package com.asik.ai.data.remote

import com.asik.ai.data.model.PlaceCandidate
import com.asik.ai.data.model.RawReviewInput
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class SerpPlaceMeta(
    val dataId: String,
    val place: PlaceCandidate,
    val actualRating: Double?,
    val totalReviewsCount: Int?
)

data class SerpReviewsPage(
    val reviews: List<RawReviewInput>,
    val nextPageToken: String?
)

data class SerpFullFetchResult(
    val place: PlaceCandidate,
    val actualRating: Double?,
    val totalReviewsCount: Int?,
    val reviews: List<RawReviewInput>,
    val pagesFetched: Int
)

object SerpApiReviewsClient {

    private const val BASE_URL = "https://serpapi.com/search.json"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(18, TimeUnit.SECONDS)
            .build()
    }

    fun fetchAllReviews(
        apiKey: String,
        query: String,
        maxPages: Int = 6,
        onProgress: ((page: Int, collectedCount: Int) -> Unit)? = null
    ): SerpFullFetchResult {
        val cleanKey = apiKey.trim()
        require(cleanKey.isNotEmpty()) { "SerpApi Key belum diisi di tab Profil." }
        require(query.isNotBlank()) { "Masukkan nama lokasi UMKM terlebih dahulu." }

        val encodedQuery = URLEncoder.encode(query.trim(), "UTF-8")
        val searchUrl = "$BASE_URL?engine=google_maps&q=$encodedQuery&hl=id&gl=id&api_key=${URLEncoder.encode(cleanKey, "UTF-8")}"
        val searchJson = executeGet(searchUrl)
        val meta = parsePlaceSearchJson(searchJson)

        val collected = mutableListOf<RawReviewInput>()
        val seenKeys = HashSet<String>()
        var nextToken: String? = null
        var pagesFetched = 0

        for (page in 1..maxPages.coerceIn(1, 10)) {
            val sb = StringBuilder("$BASE_URL?engine=google_maps_reviews")
            sb.append("&data_id=").append(URLEncoder.encode(meta.dataId, "UTF-8"))
            sb.append("&hl=id")
            sb.append("&api_key=").append(URLEncoder.encode(cleanKey, "UTF-8"))
            if (!nextToken.isNullOrBlank()) {
                sb.append("&next_page_token=").append(URLEncoder.encode(nextToken, "UTF-8"))
            }

            val pageJson = executeGet(sb.toString())
            val parsed = parseReviewsPageJson(pageJson)
            pagesFetched = page

            for (rev in parsed.reviews) {
                val dedupKey = "${rev.author.lowercase()}|${rev.text.take(60).lowercase()}"
                if (seenKeys.add(dedupKey)) {
                    collected.add(rev)
                }
            }

            onProgress?.invoke(page, collected.size)
            nextToken = parsed.nextPageToken
            if (nextToken.isNullOrBlank() || parsed.reviews.isEmpty()) {
                break
            }
        }

        return SerpFullFetchResult(
            place = meta.place,
            actualRating = meta.actualRating,
            totalReviewsCount = meta.totalReviewsCount,
            reviews = collected,
            pagesFetched = pagesFetched
        )
    }

    private fun executeGet(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val apiError = runCatching {
                JsonParser.parseString(body).asJsonObject.optString("error")
            }.getOrDefault("")

            if (!response.isSuccessful) {
                val detail = if (apiError.isNotBlank()) apiError else "HTTP ${response.code}"
                throw IllegalStateException("SerpApi gagal: $detail")
            }
            if (apiError.isNotBlank()) {
                throw IllegalStateException("SerpApi: $apiError")
            }
            return body
        }
    }

    internal fun parsePlaceSearchJson(jsonText: String): SerpPlaceMeta {
        val root = JsonParser.parseString(jsonText).asJsonObject
        val placeObj = root.optObject("place_results")
            ?: root.optArrayFirstObject("local_results")
            ?: throw IllegalStateException("Lokasi tidak ditemukan di Google Maps melalui SerpApi.")

        val dataId = placeObj.optString("data_id").trim()
        if (dataId.isEmpty()) {
            throw IllegalStateException("ID ulasan lokasi (data_id) tidak tersedia untuk tempat ini.")
        }

        val title = placeObj.optString("title", "Lokasi Google Maps").trim()
        val address = placeObj.optString("address", "Indonesia").trim()
        val rating = placeObj.optDoubleOrNull("rating")
        val reviewsCount = placeObj.optIntOrNull("reviews")
        val gps = placeObj.optObject("gps_coordinates")
        val lat = gps?.optDoubleOrNull("latitude") ?: 0.0
        val lon = gps?.optDoubleOrNull("longitude") ?: 0.0

        return SerpPlaceMeta(
            dataId = dataId,
            place = PlaceCandidate(
                name = title,
                address = address,
                lat = lat,
                lon = lon,
                category = "Google Maps (SerpApi)",
                sourceLabel = "SerpApi Live"
            ),
            actualRating = rating,
            totalReviewsCount = reviewsCount
        )
    }

    internal fun parseReviewsPageJson(jsonText: String): SerpReviewsPage {
        val root = JsonParser.parseString(jsonText).asJsonObject
        val list = mutableListOf<RawReviewInput>()

        val reviewsEl = root.get("reviews")
        if (reviewsEl != null && reviewsEl.isJsonArray) {
            for (elem in reviewsEl.asJsonArray) {
                if (!elem.isJsonObject) continue
                val obj = elem.asJsonObject
                val extracted = obj.optObject("extracted_snippet")
                val snippet = obj.optString("snippet").trim()
                    .ifBlank { extracted?.optString("original")?.trim().orEmpty() }
                    .ifBlank { extracted?.optString("translated")?.trim().orEmpty() }
                if (snippet.isBlank()) continue

                val author = obj.optObject("user")?.optString("name")?.trim().orEmpty()
                    .ifBlank { "Pengulas Google" }
                val rating = obj.optDoubleOrNull("rating")

                list.add(RawReviewInput(author = author, text = snippet, starRating = rating))
            }
        }

        val nextToken = root.optObject("serpapi_pagination")
            ?.optString("next_page_token")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        return SerpReviewsPage(reviews = list, nextPageToken = nextToken)
    }

    private fun JsonObject.optObject(key: String): JsonObject? {
        val el: JsonElement = get(key) ?: return null
        return if (el.isJsonObject) el.asJsonObject else null
    }

    private fun JsonObject.optArrayFirstObject(key: String): JsonObject? {
        val el: JsonElement = get(key) ?: return null
        if (!el.isJsonArray) return null
        val arr = el.asJsonArray
        if (arr.size() == 0) return null
        val first = arr[0]
        return if (first != null && first.isJsonObject) first.asJsonObject else null
    }

    private fun JsonObject.optString(key: String, default: String = ""): String {
        val el: JsonElement = get(key) ?: return default
        return if (el.isJsonPrimitive) el.asString else default
    }

    private fun JsonObject.optDoubleOrNull(key: String): Double? {
        val el: JsonElement = get(key) ?: return null
        return if (el.isJsonPrimitive) runCatching { el.asDouble }.getOrNull() else null
    }

    private fun JsonObject.optIntOrNull(key: String): Int? {
        val el: JsonElement = get(key) ?: return null
        return if (el.isJsonPrimitive) runCatching { el.asInt }.getOrNull() else null
    }
}