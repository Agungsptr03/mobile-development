package com.asik.ai.fragments

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.asik.ai.R
import com.asik.ai.data.local.ChatHistoryRepository
import com.asik.ai.data.local.PlaceSentimentRepository
import com.asik.ai.data.local.ReportRepository
import com.asik.ai.data.local.SessionManager
import com.asik.ai.data.model.ChatMessage
import com.asik.ai.data.model.FinancialReport
import com.asik.ai.data.model.PlaceSentimentReport
import com.asik.ai.databinding.FragmentChatbotBinding
import com.asik.ai.domain.engine.ChatAdvisorService
import com.asik.ai.domain.engine.LocalAdvisorEngine
import com.asik.ai.ui.adapter.ChatAdapter
import com.asik.ai.ui.components.MotionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ChatbotFragment : Fragment() {

    private var _binding: FragmentChatbotBinding? = null
    private val binding get() = _binding!!

    private lateinit var reportRepository: ReportRepository
    private lateinit var placeRepository: PlaceSentimentRepository
    private lateinit var chatHistoryRepository: ChatHistoryRepository
    private lateinit var sessionManager: SessionManager
    private lateinit var chatAdapter: ChatAdapter

    private var activeReport: FinancialReport? = null
    private var activePlaceReport: PlaceSentimentReport? = null
    private var streamingJob: Job? = null
    private var currentStreamingFullText: String = ""
    private var currentStreamingPosition: Int = -1
    private var isResponding = false

    private lateinit var promptChips: List<TextView>

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentChatbotBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onDestroyView() {
        // Jika sedang streaming saat user pindah tab, simpan penuh teksnya agar tidak terpotong/hilang!
        if (isResponding && currentStreamingPosition >= 0 && currentStreamingFullText.isNotEmpty()) {
            chatAdapter.removeLastIfTyping()
            chatAdapter.updateMessageText(currentStreamingPosition, currentStreamingFullText)
            chatHistoryRepository.saveMessages(chatAdapter.getMessagesSnapshot())
        }
        streamingJob?.cancel()
        super.onDestroyView()
        _binding = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        reportRepository = ReportRepository(requireContext())
        placeRepository = PlaceSentimentRepository(requireContext())
        chatHistoryRepository = ChatHistoryRepository(requireContext())
        sessionManager = SessionManager(requireContext())
        chatAdapter = ChatAdapter()

        promptChips = listOf(
            binding.chipPrompt1,
            binding.chipPrompt2,
            binding.chipPrompt3,
            binding.chipPrompt4
        )

        val dockClearancePx = resources.getDimensionPixelSize(R.dimen.content_bottom_clearance)
        val compactBottomPx = (10 * resources.displayMetrics.density).toInt()
        ViewCompat.setOnApplyWindowInsetsListener(binding.root) { _, insets ->
            val imeOpen = insets.isVisible(WindowInsetsCompat.Type.ime())
            binding.chatInputWrapper.setPadding(
                binding.chatInputWrapper.paddingLeft,
                binding.chatInputWrapper.paddingTop,
                binding.chatInputWrapper.paddingRight,
                if (imeOpen) compactBottomPx else dockClearancePx
            )
            insets
        }

        binding.rvChat.apply {
            layoutManager = LinearLayoutManager(requireContext())
            itemAnimator = null
            adapter = chatAdapter
        }

        MotionUtils.attachSpringPress(binding.btnSendChat)
        MotionUtils.attachSpringPress(binding.btnResetChat)
        promptChips.forEach { MotionUtils.attachSpringPress(it) }

        setupInteractions()
        restoreOrInitConversation()
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            updateEngineBadge()
            syncContextWithoutWipingHistory()
        }
    }

    private fun setupInteractions() {
        binding.btnSendChat.setOnClickListener {
            if (isResponding) {
                stopStreamingEarly()
            } else {
                sendCurrentInput()
            }
        }

        binding.edtChatInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND && !isResponding) {
                sendCurrentInput()
                true
            } else {
                false
            }
        }

        binding.btnResetChat.setOnClickListener {
            streamingJob?.cancel()
            setRespondingState(false)
            chatHistoryRepository.clearHistory()
            startFreshConversation()
        }

        promptChips.forEach { chip ->
            chip.setOnClickListener {
                if (!isResponding) {
                    sendQuery(chip.text.toString())
                }
            }
        }
    }

    private fun restoreOrInitConversation() {
        val report = reportRepository.getOrSeedDefaultReport()
        val placeReport = placeRepository.getLatestPlaceReport()
        activeReport = report
        activePlaceReport = placeReport
        updateHeaderContext(report, placeReport)

        val savedMessages = chatHistoryRepository.getMessages()
        val currentSignature = buildContextSignature(report, placeReport)
        val savedSignature = chatHistoryRepository.getLastContextSignature()

        if (savedMessages.isEmpty()) {
            startFreshConversation()
        } else {
            chatAdapter.submitMessages(savedMessages, animateExisting = false)
            val lastUserMsg = savedMessages.lastOrNull { it.isUser }?.text.orEmpty()
            updateChips(LocalAdvisorEngine.suggestFollowUpPrompts(lastUserMsg, placeReport != null))

            // Jika pengguna baru mengganti laporan atau memindai lokasi Maps baru, tambahkan info update konteks tanpa menghapus chat lama
            if (savedSignature.isNotBlank() && savedSignature != currentSignature) {
                appendContextSwitchNotice(report, placeReport)
                chatHistoryRepository.saveContextSignature(currentSignature)
            }

            binding.rvChat.post {
                if (_binding != null && chatAdapter.itemCount > 0) {
                    binding.rvChat.scrollToPosition(chatAdapter.itemCount - 1)
                }
            }
        }
    }

    private fun syncContextWithoutWipingHistory() {
        val report = reportRepository.getOrSeedDefaultReport()
        val placeReport = placeRepository.getLatestPlaceReport()
        val newSig = buildContextSignature(report, placeReport)
        val oldSig = chatHistoryRepository.getLastContextSignature()

        activeReport = report
        activePlaceReport = placeReport
        updateHeaderContext(report, placeReport)

        if (oldSig.isNotBlank() && oldSig != newSig && chatAdapter.itemCount > 0) {
            appendContextSwitchNotice(report, placeReport)
            chatHistoryRepository.saveContextSignature(newSig)
        }
    }

    private fun startFreshConversation() {
        val report = reportRepository.getOrSeedDefaultReport()
        val placeReport = placeRepository.getLatestPlaceReport()
        val businessName = resolveActiveBusinessName(report)
        activeReport = report
        activePlaceReport = placeReport

        updateHeaderContext(report, placeReport)
        updateChips(LocalAdvisorEngine.suggestFollowUpPrompts("", placeReport != null))

        val welcome = ChatMessage(
            text = LocalAdvisorEngine.buildWelcomeMessage(businessName, report, placeReport),
            isUser = false,
            engineSource = if (sessionManager.hasGeminiApiKey()) "Hybrid Siap" else "On-Device AI"
        )
        chatAdapter.submitMessages(listOf(welcome), animateExisting = true)
        chatHistoryRepository.saveMessages(listOf(welcome))
        chatHistoryRepository.saveContextSignature(buildContextSignature(report, placeReport))
        binding.rvChat.scrollToPosition(0)
    }

    private fun appendContextSwitchNotice(report: FinancialReport, placeReport: PlaceSentimentReport?) {
        val noticeText = buildString {
            append("**Konteks Data Diperbarui:** Sekarang aktif laporan **${report.sourceName}** (Skor **${report.healthScore}/100**)")
            if (placeReport != null) {
                append(" + Google Maps **${placeReport.placeName}** (${placeReport.totalReviews} ulasan asli)")
            }
            append(". Riwayat percakapan sebelumnya tetap tersimpan.")
        }
        val msg = ChatMessage(text = noticeText, isUser = false, engineSource = "Sinkronisasi Data")
        chatAdapter.addMessage(msg)
        chatHistoryRepository.saveMessages(chatAdapter.getMessagesSnapshot())
        scrollToLatest()
    }

    private fun buildContextSignature(report: FinancialReport, placeReport: PlaceSentimentReport?): String {
        return "${report.id}|${placeReport?.analyzedAtEpochMs ?: 0L}"
    }

    private fun updateHeaderContext(report: FinancialReport, placeReport: PlaceSentimentReport?) {
        val mapsSuffix = if (placeReport != null) " + Maps (${placeReport.placeName})" else ""
        binding.tvChatContext.text = "Konteks: ${report.sourceName} (${report.healthScore}/100)$mapsSuffix"
        updateEngineBadge()
    }

    private fun resolveActiveBusinessName(report: FinancialReport): String {
        val isBuiltInSample = ReportRepository.AVAILABLE_SAMPLES.any { it.title == report.sourceName }
        return if (isBuiltInSample) {
            report.sourceName.substringBefore(" (").trim()
        } else {
            sessionManager.getBusinessName()
        }
    }

    private fun updateEngineBadge() {
        binding.tvChatEngineBadge.text = if (sessionManager.hasGeminiApiKey()) {
            "Hybrid Gemini"
        } else {
            "On-Device AI"
        }
    }

    private fun updateChips(suggestions: List<String>) {
        promptChips.forEachIndexed { idx, chip ->
            val label = suggestions.getOrNull(idx)
            if (label != null) {
                chip.visibility = View.VISIBLE
                chip.text = label
            } else {
                chip.visibility = View.GONE
            }
        }
    }

    private fun sendCurrentInput() {
        val text = binding.edtChatInput.text?.toString()?.trim().orEmpty()
        if (text.isEmpty() || isResponding) return
        binding.edtChatInput.text?.clear()
        sendQuery(text)
    }

    private fun sendQuery(question: String) {
        if (isResponding) return
        val report = activeReport ?: reportRepository.getOrSeedDefaultReport()
        val placeReport = activePlaceReport
        val businessName = resolveActiveBusinessName(report)
        val apiKey = sessionManager.getGeminiApiKey()

        chatAdapter.addMessage(ChatMessage(text = question, isUser = true))
        chatHistoryRepository.saveMessages(chatAdapter.getMessagesSnapshot())
        chatAdapter.addMessage(ChatMessage(text = "", isUser = false, isTyping = true))
        scrollToLatest()

        setRespondingState(true)

        streamingJob?.cancel()
        streamingJob = viewLifecycleOwner.lifecycleScope.launch {
            val startTime = System.currentTimeMillis()
            val reply = withContext(Dispatchers.IO) {
                ChatAdvisorService.reply(
                    query = question,
                    businessName = businessName,
                    report = report,
                    geminiApiKey = apiKey,
                    placeReport = placeReport
                )
            }

            val elapsed = System.currentTimeMillis() - startTime
            val minThinkingMs = 680L
            if (elapsed < minThinkingMs) {
                delay(minThinkingMs - elapsed)
            }

            if (_binding == null || !isActive) return@launch

            chatAdapter.removeLastIfTyping()
            currentStreamingFullText = reply.text
            currentStreamingPosition = chatAdapter.addMessage(
                ChatMessage(
                    text = "",
                    isUser = false,
                    engineSource = reply.engineSource
                )
            )
            scrollToLatest()

            val tokens = reply.text.split(Regex("(?<=\\s)"))
            val builder = StringBuilder()
            for (token in tokens) {
                if (!isActive || _binding == null) break
                builder.append(token)
                chatAdapter.updateMessageText(currentStreamingPosition, builder.toString())
                scrollToLatest()
                delay(if (token.contains('\n')) 40L else 22L)
            }

            if (_binding != null) {
                chatAdapter.updateMessageText(currentStreamingPosition, reply.text)
                chatHistoryRepository.saveMessages(chatAdapter.getMessagesSnapshot())
                updateChips(LocalAdvisorEngine.suggestFollowUpPrompts(question, placeReport != null))
                setRespondingState(false)
                scrollToLatest()
            }
        }
    }

    private fun stopStreamingEarly() {
        streamingJob?.cancel()
        chatAdapter.removeLastIfTyping()
        if (currentStreamingPosition >= 0 && currentStreamingFullText.isNotEmpty()) {
            chatAdapter.updateMessageText(currentStreamingPosition, currentStreamingFullText)
            chatHistoryRepository.saveMessages(chatAdapter.getMessagesSnapshot())
        }
        setRespondingState(false)
    }

    private fun setRespondingState(responding: Boolean) {
        isResponding = responding
        val ctx = context ?: return
        if (responding) {
            binding.btnSendChat.text = "Stop"
            binding.btnSendChat.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_critical))
        } else {
            binding.btnSendChat.text = "Kirim"
            binding.btnSendChat.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.obsidian_ink))
        }
        promptChips.forEach { it.isEnabled = !responding }
    }

    private fun scrollToLatest() {
        val count = chatAdapter.itemCount
        if (count > 0 && _binding != null) {
            binding.rvChat.post {
                if (_binding != null && chatAdapter.itemCount > 0) {
                    binding.rvChat.smoothScrollToPosition(chatAdapter.itemCount - 1)
                }
            }
        }
    }
}