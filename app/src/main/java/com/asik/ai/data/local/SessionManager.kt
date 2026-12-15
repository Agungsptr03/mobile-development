package com.asik.ai.data.local

import android.content.Context
import android.content.SharedPreferences

class SessionManager(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isDemoMode(): Boolean = prefs.getBoolean(KEY_DEMO_MODE, false)

    fun startDemoSession(businessName: String = DEFAULT_DEMO_BUSINESS) {
        prefs.edit()
            .putBoolean(KEY_DEMO_MODE, true)
            .putString(KEY_BUSINESS_NAME, businessName.ifBlank { DEFAULT_DEMO_BUSINESS })
            .apply()
    }

    fun clearDemoSession() {
        prefs.edit()
            .putBoolean(KEY_DEMO_MODE, false)
            .apply()
    }

    fun getBusinessName(fallback: String = DEFAULT_DEMO_BUSINESS): String {
        return prefs.getString(KEY_BUSINESS_NAME, null)?.takeIf { it.isNotBlank() } ?: fallback
    }

    fun saveBusinessName(name: String) {
        prefs.edit()
            .putString(KEY_BUSINESS_NAME, name.trim())
            .apply()
    }

    fun getGeminiApiKey(): String {
        return prefs.getString(KEY_GEMINI_API_KEY, "")?.trim().orEmpty()
    }

    fun saveGeminiApiKey(apiKey: String) {
        prefs.edit()
            .putString(KEY_GEMINI_API_KEY, apiKey.trim())
            .apply()
    }

    fun clearGeminiApiKey() {
        prefs.edit()
            .remove(KEY_GEMINI_API_KEY)
            .apply()
    }

    fun hasGeminiApiKey(): Boolean = getGeminiApiKey().isNotEmpty()

    fun getSerpApiKey(): String {
        return prefs.getString(KEY_SERP_API_KEY, "")?.trim().orEmpty()
    }

    fun saveSerpApiKey(apiKey: String) {
        prefs.edit()
            .putString(KEY_SERP_API_KEY, apiKey.trim())
            .apply()
    }

    fun clearSerpApiKey() {
        prefs.edit()
            .remove(KEY_SERP_API_KEY)
            .apply()
    }

    fun hasSerpApiKey(): Boolean = getSerpApiKey().isNotEmpty()

    companion object {
        private const val PREFS_NAME = "asik_ai_session_prefs"
        private const val KEY_DEMO_MODE = "is_demo_mode"
        private const val KEY_BUSINESS_NAME = "business_name"
        private const val KEY_GEMINI_API_KEY = "gemini_api_key_local"
        private const val KEY_SERP_API_KEY = "serp_api_key_local"
        const val DEFAULT_DEMO_BUSINESS = "Kedai Kopi Nusantara (Demo)"
        const val DEMO_EMAIL = "demo@asikai.local"
    }
}