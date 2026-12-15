package com.asik.ai.data.model

import java.util.UUID

data class ChatMessage(
    val id: String = UUID.randomUUID().toString(),
    val text: String,
    val isUser: Boolean,
    val timestampMs: Long = System.currentTimeMillis(),
    val engineSource: String = "",
    val isTyping: Boolean = false
)