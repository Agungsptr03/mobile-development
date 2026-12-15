package com.asik.ai.data.local

import android.content.Context
import android.content.SharedPreferences
import com.asik.ai.data.model.PlaceSentimentReport
import com.google.gson.Gson

class PlaceSentimentRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    fun saveLatestPlaceReport(report: PlaceSentimentReport) {
        prefs.edit().putString(KEY_LATEST_PLACE, gson.toJson(report)).apply()
    }

    fun getLatestPlaceReport(): PlaceSentimentReport? {
        val raw = prefs.getString(KEY_LATEST_PLACE, null) ?: return null
        return runCatching {
            gson.fromJson(raw, PlaceSentimentReport::class.java)
        }.getOrNull()
    }

    companion object {
        private const val PREFS_NAME = "asik_ai_place_sentiment_prefs"
        private const val KEY_LATEST_PLACE = "latest_place_sentiment_report"
    }
}