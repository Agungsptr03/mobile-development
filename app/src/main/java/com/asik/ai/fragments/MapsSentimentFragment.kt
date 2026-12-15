package com.asik.ai.fragments

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.transition.TransitionManager
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.asik.ai.MainActivity
import com.asik.ai.R
import com.asik.ai.data.local.PlaceSentimentRepository
import com.asik.ai.data.local.SessionManager
import com.asik.ai.data.model.PlaceCandidate
import com.asik.ai.data.model.PlaceSentimentReport
import com.asik.ai.data.model.RawReviewInput
import com.asik.ai.data.remote.SerpApiReviewsClient
import com.asik.ai.databinding.FragmentMapsSentimentBinding
import com.asik.ai.databinding.ItemAspectSentimentBinding
import com.asik.ai.databinding.ItemReviewCardBinding
import com.asik.ai.domain.engine.PlaceSentimentAnalyzer
import com.asik.ai.domain.parser.SmartReviewParser
import com.asik.ai.ui.components.MotionUtils
import com.asik.ai.util.FormatUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import kotlin.coroutines.resume

class MapsSentimentFragment : Fragment() {

    private var _binding: FragmentMapsSentimentBinding? = null
    private val binding get() = _binding!!

    private lateinit var placeRepository: PlaceSentimentRepository
    private lateinit var sessionManager: SessionManager
    private var isMapExpanded = false
    private var isPasteOpen = false
    private var lastSearchedQuery = "Welasih Kopi"
    private var deepExtractJob: Job? = null
    private var isDeepExtracting = false

    private data class DomPageSnapshot(
        val placeName: String,
        val address: String,
        val rating: Double?,
        val totalReviewsHint: Int?,
        val reviews: List<RawReviewInput>,
        val scrolledContainer: Boolean
    )

    private val csvReviewPickerLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@registerForActivityResult
            importReviewsFromCsvUri(uri)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentMapsSentimentBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onDestroyView() {
        deepExtractJob?.cancel()
        binding.webviewGmaps.stopLoading()
        binding.webviewGmaps.destroy()
        super.onDestroyView()
        _binding = null
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        placeRepository = PlaceSentimentRepository(requireContext())
        sessionManager = SessionManager(requireContext())

        setupGoogleMapsWebView()
        setupInteractions()

        placeRepository.getLatestPlaceReport()?.let { saved ->
            renderPlaceReport(saved, animate = false)
        }

        loadGoogleMapsSearch(lastSearchedQuery)

        MotionUtils.animateStaggeredEntrance(
            listOf(binding.containerWebviewFrame, binding.sectionExtractorControls)
        )
    }

    @SuppressLint("SetJavaScriptEnabled", "ClickableViewAccessibility")
    private fun setupGoogleMapsWebView() {
        val wv = binding.webviewGmaps
        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(wv, true)

        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            userAgentString = DESKTOP_CHROME_UA
        }

        wv.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE -> {
                    v.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.parent.requestDisallowInterceptTouchEvent(false)
                }
            }
            false
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (_binding == null) return
                if (newProgress in 1..99) {
                    binding.progressWebview.visibility = View.VISIBLE
                    binding.progressWebview.progress = newProgress
                } else {
                    binding.progressWebview.visibility = View.GONE
                }
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val url = request?.url?.toString().orEmpty()
                if (url.startsWith("intent://") || url.startsWith("market://") || url.startsWith("geo:")) {
                    return true
                }
                // Cegah redirect ke halaman login Google di dalam WebView yang selalu diblokir Google
                if (url.contains("accounts.google.com")) {
                    showFeedback("Google memblokir login akun di dalam WebView. Gunakan tombol 'Buka App Maps' atau 'Tarik Banyak (SerpApi)' untuk menarik seluruh ulasan.")
                    return true
                }
                return false
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (_binding == null) return
                val rawTitle = view?.title?.replace("- Google Maps", "")?.trim().orEmpty()
                binding.tvWebviewStatus.text = if (rawTitle.isNotBlank() && !rawTitle.equals("Google Maps", true)) {
                    "Maps Live: $rawTitle"
                } else {
                    "Google Maps Live aktif"
                }
            }
        }
    }

    private fun setupInteractions() {
        MotionUtils.attachSpringPress(binding.btnSearchMaps)
        MotionUtils.attachSpringPress(binding.btnExtractLiveReviews)
        MotionUtils.attachSpringPress(binding.btnOpenReviewsTab)
        MotionUtils.attachSpringPress(binding.btnFetchSerpapi)
        MotionUtils.attachSpringPress(binding.btnAnalyzePasted)
        MotionUtils.attachSpringPress(binding.btnImportCsvReviews)
        MotionUtils.attachSpringPress(binding.btnDiscussMapsAi)

        binding.btnSearchMaps.setOnClickListener {
            val q = binding.edtSearchPlace.text?.toString()?.trim().orEmpty()
            if (q.isEmpty()) {
                Toast.makeText(requireContext(), "Ketik nama tempat usaha di Google Maps", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            loadGoogleMapsSearch(q)
        }

        binding.edtSearchPlace.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                binding.btnSearchMaps.performClick()
                true
            } else {
                false
            }
        }

        binding.chipGmaps1.setOnClickListener {
            binding.edtSearchPlace.setText("Welasih Kopi")
            loadGoogleMapsSearch("Welasih Kopi")
        }
        binding.chipGmaps2.setOnClickListener {
            binding.edtSearchPlace.setText("Kopi Tuku Surabaya")
            loadGoogleMapsSearch("Kopi Tuku Surabaya")
        }
        binding.chipGmaps3.setOnClickListener {
            binding.edtSearchPlace.setText("Mie Gacoan Surabaya")
            loadGoogleMapsSearch("Mie Gacoan Surabaya")
        }

        binding.btnOpenExternalMaps.setOnClickListener {
            openInExternalGoogleMapsApp()
        }

        binding.btnToggleMapHeight.setOnClickListener {
            isMapExpanded = !isMapExpanded
            val targetDp = if (isMapExpanded) 520 else 360
            val px = (targetDp * resources.displayMetrics.density).toInt()
            TransitionManager.beginDelayedTransition(binding.containerWebviewFrame)
            binding.webviewGmaps.layoutParams = binding.webviewGmaps.layoutParams.apply { height = px }
            binding.btnToggleMapHeight.text = if (isMapExpanded) "Perkecil" else "Perbesar"
        }

        binding.btnOpenReviewsTab.setOnClickListener {
            autoOpenReviewsTabInWebView()
        }

        binding.btnExtractLiveReviews.setOnClickListener {
            if (isDeepExtracting) {
                isDeepExtracting = false
            } else {
                startDeepLiveReviewExtraction()
            }
        }

        binding.btnFetchSerpapi.setOnClickListener {
            fetchMultiPageViaSerpApi()
        }

        binding.headerTogglePaste.setOnClickListener {
            isPasteOpen = !isPasteOpen
            TransitionManager.beginDelayedTransition(binding.sectionManualPaste)
            binding.bodyManualPaste.visibility = if (isPasteOpen) View.VISIBLE else View.GONE
            binding.ivPasteChevron.animate().rotation(if (isPasteOpen) 180f else 0f).setDuration(220L).start()
        }

        binding.btnAnalyzePasted.setOnClickListener {
            val raw = binding.edtPasteReviews.text?.toString().orEmpty()
            val parsed = SmartReviewParser.parseRawPastedText(raw)
            if (parsed.isEmpty()) {
                Toast.makeText(
                    requireContext(),
                    "Tempel minimal 1 komentar ulasan Google Maps terlebih dahulu",
                    Toast.LENGTH_SHORT
                ).show()
                return@setOnClickListener
            }
            val currentName = binding.edtSearchPlace.text?.toString()?.trim().orEmpty().ifBlank { lastSearchedQuery }
            val place = PlaceCandidate(
                name = currentName,
                address = "Google Maps (Smart Paste)",
                sourceLabel = "Impor Massal"
            )
            val report = PlaceSentimentAnalyzer.analyzeStructuredReviews(
                place = place,
                rawReviews = parsed,
                sourceMode = "Smart Paste Google Maps (${parsed.size} ulasan bersih)"
            )
            placeRepository.saveLatestPlaceReport(report)
            renderPlaceReport(report, animate = true)
            scrollToResults()
            Toast.makeText(
                requireContext(),
                "${parsed.size} ulasan berhasil dibersihkan dan dianalisis",
                Toast.LENGTH_SHORT
            ).show()
        }

        binding.btnImportCsvReviews.setOnClickListener {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
                putExtra(
                    Intent.EXTRA_MIME_TYPES,
                    arrayOf("text/csv", "text/comma-separated-values", "application/csv", "text/plain")
                )
            }
            csvReviewPickerLauncher.launch(intent)
        }

        binding.btnDiscussMapsAi.setOnClickListener {
            (activity as? MainActivity)?.navigateToTab(MainActivity.TAB_CHATBOT)
        }
    }

    private fun openInExternalGoogleMapsApp() {
        val query = binding.edtSearchPlace.text?.toString()?.trim().orEmpty().ifBlank { lastSearchedQuery }
        val encoded = Uri.encode(query)
        val uri = Uri.parse("https://www.google.com/maps/search/?api=1&query=$encoded")
        runCatching {
            startActivity(Intent(Intent.ACTION_VIEW, uri))
        }.onFailure {
            Toast.makeText(requireContext(), "Aplikasi Google Maps / Browser tidak ditemukan", Toast.LENGTH_SHORT).show()
        }
    }

    private fun importReviewsFromCsvUri(uri: Uri) {
        viewLifecycleOwner.lifecycleScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = requireContext().contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("Tidak dapat membuka file CSV ulasan.")
                    stream.use { SmartReviewParser.parseReviewsCsv(it) }
                }
            }
            if (_binding == null) return@launch
            res.onSuccess { reviews ->
                val currentName = binding.edtSearchPlace.text?.toString()?.trim().orEmpty().ifBlank { lastSearchedQuery }
                val place = PlaceCandidate(
                    name = currentName,
                    address = "Impor File CSV Ulasan",
                    sourceLabel = "CSV Ulasan"
                )
                val report = PlaceSentimentAnalyzer.analyzeStructuredReviews(
                    place = place,
                    rawReviews = reviews,
                    sourceMode = "Impor CSV Ulasan (${reviews.size} ulasan)"
                )
                placeRepository.saveLatestPlaceReport(report)
                renderPlaceReport(report, animate = true)
                scrollToResults()
                Toast.makeText(requireContext(), "${reviews.size} ulasan CSV berhasil dianalisis", Toast.LENGTH_SHORT).show()
            }.onFailure { err ->
                Toast.makeText(
                    requireContext(),
                    err.localizedMessage ?: "Gagal membaca file CSV ulasan",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun loadGoogleMapsSearch(query: String) {
        deepExtractJob?.cancel()
        isDeepExtracting = false
        updateExtractButtonState(false)
        lastSearchedQuery = query
        binding.tvExtractFeedback.visibility = View.GONE
        binding.tvWebviewStatus.text = "Mencari \"$query\" di Google Maps..."
        val encoded = Uri.encode(query)
        val url = "https://www.google.com/maps/search/$encoded/?hl=id"
        binding.webviewGmaps.loadUrl(url)
    }

    private fun autoOpenReviewsTabInWebView() {
        val js = """
            (function() {
                var tabs = document.querySelectorAll('button[role="tab"]');
                for (var i = 0; i < tabs.length; i++) {
                    var txt = (tabs[i].innerText || tabs[i].getAttribute('aria-label') || '').toLowerCase();
                    if (txt.indexOf('ulasan') !== -1 || txt.indexOf('review') !== -1) {
                        tabs[i].click();
                        return 'OPENED_TAB';
                    }
                }
                var firstPlace = document.querySelector('a.hfpxzc');
                if (firstPlace) {
                    firstPlace.click();
                    return 'OPENED_FIRST_RESULT';
                }
                return 'NOT_FOUND';
            })();
        """.trimIndent()

        binding.webviewGmaps.evaluateJavascript(js) { raw ->
            if (_binding == null) return@evaluateJavascript
            val res = raw?.replace("\"", "").orEmpty()
            when (res) {
                "OPENED_TAB" -> showFeedback("Tab Ulasan dibuka. Ketuk 'Ekstrak & Analisis Ulasan Live' untuk memindai komentar.")
                "OPENED_FIRST_RESULT" -> showFeedback("Membuka lokasi pertama dari peta. Ketuk 'Auto Buka Ulasan' sekali lagi setelah panel detail tampil.")
                else -> showFeedback("Ketuk langsung nama tempat lalu tab 'Ulasan' pada tampilan Google Maps di atas.")
            }
        }
    }

    private fun startDeepLiveReviewExtraction() {
        deepExtractJob?.cancel()
        isDeepExtracting = true
        updateExtractButtonState(true)

        deepExtractJob = viewLifecycleOwner.lifecycleScope.launch {
            val collected = LinkedHashMap<String, RawReviewInput>()
            var resolvedPlaceName = lastSearchedQuery
            var resolvedAddress = "Google Maps Live"
            var resolvedRating: Double? = null
            var totalReviewsHint: Int? = null
            var stagnantPasses = 0
            val maxPasses = 6

            for (pass in 1..maxPasses) {
                if (!isActive || _binding == null || !isDeepExtracting) break

                showFeedback("Memindai ulasan Google Maps (putaran $pass/$maxPasses) • ${collected.size} ulasan asli terkumpul...")
                val snap = evaluateDomSnapshotAndScroll()

                if (snap != null) {
                    if (snap.placeName.isNotBlank()) resolvedPlaceName = snap.placeName
                    if (snap.address.isNotBlank()) resolvedAddress = snap.address
                    if (snap.rating != null) resolvedRating = snap.rating
                    if (snap.totalReviewsHint != null) totalReviewsHint = snap.totalReviewsHint

                    val before = collected.size
                    for (rev in snap.reviews) {
                        val key = "${rev.author.lowercase(Locale.ROOT)}|${rev.text.take(60).lowercase(Locale.ROOT)}"
                        val existing = collected[key]
                        if (existing == null || rev.text.length > existing.text.length) {
                            collected[key] = rev
                        }
                    }

                    if (collected.size == before) stagnantPasses++ else stagnantPasses = 0
                    if (stagnantPasses >= 2 && collected.isNotEmpty()) break
                    if (!snap.scrolledContainer && collected.isEmpty() && pass >= 2) break
                } else {
                    break
                }

                delay(650L)
            }

            if (_binding == null) return@launch
            isDeepExtracting = false
            updateExtractButtonState(false)

            val allReviews = collected.values.toList()
            if (allReviews.isEmpty()) {
                showFeedback(
                    "Belum ada ulasan di layar peta. Ketuk nama lokasi -> buka tab 'Ulasan' (atau klik 'Auto Buka Ulasan'), lalu tekan Ekstrak kembali."
                )
                return@launch
            }

            val place = PlaceCandidate(
                name = resolvedPlaceName,
                address = resolvedAddress,
                sourceLabel = "Google Maps Live"
            )
            val report = withContext(Dispatchers.IO) {
                val computed = PlaceSentimentAnalyzer.analyzeStructuredReviews(
                    place = place,
                    rawReviews = allReviews,
                    sourceMode = "Google Maps Live (${allReviews.size} ulasan asli)",
                    actualRating = resolvedRating
                )
                placeRepository.saveLatestPlaceReport(computed)
                computed
            }

            if (_binding == null) return@launch
            renderPlaceReport(report, animate = true)
            scrollToResults()

            if (totalReviewsHint != null && totalReviewsHint > allReviews.size + 5 && allReviews.size <= 15) {
                showFeedback(
                    "Berhasil menganalisis ${allReviews.size} dari ~$totalReviewsHint ulasan (batas tampilan tamu Google Maps Web). Untuk menarik hingga 60+ ulasan, masukkan SerpApi Key gratis di tab Profil atau tempel ulasan dari App Maps di bagian Impor Massal."
                )
            } else {
                binding.tvExtractFeedback.visibility = View.GONE
            }

            Toast.makeText(
                requireContext(),
                "${allReviews.size} ulasan asli dari Google Maps berhasil dianalisis",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private suspend fun evaluateDomSnapshotAndScroll(): DomPageSnapshot? = suspendCancellableCoroutine { cont ->
        val jsDeepCollector = """
            (function() {
                var moreBtns = document.querySelectorAll('button.w8nwRe, button[aria-label*="Lainnya"], button[aria-label*="More"]');
                for (var m = 0; m < moreBtns.length; m++) {
                    try { moreBtns[m].click(); } catch (e) {}
                }

                var titleEl = document.querySelector('h1.DUwDvf') || document.querySelector('h1');
                var placeName = titleEl ? titleEl.innerText.trim() : document.title.replace(/\s*-\s*Google Maps.*/i, '').trim();

                var addrEl = document.querySelector('button[data-item-id="address"]') ||
                             document.querySelector('[aria-label^="Alamat:"]') ||
                             document.querySelector('[aria-label^="Address:"]');
                var address = addrEl ? (addrEl.innerText || addrEl.getAttribute('aria-label') || '').replace(/^(Alamat|Address):\s*/i, '').trim() : 'Google Maps Live';

                var ratingVal = null;
                var ratingEl = document.querySelector('div.F7nice span[aria-hidden="true"]') ||
                               document.querySelector('span.ceNzKf');
                if (ratingEl) {
                    var rTxt = (ratingEl.innerText || ratingEl.getAttribute('aria-label') || '').replace(',', '.');
                    var rMatch = rTxt.match(/([0-5]\.[0-9])/);
                    if (rMatch) ratingVal = parseFloat(rMatch[1]);
                }

                var totalHint = null;
                var countEl = document.querySelector('div.jANrlb div.fontBodySmall') || document.querySelector('div.F7nice');
                if (countEl) {
                    var cTxt = (countEl.innerText || '').replace(/\./g, '').replace(/,/g, '');
                    var cMatch = cTxt.match(/(\d+)\s*(ulasan|review)/i) || cTxt.match(/\((\d+)\)/);
                    if (cMatch) totalHint = parseInt(cMatch[1], 10);
                }

                var reviews = [];
                var seen = {};

                var cards = document.querySelectorAll('div.jftiEf, div[data-review-id]');
                for (var i = 0; i < cards.length; i++) {
                    var c = cards[i];
                    var txtEl = c.querySelector('span.wiI7pd') || c.querySelector('div.MyEned span');
                    var text = txtEl ? txtEl.innerText.trim() : '';
                    if (text.length < 3 || seen[text]) continue;
                    seen[text] = true;

                    var authorEl = c.querySelector('div.d4r55') || c.querySelector('button.al6Kxe div');
                    var author = authorEl ? authorEl.innerText.trim() : 'Pengulas Google';

                    var starEl = c.querySelector('span.kvMYJc');
                    var starRating = null;
                    if (starEl) {
                        var sLbl = starEl.getAttribute('aria-label') || '';
                        var sMatch = sLbl.match(/([1-5])/);
                        if (sMatch) starRating = parseFloat(sMatch[1]);
                    }
                    reviews.push({ author: author, text: text, starRating: starRating });
                }

                if (reviews.length === 0) {
                    var spans = document.querySelectorAll('span.wiI7pd');
                    for (var j = 0; j < spans.length; j++) {
                        var t = spans[j].innerText.trim();
                        if (t.length >= 3 && !seen[t]) {
                            seen[t] = true;
                            reviews.push({ author: 'Pengulas Google', text: t, starRating: null });
                        }
                    }
                }

                var scrolled = false;
                var scrollables = document.querySelectorAll('div.m6QErb.DxyBCb, div.m6QErb');
                for (var s = 0; s < scrollables.length; s++) {
                    var el = scrollables[s];
                    if (el.scrollHeight > el.clientHeight + 40) {
                        var prevTop = el.scrollTop;
                        el.scrollTop = el.scrollHeight;
                        if (el.scrollTop > prevTop) scrolled = true;
                    }
                }

                return JSON.stringify({
                    placeName: placeName,
                    address: address,
                    rating: ratingVal,
                    totalReviewsHint: totalHint,
                    reviews: reviews,
                    scrolledContainer: scrolled
                });
            })();
        """.trimIndent()

        if (_binding == null) {
            if (cont.isActive) cont.resume(null)
            return@suspendCancellableCoroutine
        }

        binding.webviewGmaps.evaluateJavascript(jsDeepCollector) { rawJson ->
            val snapshot = runCatching {
                val decoded = decodeEvaluateJavascriptString(rawJson)
                val obj = JSONObject(decoded)
                val arr = obj.optJSONArray("reviews")
                val list = mutableListOf<RawReviewInput>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = arr.optJSONObject(i) ?: continue
                        val text = item.optString("text", "").trim()
                        if (text.isBlank()) continue
                        val author = item.optString("author", "Pengulas Google").trim()
                        val stars = if (item.isNull("starRating")) null else item.optDouble("starRating")
                        list.add(RawReviewInput(author = author, text = text, starRating = stars))
                    }
                }
                DomPageSnapshot(
                    placeName = obj.optString("placeName", ""),
                    address = obj.optString("address", ""),
                    rating = if (obj.isNull("rating")) null else obj.optDouble("rating"),
                    totalReviewsHint = if (obj.isNull("totalReviewsHint")) null else obj.optInt("totalReviewsHint"),
                    reviews = list,
                    scrolledContainer = obj.optBoolean("scrolledContainer", false)
                )
            }.getOrNull()

            if (cont.isActive) cont.resume(snapshot)
        }
    }

    private fun fetchMultiPageViaSerpApi() {
        val apiKey = sessionManager.getSerpApiKey()
        if (apiKey.isEmpty()) {
            showFeedback("Untuk menarik puluhan ulasan (hingga 60+ komentar) tanpa batas tamu, daftar gratis di serpapi.com lalu simpan API Key-nya di tab Profil.")
            return
        }

        val query = binding.edtSearchPlace.text?.toString()?.trim().orEmpty().ifBlank { lastSearchedQuery }
        binding.btnFetchSerpapi.isEnabled = false
        showFeedback("Menghubungi SerpApi untuk mencari '$query' & menarik ulasan multi-halaman...")

        viewLifecycleOwner.lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    SerpApiReviewsClient.fetchAllReviews(
                        apiKey = apiKey,
                        query = query,
                        maxPages = 6
                    ) { page, count ->
                        activity?.runOnUiThread {
                            if (_binding != null) {
                                showFeedback("SerpApi menarik halaman $page/6 • $count ulasan asli terkumpul...")
                            }
                        }
                    }
                }
            }

            if (_binding == null) return@launch
            binding.btnFetchSerpapi.isEnabled = true

            result.onSuccess { fetched ->
                if (fetched.reviews.isEmpty()) {
                    showFeedback("Lokasi '${fetched.place.name}' ditemukan, namun belum memiliki komentar ulasan tertulis.")
                } else {
                    binding.tvExtractFeedback.visibility = View.GONE
                    val totalInfo = fetched.totalReviewsCount?.let { " dari $it total" }.orEmpty()
                    val report = PlaceSentimentAnalyzer.analyzeStructuredReviews(
                        place = fetched.place,
                        rawReviews = fetched.reviews,
                        sourceMode = "SerpApi Multi-Page (${fetched.reviews.size}$totalInfo ulasan)",
                        actualRating = fetched.actualRating
                    )
                    placeRepository.saveLatestPlaceReport(report)
                    renderPlaceReport(report, animate = true)
                    scrollToResults()
                    Toast.makeText(
                        requireContext(),
                        "SerpApi berhasil menganalisis ${fetched.reviews.size} ulasan asli",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }.onFailure { err ->
                showFeedback(err.localizedMessage ?: "Gagal menghubungi SerpApi.")
            }
        }
    }

    private fun updateExtractButtonState(extracting: Boolean) {
        val ctx = context ?: return
        if (extracting) {
            binding.btnExtractLiveReviews.text = "Selesai Pindai & Analisis Sekarang"
            binding.btnExtractLiveReviews.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.status_warning_bg))
            binding.btnExtractLiveReviews.setTextColor(ContextCompat.getColor(ctx, R.color.status_warning))
        } else {
            binding.btnExtractLiveReviews.text = "Ekstrak & Analisis Ulasan Live dari Peta"
            binding.btnExtractLiveReviews.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(ctx, R.color.brand_mint_glow))
            binding.btnExtractLiveReviews.setTextColor(ContextCompat.getColor(ctx, R.color.obsidian_ink))
        }
    }

    private fun decodeEvaluateJavascriptString(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return "{}"
        return if (raw.startsWith("\"") && raw.endsWith("\"")) {
            JSONObject("{\"v\":$raw}").getString("v")
        } else {
            raw
        }
    }

    private fun showFeedback(message: String) {
        binding.tvExtractFeedback.text = message
        MotionUtils.animatePopIn(binding.tvExtractFeedback)
    }

    private fun scrollToResults() {
        binding.scrollMapsRoot.post {
            if (_binding != null) {
                binding.scrollMapsRoot.smoothScrollTo(0, binding.sectionPlaceResult.top)
            }
        }
    }

    private fun renderPlaceReport(report: PlaceSentimentReport, animate: Boolean) {
        val ctx = requireContext()
        binding.sectionPlaceResult.visibility = View.VISIBLE

        binding.tvResultPlaceName.text = report.placeName
        binding.tvResultMeta.text = "${report.totalReviews} ulasan asli  •  ${report.sourceMode}"
        binding.tvResultRatingBadge.text = String.format(Locale("id", "ID"), "%.1f / 5", report.estimatedRating)

        val (ratingFg, ratingBg) = when {
            report.estimatedRating >= 4.0 -> R.color.status_healthy to R.color.status_healthy_bg
            report.estimatedRating >= 3.0 -> R.color.status_warning to R.color.status_warning_bg
            else -> R.color.status_critical to R.color.status_critical_bg
        }
        binding.tvResultRatingBadge.setTextColor(ContextCompat.getColor(ctx, ratingFg))
        binding.tvResultRatingBadge.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, ratingBg))

        setWeight(binding.barMapPos, report.positiveCount.toFloat())
        setWeight(binding.barMapNeu, report.neutralCount.toFloat())
        setWeight(binding.barMapNeg, report.negativeCount.toFloat())

        binding.tvMapPos.text = "Positif: ${FormatUtils.formatPercent(report.positivePct)}"
        binding.tvMapNeu.text = "Netral: ${FormatUtils.formatPercent(report.neutralPct)}"
        binding.tvMapNeg.text = "Negatif: ${FormatUtils.formatPercent(report.negativePct)}"
        binding.tvMapInsight.text = report.insightSummary

        binding.containerAspects.removeAllViews()
        val inflater = LayoutInflater.from(ctx)
        report.aspectBreakdowns.forEachIndexed { idx, aspect ->
            val row = ItemAspectSentimentBinding.inflate(inflater, binding.containerAspects, false)
            row.tvAspectName.text = "${aspect.aspectName} (${aspect.mentionCount}x)"
            if (aspect.mentionCount == 0) {
                row.tvAspectScore.text = "Belum disebut"
                row.tvAspectScore.setTextColor(ContextCompat.getColor(ctx, R.color.text_muted))
                row.progressAspect.progress = 0
            } else {
                val posPct = aspect.positivePct.toInt().coerceIn(5, 100)
                row.tvAspectScore.text = "Positif ${FormatUtils.formatPercent(aspect.positivePct)}"
                val colorRes = when {
                    aspect.positivePct >= 60.0 -> R.color.status_healthy
                    aspect.positivePct >= 35.0 -> R.color.status_warning
                    else -> R.color.status_critical
                }
                val color = ContextCompat.getColor(ctx, colorRes)
                row.tvAspectScore.setTextColor(color)
                row.progressAspect.progressTintList = ColorStateList.valueOf(color)
                MotionUtils.animateProgress(row.progressAspect, posPct, delayMs = idx * 70L)
            }
            binding.containerAspects.addView(row.root)
        }

        binding.containerReviews.removeAllViews()
        val shownReviews = report.reviews.take(30)
        shownReviews.forEachIndexed { idx, rev ->
            val row = ItemReviewCardBinding.inflate(inflater, binding.containerReviews, false)
            val starSuffix = rev.starRating?.let { "  •  ${it.toInt()}/5" }.orEmpty()
            row.tvReviewAuthor.text = "${rev.author}$starSuffix"
            row.tvReviewText.text = "\"${rev.text}\""
            row.tvReviewAspects.text = "Aspek terdeteksi: ${rev.detectedAspects.joinToString(", ")}"
            row.tvReviewBadge.text = rev.sentimentLabel

            val (fg, bg) = when (rev.sentimentLabel) {
                "Positif" -> R.color.status_healthy to R.color.status_healthy_bg
                "Negatif" -> R.color.status_critical to R.color.status_critical_bg
                else -> R.color.text_secondary to R.color.surface_subtle
            }
            row.tvReviewBadge.setTextColor(ContextCompat.getColor(ctx, fg))
            row.tvReviewBadge.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(ctx, bg))
            row.dividerReview.visibility = if (idx == shownReviews.lastIndex) View.GONE else View.VISIBLE

            binding.containerReviews.addView(row.root)
        }

        if (animate) {
            MotionUtils.animateStaggeredEntrance(listOf(binding.sectionPlaceResult), baseDelayMs = 20L)
        }
    }

    private fun setWeight(view: View, weight: Float) {
        val params = view.layoutParams as LinearLayout.LayoutParams
        params.weight = weight
        view.layoutParams = params
        view.visibility = if (weight > 0f) View.VISIBLE else View.GONE
    }

    companion object {
        private const val DESKTOP_CHROME_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
    }
}