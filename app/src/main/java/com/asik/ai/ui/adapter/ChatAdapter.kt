package com.asik.ai.ui.adapter

import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.graphics.Typeface
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.RecyclerView
import com.asik.ai.data.model.ChatMessage
import com.asik.ai.databinding.ItemChatAssistantBinding
import com.asik.ai.databinding.ItemChatTypingBinding
import com.asik.ai.databinding.ItemChatUserBinding

class ChatAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    private val items = mutableListOf<ChatMessage>()
    private val animatedMessageIds = HashSet<String>()
    private val enterInterpolator = DecelerateInterpolator(2.2f)

    fun submitMessages(messages: List<ChatMessage>, animateExisting: Boolean = false) {
        items.clear()
        animatedMessageIds.clear()
        items.addAll(messages)
        if (!animateExisting) {
            messages.forEach { animatedMessageIds.add(it.id) }
        }
        notifyDataSetChanged()
    }

    fun getMessagesSnapshot(): List<ChatMessage> = items.toList()

    fun addMessage(message: ChatMessage): Int {
        items.add(message)
        val idx = items.lastIndex
        notifyItemInserted(idx)
        return idx
    }

    fun removeLastIfTyping() {
        val lastIdx = items.lastIndex
        if (lastIdx >= 0 && items[lastIdx].isTyping) {
            items.removeAt(lastIdx)
            notifyItemRemoved(lastIdx)
        }
    }

    fun updateMessageText(position: Int, newText: String) {
        if (position in items.indices) {
            items[position] = items[position].copy(text = newText)
            notifyItemChanged(position, PAYLOAD_STREAM_TEXT)
        }
    }

    override fun getItemViewType(position: Int): Int {
        val item = items[position]
        return when {
            item.isTyping -> VIEW_TYPE_TYPING
            item.isUser -> VIEW_TYPE_USER
            else -> VIEW_TYPE_ASSISTANT
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            VIEW_TYPE_TYPING -> TypingViewHolder(ItemChatTypingBinding.inflate(inflater, parent, false))
            VIEW_TYPE_USER -> UserViewHolder(ItemChatUserBinding.inflate(inflater, parent, false))
            else -> AssistantViewHolder(ItemChatAssistantBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val item = items[position]
        when (holder) {
            is UserViewHolder -> holder.bind(item)
            is AssistantViewHolder -> holder.bind(item)
            is TypingViewHolder -> holder.startAnimation()
        }

        if (animatedMessageIds.add(item.id)) {
            holder.itemView.alpha = 0f
            holder.itemView.translationY = 18f
            holder.itemView.animate()
                .alpha(1f)
                .translationY(0f)
                .setDuration(260L)
                .setInterpolator(enterInterpolator)
                .start()
        }
    }

    override fun onBindViewHolder(
        holder: RecyclerView.ViewHolder,
        position: Int,
        payloads: MutableList<Any>
    ) {
        if (payloads.contains(PAYLOAD_STREAM_TEXT) && holder is AssistantViewHolder) {
            holder.bindTextOnly(items[position].text)
            return
        }
        super.onBindViewHolder(holder, position, payloads)
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        if (holder is TypingViewHolder) {
            holder.stopAnimation()
        }
    }

    override fun getItemCount(): Int = items.size

    private class UserViewHolder(
        private val binding: ItemChatUserBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: ChatMessage) {
            binding.tvMessageUser.text = item.text
        }
    }

    private class AssistantViewHolder(
        private val binding: ItemChatAssistantBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        fun bind(item: ChatMessage) {
            val sourceLabel = if (item.engineSource.isNotBlank()) {
                "ASIK AI  •  ${item.engineSource}"
            } else {
                "ASIK AI"
            }
            binding.tvEngineSource.text = sourceLabel
            binding.tvMessageAssistant.text = formatBoldMarkdown(item.text)
        }

        fun bindTextOnly(rawText: String) {
            binding.tvMessageAssistant.text = formatBoldMarkdown(rawText)
        }
    }

    private class TypingViewHolder(
        private val binding: ItemChatTypingBinding
    ) : RecyclerView.ViewHolder(binding.root) {
        private var animSet: AnimatorSet? = null

        fun startAnimation() {
            stopAnimation()
            val dots = listOf(binding.dot1, binding.dot2, binding.dot3)
            val animators = dots.mapIndexed { idx, dot ->
                ObjectAnimator.ofFloat(dot, View.TRANSLATION_Y, 0f, -9f, 0f).apply {
                    duration = 560L
                    startDelay = idx * 140L
                    repeatCount = ValueAnimator.INFINITE
                }
            }
            animSet = AnimatorSet().apply {
                playTogether(animators)
                start()
            }
        }

        fun stopAnimation() {
            animSet?.cancel()
            animSet = null
            binding.dot1.translationY = 0f
            binding.dot2.translationY = 0f
            binding.dot3.translationY = 0f
        }
    }

    companion object {
        private const val VIEW_TYPE_USER = 1
        private const val VIEW_TYPE_ASSISTANT = 2
        private const val VIEW_TYPE_TYPING = 3
        private const val PAYLOAD_STREAM_TEXT = "stream_text"

        internal fun formatBoldMarkdown(raw: String): CharSequence {
            val builder = SpannableStringBuilder()
            var i = 0
            while (i < raw.length) {
                if (i + 1 < raw.length && raw[i] == '*' && raw[i + 1] == '*') {
                    val endIdx = raw.indexOf("**", i + 2)
                    if (endIdx > i + 2) {
                        val startSpan = builder.length
                        builder.append(raw.substring(i + 2, endIdx))
                        builder.setSpan(
                            StyleSpan(Typeface.BOLD),
                            startSpan,
                            builder.length,
                            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
                        )
                        i = endIdx + 2
                        continue
                    }
                }
                builder.append(raw[i])
                i++
            }
            return builder
        }
    }
}