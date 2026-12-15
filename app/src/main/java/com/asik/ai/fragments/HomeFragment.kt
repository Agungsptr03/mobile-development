package com.asik.ai.fragments

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.transition.TransitionManager
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import com.asik.ai.MainActivity
import com.asik.ai.R
import com.asik.ai.data.local.ReportRepository
import com.asik.ai.data.local.SessionManager
import com.asik.ai.data.model.BusinessRecommendation
import com.asik.ai.data.model.CategoryBreakdown
import com.asik.ai.data.model.FinancialReport
import com.asik.ai.data.model.HealthStatus
import com.asik.ai.data.model.PeriodCashflow
import com.asik.ai.data.model.RecommendationPriority
import com.asik.ai.databinding.FragmentHomeBinding
import com.asik.ai.databinding.ItemCategoryBreakdownBinding
import com.asik.ai.databinding.ItemRecommendationBinding
import com.asik.ai.domain.engine.FinancialHealthEngine
import com.asik.ai.ui.components.ExpenseDonutView
import com.asik.ai.ui.components.FintechAreaChartView
import com.asik.ai.ui.components.MotionUtils
import com.asik.ai.util.FormatUtils
import kotlin.math.roundToInt

class HomeFragment : Fragment() {

    private var _binding: FragmentHomeBinding? = null
    private val binding get() = _binding!!

    private lateinit var reportRepository: ReportRepository
    private lateinit var sessionManager: SessionManager
    private var activeReport: FinancialReport? = null
    private var hasAnimatedEntrance = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentHomeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        reportRepository = ReportRepository(requireContext())
        sessionManager = SessionManager(requireContext())

        MotionUtils.attachSpringPress(binding.btnSwitchData)
        MotionUtils.attachSpringPress(binding.btnAskAssistant)
        MotionUtils.attachSpringPress(binding.btnOpenMapsSentiment)
        MotionUtils.attachSpringPress(binding.btnResetSimulator)

        binding.btnSwitchData.setOnClickListener {
            (activity as? MainActivity)?.navigateToTab(MainActivity.TAB_FILE)
        }

        binding.btnOpenMapsSentiment.setOnClickListener {
            (activity as? MainActivity)?.navigateToTab(MainActivity.TAB_MAPS)
        }

        binding.btnAskAssistant.setOnClickListener {
            (activity as? MainActivity)?.navigateToTab(MainActivity.TAB_CHATBOT)
        }

        binding.chartCashflow.onSelectionChanged = { period, metricType ->
            if (_binding != null) {
                renderChartReadout(period, metricType)
            }
        }

        binding.btnMetricNet.setOnClickListener {
            selectChartMetric(FintechAreaChartView.MetricType.NET_PROFIT)
        }
        binding.btnMetricIncome.setOnClickListener {
            selectChartMetric(FintechAreaChartView.MetricType.INCOME)
        }
        binding.btnMetricExpense.setOnClickListener {
            selectChartMetric(FintechAreaChartView.MetricType.EXPENSE)
        }

        binding.donutExpense.onCategorySelected = { selectedIdx ->
            if (_binding != null) {
                highlightCategoryRow(selectedIdx)
            }
        }

        setupWhatIfSimulator()
        renderDashboard(animateEntrance = true)
    }

    override fun onResume() {
        super.onResume()
        if (_binding != null) {
            val latest = reportRepository.getOrSeedDefaultReport()
            if (activeReport?.id != latest.id) {
                resetSimulatorSliders()
                renderDashboard(animateEntrance = true)
            } else {
                updateHeaderIdentity(latest)
            }
        }
    }

    private fun setupWhatIfSimulator() {
        val listener = {
            val report = activeReport
            if (report != null && _binding != null) {
                val costCut = binding.sliderCostCut.value.roundToInt()
                val revGrowth = binding.sliderRevGrowth.value.roundToInt()
                applySimulation(report, costCut, revGrowth)
            }
        }

        binding.sliderCostCut.addOnChangeListener { _, _, _ -> listener() }
        binding.sliderRevGrowth.addOnChangeListener { _, _, _ -> listener() }

        binding.btnResetSimulator.setOnClickListener {
            resetSimulatorSliders()
            activeReport?.let { applySimulation(it, 0, 0) }
        }
    }

    private fun resetSimulatorSliders() {
        binding.sliderCostCut.value = 0f
        binding.sliderRevGrowth.value = 0f
        binding.tvSimCostVal.text = "0%"
        binding.tvSimRevVal.text = "0%"
        MotionUtils.animatePopOut(binding.btnResetSimulator)
        MotionUtils.animatePopOut(binding.tvSimResultBanner)
    }

    private fun applySimulation(report: FinancialReport, costCutPct: Int, revGrowthPct: Int) {
        binding.tvSimCostVal.text = if (costCutPct > 0) "-$costCutPct%" else "0%"
        binding.tvSimRevVal.text = if (revGrowthPct > 0) "+$revGrowthPct%" else "0%"

        if (costCutPct == 0 && revGrowthPct == 0) {
            MotionUtils.animatePopOut(binding.btnResetSimulator)
            MotionUtils.animatePopOut(binding.tvSimResultBanner)
            bindHealthVisuals(
                score = report.healthScore,
                status = report.healthStatus,
                probabilityPct = report.logisticProbability * 100.0,
                summary = buildHealthSummary(report.healthStatus, report.profitMarginPct, report.expenseRatioPct, report.topExpenseCategory),
                animateGauge = false
            )
            bindFinancialNumbers(report.totalIncome, report.totalExpense, report.netProfit, report.profitMarginPct, report.expenseRatioPct)
            return
        }

        val sim = FinancialHealthEngine.simulateScenario(report, costCutPct, revGrowthPct)
        MotionUtils.animatePopIn(binding.btnResetSimulator)
        MotionUtils.animatePopIn(binding.tvSimResultBanner)

        val deltaSign = if (sim.scoreDelta >= 0) "+" else ""
        binding.tvSimResultBanner.text =
            "Proyeksi: Skor ${sim.projectedScore}/100 ($deltaSign${sim.scoreDelta} poin, ${sim.projectedStatus.label})  •  Laba ${FormatUtils.formatCompactRupiah(sim.projectedProfit)}"

        bindHealthVisuals(
            score = sim.projectedScore,
            status = sim.projectedStatus,
            probabilityPct = sim.projectedScore.toDouble(),
            summary = "Mode Simulasi Aktif: efisiensi biaya -$costCutPct% dan target omzet +$revGrowthPct%.",
            animateGauge = false
        )
        bindFinancialNumbers(
            income = sim.projectedIncome,
            expense = sim.projectedExpense,
            profit = sim.projectedProfit,
            marginPct = sim.projectedMarginPct,
            expenseRatioPct = sim.projectedExpenseRatioPct
        )
    }

    private fun renderDashboard(animateEntrance: Boolean) {
        val report = reportRepository.getOrSeedDefaultReport()
        activeReport = report

        updateHeaderIdentity(report)
        bindHealthVisuals(
            score = report.healthScore,
            status = report.healthStatus,
            probabilityPct = report.logisticProbability * 100.0,
            summary = buildHealthSummary(report.healthStatus, report.profitMarginPct, report.expenseRatioPct, report.topExpenseCategory),
            animateGauge = true
        )
        bindFinancialNumbers(
            income = report.totalIncome,
            expense = report.totalExpense,
            profit = report.netProfit,
            marginPct = report.profitMarginPct,
            expenseRatioPct = report.expenseRatioPct
        )
        binding.chartCashflow.setData(report.periodCashflows, animate = true)
        binding.donutExpense.setData(report.categoryBreakdowns, report.totalExpense, animate = true)
        bindCategories(report.categoryBreakdowns)
        bindSentiment(report)
        bindRecommendations(report.recommendations)

        if (animateEntrance && !hasAnimatedEntrance) {
            hasAnimatedEntrance = true
            MotionUtils.animateStaggeredEntrance(
                listOf(
                    binding.cardHeroGauge,
                    binding.sectionSimulator,
                    binding.sectionCashflow,
                    binding.sectionCategories,
                    binding.sectionSentiment,
                    binding.sectionRecommendations
                )
            )
        }
    }

    private fun updateHeaderIdentity(report: FinancialReport) {
        val isBuiltInSample = ReportRepository.AVAILABLE_SAMPLES.any { it.title == report.sourceName }
        if (isBuiltInSample) {
            val cleanTitle = report.sourceName.substringBefore(" (").trim()
            binding.tvBusinessName.text = cleanTitle
            binding.tvReportSource.text = "Sampel UMKM  •  ${report.transactionCount} transaksi  •  ${FormatUtils.formatTimestamp(report.analyzedAtEpochMs)}"
        } else {
            binding.tvBusinessName.text = sessionManager.getBusinessName()
            binding.tvReportSource.text = "${report.sourceName}  •  ${report.transactionCount} transaksi"
        }
    }

    private fun buildHealthSummary(
        status: HealthStatus,
        marginPct: Double,
        expenseRatioPct: Double,
        topCategory: String
    ): String {
        return when (status) {
            HealthStatus.HEALTHY -> "Arus kas dan margin (${FormatUtils.formatPercent(marginPct)}) berada di zona sehat. Pos biaya terbesar ada di $topCategory."
            HealthStatus.WARNING -> "Usaha masih menghasilkan arus kas, namun margin tipis (${FormatUtils.formatPercent(marginPct)}) dan perlu efisiensi di $topCategory."
            HealthStatus.CRITICAL -> "Beban operasional melampaui pendapatan (${FormatUtils.formatPercent(expenseRatioPct)}). Prioritaskan efisiensi biaya dan perbaikan layanan."
        }
    }

    private fun bindHealthVisuals(
        score: Int,
        status: HealthStatus,
        probabilityPct: Double,
        summary: String,
        animateGauge: Boolean
    ) {
        val ctx = requireContext()
        binding.gaugeHealth.setScore(score, status, animate = animateGauge)
        binding.tvHealthBadge.text = status.label
        binding.tvHealthProbability.text = "Model Logistik: ${FormatUtils.formatPercent(probabilityPct)}"
        binding.tvHealthSummary.text = summary

        val (fgColorRes, bgColorRes) = when (status) {
            HealthStatus.HEALTHY -> R.color.status_healthy to R.color.status_healthy_bg
            HealthStatus.WARNING -> R.color.status_warning to R.color.status_warning_bg
            HealthStatus.CRITICAL -> R.color.status_critical to R.color.status_critical_bg
        }
        binding.tvHealthBadge.setTextColor(ContextCompat.getColor(ctx, fgColorRes))
        binding.tvHealthBadge.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, bgColorRes))
    }

    private fun bindFinancialNumbers(
        income: Double,
        expense: Double,
        profit: Double,
        marginPct: Double,
        expenseRatioPct: Double
    ) {
        val ctx = requireContext()
        binding.tvKpiIncome.text = FormatUtils.formatCompactRupiah(income)
        binding.tvKpiExpense.text = FormatUtils.formatCompactRupiah(expense)
        binding.tvKpiProfit.text = FormatUtils.formatCompactRupiah(profit)
        binding.tvKpiMargin.text = FormatUtils.formatPercent(marginPct)
        binding.tvKpiExpenseRatio.text = "Rasio biaya: ${FormatUtils.formatPercent(expenseRatioPct)}"

        val profitColorRes = if (profit >= 0.0) R.color.status_healthy else R.color.status_critical
        binding.tvKpiProfit.setTextColor(ContextCompat.getColor(ctx, profitColorRes))
    }

    private fun selectChartMetric(type: FintechAreaChartView.MetricType) {
        val ctx = requireContext()
        binding.chartCashflow.setMetricType(type)

        val tabs: List<Pair<TextView, FintechAreaChartView.MetricType>> = listOf(
            binding.btnMetricNet to FintechAreaChartView.MetricType.NET_PROFIT,
            binding.btnMetricIncome to FintechAreaChartView.MetricType.INCOME,
            binding.btnMetricExpense to FintechAreaChartView.MetricType.EXPENSE
        )
        val whiteTint = ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.white))
        val activeText = ContextCompat.getColor(ctx, R.color.text_primary)
        val inactiveText = ContextCompat.getColor(ctx, R.color.text_secondary)

        for ((tab, tabType) in tabs) {
            if (tabType == type) {
                tab.setBackgroundResource(R.drawable.bg_pill_rounded)
                tab.backgroundTintList = whiteTint
                tab.setTextColor(activeText)
            } else {
                tab.background = null
                tab.setTextColor(inactiveText)
            }
        }
    }

    private fun renderChartReadout(period: PeriodCashflow, type: FintechAreaChartView.MetricType) {
        val ctx = requireContext()
        binding.tvChartPeriodPill.text = period.periodLabel

        when (type) {
            FintechAreaChartView.MetricType.NET_PROFIT -> {
                val sign = if (period.netCashflow >= 0.0) "+" else ""
                binding.tvChartHeroValue.text = "$sign${FormatUtils.formatCompactRupiah(period.netCashflow)}"
                val colorRes = if (period.netCashflow >= 0.0) R.color.status_healthy else R.color.status_critical
                binding.tvChartHeroValue.setTextColor(ContextCompat.getColor(ctx, colorRes))
                binding.tvChartSubBreakdown.text =
                    "Laba bersih pekan ini  •  Masuk ${FormatUtils.formatCompactRupiah(period.income)}  |  Keluar ${FormatUtils.formatCompactRupiah(period.expense)}"
            }
            FintechAreaChartView.MetricType.INCOME -> {
                binding.tvChartHeroValue.text = FormatUtils.formatCompactRupiah(period.income)
                binding.tvChartHeroValue.setTextColor(ContextCompat.getColor(ctx, R.color.brand_primary))
                binding.tvChartSubBreakdown.text =
                    "Total pemasukan  •  Pengeluaran ${FormatUtils.formatCompactRupiah(period.expense)}"
            }
            FintechAreaChartView.MetricType.EXPENSE -> {
                binding.tvChartHeroValue.text = FormatUtils.formatCompactRupiah(period.expense)
                binding.tvChartHeroValue.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
                binding.tvChartSubBreakdown.text =
                    "Total pengeluaran  •  Pemasukan ${FormatUtils.formatCompactRupiah(period.income)}"
            }
        }

        MotionUtils.pulseAttention(binding.tvChartHeroValue)
    }

    private fun bindCategories(categories: List<CategoryBreakdown>) {
        binding.containerCategories.removeAllViews()
        if (categories.isEmpty()) {
            binding.tvCategoriesEmpty.visibility = View.VISIBLE
            return
        }
        binding.tvCategoriesEmpty.visibility = View.GONE

        val inflater = LayoutInflater.from(requireContext())
        categories.take(5).forEachIndexed { idx, item ->
            val rowBinding = ItemCategoryBreakdownBinding.inflate(inflater, binding.containerCategories, false)
            val colorInt = Color.parseColor(ExpenseDonutView.PALETTE[idx % ExpenseDonutView.PALETTE.size])

            rowBinding.viewCatDot.backgroundTintList = ColorStateList.valueOf(colorInt)
            rowBinding.tvCatName.text = item.category
            rowBinding.tvCatAmount.text = FormatUtils.formatCompactRupiah(item.totalAmount)
            rowBinding.tvCatPercent.text = FormatUtils.formatPercent(item.percentage)
            rowBinding.tvCatPercent.setTextColor(colorInt)
            rowBinding.progressCat.progressTintList = ColorStateList.valueOf(colorInt)
            MotionUtils.animateProgress(rowBinding.progressCat, item.percentage.roundToInt().coerceIn(3, 100), delayMs = idx * 70L)

            rowBinding.root.setOnClickListener {
                binding.donutExpense.selectIndex(idx)
                highlightCategoryRow(idx)
            }
            binding.containerCategories.addView(rowBinding.root)
        }
    }

    private fun highlightCategoryRow(selectedIdx: Int) {
        val count = binding.containerCategories.childCount
        for (i in 0 until count) {
            val child = binding.containerCategories.getChildAt(i)
            val targetAlpha = if (selectedIdx == -1 || i == selectedIdx) 1f else 0.42f
            child.animate().alpha(targetAlpha).setDuration(200L).start()
        }
    }

    private fun bindSentiment(report: FinancialReport) {
        val s = report.sentiment
        binding.tvSentimentTotal.text = "${s.totalFeedback} ulasan"

        if (s.totalFeedback == 0) {
            binding.tvSentimentEmpty.visibility = View.VISIBLE
            binding.layoutSentimentContent.visibility = View.GONE
            return
        }

        binding.tvSentimentEmpty.visibility = View.GONE
        binding.layoutSentimentContent.visibility = View.VISIBLE

        setWeight(binding.barSentimentPos, s.positiveCount.toFloat())
        setWeight(binding.barSentimentNeu, s.neutralCount.toFloat())
        setWeight(binding.barSentimentNeg, s.negativeCount.toFloat())

        binding.tvSentimentPos.text = "Positif: ${FormatUtils.formatPercent(s.positivePct)}"
        binding.tvSentimentNeu.text = "Netral: ${FormatUtils.formatPercent(s.neutralPct)}"
        binding.tvSentimentNeg.text = "Negatif: ${FormatUtils.formatPercent(s.negativePct)}"

        val parts = mutableListOf<String>()
        if (s.topPositiveKeywords.isNotEmpty()) {
            parts.add("Pujian: ${s.topPositiveKeywords.joinToString(", ")}")
        }
        if (s.topNegativeKeywords.isNotEmpty()) {
            parts.add("Keluhan: ${s.topNegativeKeywords.joinToString(", ")}")
        }
        binding.tvSentimentKeywords.text = parts.joinToString("  •  ").ifBlank {
            "Ulasan didominasi pernyataan netral."
        }

        val firstComplaint = s.sampleNegativeNotes.firstOrNull()
        if (!firstComplaint.isNullOrBlank()) {
            binding.tvSentimentSampleNegative.visibility = View.VISIBLE
            binding.tvSentimentSampleNegative.text = "Sorotan keluhan: \"$firstComplaint\""
        } else {
            binding.tvSentimentSampleNegative.visibility = View.GONE
        }
    }

    private fun setWeight(view: View, weight: Float) {
        val params = view.layoutParams as LinearLayout.LayoutParams
        params.weight = weight
        view.layoutParams = params
        view.visibility = if (weight > 0f) View.VISIBLE else View.GONE
    }

    private fun bindRecommendations(recommendations: List<BusinessRecommendation>) {
        binding.containerRecommendations.removeAllViews()
        val ctx = requireContext()
        val inflater = LayoutInflater.from(ctx)

        recommendations.forEachIndexed { index, rec ->
            val itemBinding = ItemRecommendationBinding.inflate(inflater, binding.containerRecommendations, false)
            itemBinding.tvRecPriority.text = rec.priority.label
            itemBinding.tvRecArea.text = rec.area
            itemBinding.tvRecTitle.text = rec.title
            itemBinding.tvRecDetail.text = rec.detail

            val (fgRes, bgRes) = when (rec.priority) {
                RecommendationPriority.HIGH -> R.color.status_critical to R.color.status_critical_bg
                RecommendationPriority.MEDIUM -> R.color.status_warning to R.color.status_warning_bg
                RecommendationPriority.LOW -> R.color.status_healthy to R.color.status_healthy_bg
            }
            itemBinding.tvRecPriority.setTextColor(ContextCompat.getColor(ctx, fgRes))
            itemBinding.tvRecPriority.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, bgRes))

            var expanded = index == 0
            itemBinding.tvRecDetail.visibility = if (expanded) View.VISIBLE else View.GONE
            itemBinding.ivRecChevron.rotation = if (expanded) 180f else 0f

            itemBinding.root.setOnClickListener {
                expanded = !expanded
                TransitionManager.beginDelayedTransition(binding.containerRecommendations)
                itemBinding.tvRecDetail.visibility = if (expanded) View.VISIBLE else View.GONE
                itemBinding.ivRecChevron.animate()
                    .rotation(if (expanded) 180f else 0f)
                    .setDuration(240L)
                    .start()
            }

            binding.containerRecommendations.addView(itemBinding.root)
        }
    }
}