package com.asik.ai.fragments

import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.asik.ai.MainActivity
import com.asik.ai.R
import com.asik.ai.data.local.ReportRepository
import com.asik.ai.data.local.SampleDatasetMeta
import com.asik.ai.data.model.FinancialReport
import com.asik.ai.data.model.HealthStatus
import com.asik.ai.databinding.FragmentFileBinding
import com.asik.ai.domain.engine.FinancialHealthEngine
import com.asik.ai.domain.parser.SpreadsheetParser
import com.asik.ai.ui.components.MotionUtils
import com.asik.ai.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

class FileFragment : Fragment() {

    private var _binding: FragmentFileBinding? = null
    private val binding get() = _binding!!

    private lateinit var reportRepository: ReportRepository
    private var selectedFileUri: Uri? = null
    private var selectedFileName: String? = null

    private val selectFileLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@registerForActivityResult
            val displayName = getFileNameFromUri(uri) ?: "laporan.csv"
            if (isSupportedFile(uri, displayName)) {
                selectedFileUri = uri
                selectedFileName = displayName
                binding.tvFileName.text = displayName
                binding.btnAnalyzeFile.isEnabled = true
            } else {
                Toast.makeText(
                    requireContext(),
                    "Format tidak didukung. Pilih file berakhiran .csv atau .xlsx",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentFileBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        reportRepository = ReportRepository(requireContext())

        MotionUtils.attachSpringPress(binding.btnSelectFile)
        MotionUtils.attachSpringPress(binding.btnAnalyzeFile)
        MotionUtils.attachSpringPress(binding.cardSampleHealthy)
        MotionUtils.attachSpringPress(binding.cardSampleWarning)
        MotionUtils.attachSpringPress(binding.cardSampleCritical)
        MotionUtils.attachSpringPress(binding.btnOpenDashboard)
        MotionUtils.attachSpringPress(binding.btnOpenChatbot)

        bindCurrentReport(reportRepository.getOrSeedDefaultReport())

        binding.btnSelectFile.setOnClickListener {
            openFilePicker()
        }

        binding.btnAnalyzeFile.setOnClickListener {
            processSelectedUri()
        }

        binding.cardSampleHealthy.setOnClickListener {
            processSample(ReportRepository.AVAILABLE_SAMPLES[0])
        }
        binding.cardSampleWarning.setOnClickListener {
            processSample(ReportRepository.AVAILABLE_SAMPLES[1])
        }
        binding.cardSampleCritical.setOnClickListener {
            processSample(ReportRepository.AVAILABLE_SAMPLES[2])
        }

        binding.btnOpenDashboard.setOnClickListener {
            (activity as? MainActivity)?.navigateToTab(MainActivity.TAB_HOME)
        }
        binding.btnOpenChatbot.setOnClickListener {
            (activity as? MainActivity)?.navigateToTab(MainActivity.TAB_CHATBOT)
        }

        MotionUtils.animateStaggeredEntrance(
            listOf(
                binding.cardUpload,
                binding.cardSampleHealthy,
                binding.cardSampleWarning,
                binding.cardSampleCritical,
                binding.cardActiveSummary
            )
        )
    }

    private fun openFilePicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(
                Intent.EXTRA_MIME_TYPES,
                arrayOf(
                    "text/csv",
                    "text/comma-separated-values",
                    "application/csv",
                    "text/plain",
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                )
            )
        }
        selectFileLauncher.launch(intent)
    }

    private fun isSupportedFile(uri: Uri, fileName: String): Boolean {
        val lowerName = fileName.lowercase(Locale.ROOT)
        if (lowerName.endsWith(".csv") || lowerName.endsWith(".xlsx")) return true
        val mime = requireContext().contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
        return mime.contains("csv") || mime.contains("spreadsheetml")
    }

    private fun isXlsxFile(uri: Uri, fileName: String): Boolean {
        val lowerName = fileName.lowercase(Locale.ROOT)
        if (lowerName.endsWith(".xlsx")) return true
        val mime = requireContext().contentResolver.getType(uri).orEmpty().lowercase(Locale.ROOT)
        return mime.contains("spreadsheetml")
    }

    private fun getFileNameFromUri(uri: Uri): String? {
        val cursor = requireContext().contentResolver.query(uri, null, null, null, null)
        cursor?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) return it.getString(idx)
            }
        }
        return uri.lastPathSegment
    }

    private fun processSelectedUri() {
        val uri = selectedFileUri ?: return
        val name = selectedFileName ?: "Laporan UMKM"

        setProcessing(true)
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = requireContext().contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Tidak dapat membuka berkas terpilih.")
                    stream.use { input ->
                        val parsed = if (isXlsxFile(uri, name)) {
                            SpreadsheetParser.parseXlsx(input)
                        } else {
                            SpreadsheetParser.parseCsv(input)
                        }
                        val report = FinancialHealthEngine.analyze(
                            sourceName = name,
                            transactions = parsed.transactions,
                            warnings = parsed.warnings
                        )
                        reportRepository.saveActiveReport(report)
                        report
                    }
                }
            }

            if (_binding == null) return@launch
            setProcessing(false)

            result.onSuccess { report ->
                bindCurrentReport(report)
                Toast.makeText(
                    requireContext(),
                    "Analisis selesai: ${report.transactionCount} transaksi diproses",
                    Toast.LENGTH_SHORT
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    requireContext(),
                    err.localizedMessage ?: "Gagal memproses file laporan",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun processSample(sample: SampleDatasetMeta) {
        setProcessing(true)
        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { reportRepository.analyzeSampleAsset(sample) }
            }

            if (_binding == null) return@launch
            setProcessing(false)

            result.onSuccess { report ->
                selectedFileUri = null
                selectedFileName = null
                binding.tvFileName.text = "Dataset aktif: ${sample.title}"
                binding.btnAnalyzeFile.isEnabled = false
                bindCurrentReport(report)
                Toast.makeText(
                    requireContext(),
                    "Sampel '${sample.title}' berhasil dianalisis",
                    Toast.LENGTH_SHORT
                ).show()
            }.onFailure { err ->
                Toast.makeText(
                    requireContext(),
                    err.localizedMessage ?: "Gagal memuat dataset sampel",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun bindCurrentReport(report: FinancialReport) {
        val ctx = requireContext()
        binding.tvSummarySource.text = report.sourceName
        binding.tvSummaryMeta.text =
            "${report.transactionCount} transaksi  •  Margin ${FormatUtils.formatPercent(report.profitMarginPct)}  •  ${FormatUtils.formatTimestamp(report.analyzedAtEpochMs)}"
        binding.tvSummaryIncome.text = FormatUtils.formatCompactRupiah(report.totalIncome)
        binding.tvSummaryExpense.text = FormatUtils.formatCompactRupiah(report.totalExpense)
        binding.tvSummaryProfit.text = FormatUtils.formatCompactRupiah(report.netProfit)
        binding.tvSummaryStatus.text = "${report.healthStatus.label} (${report.healthScore}/100)"

        val (textColorRes, bgColorRes) = when (report.healthStatus) {
            HealthStatus.HEALTHY -> R.color.status_healthy to R.color.status_healthy_bg
            HealthStatus.WARNING -> R.color.status_warning to R.color.status_warning_bg
            HealthStatus.CRITICAL -> R.color.status_critical to R.color.status_critical_bg
        }
        // Gunakan backgroundTintList agar bentuk kapsul membulat (bg_pill_rounded) tidak berubah jadi kotak!
        binding.tvSummaryStatus.setTextColor(ContextCompat.getColor(ctx, textColorRes))
        binding.tvSummaryStatus.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, bgColorRes))

        val profitColorRes = if (report.netProfit >= 0) R.color.status_healthy else R.color.status_critical
        binding.tvSummaryProfit.setTextColor(ContextCompat.getColor(ctx, profitColorRes))

        if (report.warnings.isNotEmpty()) {
            binding.tvSummaryWarning.visibility = View.VISIBLE
            binding.tvSummaryWarning.text = "Catatan: ${report.warnings.joinToString(" ")}"
        } else {
            binding.tvSummaryWarning.visibility = View.GONE
        }
    }

    private fun setProcessing(loading: Boolean) {
        binding.progressParse.visibility = if (loading) View.VISIBLE else View.GONE
        binding.btnSelectFile.isEnabled = !loading
        binding.btnAnalyzeFile.isEnabled = !loading && selectedFileUri != null
        binding.cardSampleHealthy.isClickable = !loading
        binding.cardSampleWarning.isClickable = !loading
        binding.cardSampleCritical.isClickable = !loading
    }
}