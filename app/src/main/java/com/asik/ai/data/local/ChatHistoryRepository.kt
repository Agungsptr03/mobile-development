package com.asik.ai.data.local

import android.content.Context
import android.content.SharedPreferences
import com.asik.ai.data.model.ChatMessage
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

class ChatHistoryRepository(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val gson = Gson()

    fun getMessages(): List<ChatMessage> {
        val raw = prefs.getString(KEY_MESSAGES, null) ?: return emptyList()
        val type = object : TypeToken<List<ChatMessage>>() {}.type
        return runCatching {
            gson.fromJson<List<ChatMessage>>(raw, type)
                ?.filter { !it.isTyping }
                ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun saveMessages(messages: List<ChatMessage>) {
        val clean = messages.filter { !it.isTyping && it.text.isNotBlank() }.takeLast(MAX_SAVED_MESSAGES)
        prefs.edit().putString(KEY_MESSAGES, gson.toJson(clean)).apply()
    }

    fun getLastContextSignature(): String {
        return prefs.getString(KEY_CONTEXT_SIGNATURE, "").orEmpty()
    }

    fun saveContextSignature(signature: String) {
        prefs.edit().putString(KEY_CONTEXT_SIGNATURE, signature).apply()
    }

    fun clearHistory() {
        prefs.edit()
            .remove(KEY_MESSAGES)
            .remove(KEY_CONTEXT_SIGNATURE)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "asik_ai_chat_history_prefs"
        private const val KEY_MESSAGES = "chat_messages_json"
        private const val KEY_CONTEXT_SIGNATURE = "chat_context_signature"
        private const val MAX_SAVED_MESSAGES = 60
    }
}