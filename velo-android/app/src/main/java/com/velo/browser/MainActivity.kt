package com.velo.browser

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.*
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.*
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var storage: Storage
    private lateinit var theme: VeloTheme
    private val tabs = mutableListOf<TabItem>()
    private var activeTab: TabItem? = null
    private val io = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    // Layout views
    private lateinit var rootLayout: LinearLayout
    private lateinit var viewport: FrameLayout
    private lateinit var ntpScroll: ScrollView
    private lateinit var ntpClock: TextView
    private lateinit var ntpDate: TextView
    private lateinit var ntpSearchInput: EditText
    private lateinit var ntpSugList: LinearLayout
    private lateinit var favGrid: LinearLayout
    private lateinit var ntpStats: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var storeBanner: LinearLayout
    private lateinit var storeBannerText: TextView
    private lateinit var storeInstallBtn: Button
    private lateinit var bottomBar: LinearLayout
    private lateinit var addressInput: EditText
    private lateinit var shieldBtn: TextView
    private lateinit var tabCountBtn: TextView
    private lateinit var backBtn: TextView
    private lateinit var customViewContainer: FrameLayout
    private var customView: View? = null
    private var customViewCallback: WebChromeClient.CustomViewCallback? = null

    private var detectedScriptUrl: String? = null
    private var cachedScripts: List<Userscript> = emptyList()
    private var suggestRunnable: Runnable? = null

    private val isAr get() = storage.language != "en"
    private fun t(ar: String, en: String) = if (isAr) ar else en

    private val sleepTicker = object : Runnable {
        override fun run() {
            if (storage.autoSleepTabs) sleepIdleTabs(false)
            ui.postDelayed(this, 60_000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        storage = Storage(this)
        theme = ThemeManager.byId(storage.themeId)
        cachedScripts = storage.getUserscripts()

        buildShellUI()
        applyTheme()

        val initialUrl = intent?.dataString
        if (!initialUrl.isNullOrBlank()) {
            createTab(initialUrl, true)
        } else {
            createTab("velo://newtab", true)
        }

        if (!storage.hasCompletedOnboarding) {
            showOnboardingWizard(1)
        }
        ui.postDelayed(sleepTicker, 60_000)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val u = intent.dataString
        if (!u.isNullOrBlank()) createTab(u, true)
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun roundedBg(color: Int, radiusDp: Int, strokeColor: Int = Color.TRANSPARENT, strokePx: Int = 0): GradientDrawable {
        return GradientDrawable().apply {
            setColor(color)
            cornerRadius = dp(radiusDp).toFloat()
            if (strokePx > 0) setStroke(strokePx, strokeColor)
        }
    }

    private fun buildShellUI() {
        rootLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }

        // Thin Progress bar
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2))
        }
        rootLayout.addView(progressBar)

        // GreasyFork / .user.js 1-click Install Banner
        storeBanner = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12), dp(8), dp(10), dp(8))
            visibility = View.GONE
        }
        storeBannerText = TextView(this).apply {
            textSize = 12.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        storeInstallBtn = Button(this).apply {
            text = t("تثبيت", "Install")
            textSize = 12f
            isAllCaps = false
            setTextColor(Color.WHITE)
            setPadding(dp(14), dp(4), dp(14), dp(4))
            setOnClickListener { detectedScriptUrl?.let { installUserscriptFromUrl(it) } }
        }
        storeBanner.addView(storeBannerText)
        storeBanner.addView(storeInstallBtn)
        rootLayout.addView(storeBanner)

        // Viewport (active WebView OR native NTP)
        viewport = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        }
        buildNtpView()
        viewport.addView(ntpScroll)
        rootLayout.addView(viewport)

        // Fullscreen video container
        customViewContainer = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
            visibility = View.GONE
        }

        // Ergonomic Bottom Toolbar
        bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(6))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56))
        }

        backBtn = makeBarIcon("‹") { activeTab?.webView?.let { if (it.canGoBack()) it.goBack() } }
        shieldBtn = makeBarIcon("S", widthDp = 36) { showShieldDialog() }

        addressInput = EditText(this).apply {
            hint = t("ابحث أو اكتب رابط...", "Search or URL...")
            textSize = 13.5f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_GO
            setPadding(dp(12), dp(8), dp(12), dp(8))
            layoutParams = LinearLayout.LayoutParams(0, dp(38), 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            setOnEditorActionListener { _, actionId, _ ->
                if (actionId == EditorInfo.IME_ACTION_GO) {
                    val q = text.toString().trim()
                    if (q.isNotEmpty()) { hideKeyboard(); navigateActive(q) }
                    true
                } else false
            }
            setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) selectAll()
            }
        }

        tabCountBtn = TextView(this).apply {
            text = "1"
            textSize = 12f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(30), dp(30)).apply { setMargins(dp(4), 0, dp(2), 0) }
            setOnClickListener { showTabsSheet() }
        }

        val menuBtn = makeBarIcon("⋮") { showMainMenu() }

        bottomBar.addView(backBtn)
        bottomBar.addView(shieldBtn)
        bottomBar.addView(addressInput)
        bottomBar.addView(tabCountBtn)
        bottomBar.addView(menuBtn)
        rootLayout.addView(bottomBar)

        val container = FrameLayout(this)
        container.addView(rootLayout)
        container.addView(customViewContainer)
        setContentView(container)
    }

    private fun makeBarIcon(label: String, widthDp: Int = 34, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            textSize = if (label.length == 1 && label[0] in listOf('‹', '⋮')) 22f else 13f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(widthDp), dp(38))
            setOnClickListener { onClick() }
        }
    }

    private fun buildNtpView() {
        ntpScroll = ScrollView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        val inner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(52), dp(20), dp(28))
        }

        ntpClock = TextView(this).apply {
            textSize = 48f
            typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        ntpDate = TextView(this).apply {
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(24))
        }

        ntpSearchInput = EditText(this).apply {
            hint = t("ابحث أو اكتب رابط موقع...", "Search or type a URL...")
            textSize = 15f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(16), dp(12), dp(16), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48))
            setOnEditorActionListener { _, _, _ ->
                val q = text.toString().trim()
                if (q.isNotEmpty()) { text.clear(); ntpSugList.removeAllViews(); hideKeyboard(); navigateActive(q) }
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val q = s?.toString()?.trim() ?: ""
                    suggestRunnable?.let { ui.removeCallbacks(it) }
                    if (q.isEmpty()) { ntpSugList.removeAllViews(); return }
                    suggestRunnable = Runnable { fetchSuggestions(q) }
                    ui.postDelayed(suggestRunnable!!, 200)
                }
            })
        }

        ntpSugList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        val favHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(4), dp(26), dp(4), dp(10))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        val favTitle = TextView(this).apply {
            text = t("المواقع المفضلة", "Favorites")
            textSize = 13f
            typeface = Typeface.DEFAULT_BOLD
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            tag = "fav_title"
        }
        val addFavBtn = TextView(this).apply {
            text = t("+ إضافة", "+ Add")
            textSize = 12.5f
            setPadding(dp(12), dp(6), dp(12), dp(6))
            setOnClickListener { showAddBookmarkDialog() }
            tag = "fav_add"
        }
        favHeader.addView(favTitle)
        favHeader.addView(addFavBtn)

        favGrid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }

        ntpStats = TextView(this).apply {
            textSize = 12f
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(8), dp(14), dp(8))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(24)
            }
        }

        inner.addView(ntpClock)
        inner.addView(ntpDate)
        inner.addView(ntpSearchInput)
        inner.addView(ntpSugList)
        inner.addView(favHeader)
        inner.addView(favGrid)
        inner.addView(ntpStats)
        ntpScroll.addView(inner)
    }

    private fun applyTheme() {
        theme = ThemeManager.byId(storage.themeId)
        window.statusBarColor = theme.bgAlt
        window.navigationBarColor = theme.bgAlt
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            var flags = window.decorView.systemUiVisibility
            flags = if (theme.isLight) flags or View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            else flags and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR.inv()
            window.decorView.systemUiVisibility = flags
        }

        rootLayout.setBackgroundColor(theme.bg)
        rootLayout.layoutDirection = if (isAr) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
        bottomBar.setBackgroundColor(theme.bgAlt)
        storeBanner.setBackgroundColor(theme.surface)
        storeBannerText.setTextColor(theme.text)
        storeInstallBtn.background = roundedBg(theme.accent, 6)
        addressInput.background = roundedBg(theme.surface, 18, theme.border, 1)
        addressInput.setTextColor(theme.text)
        addressInput.setHintTextColor(theme.textMuted)
        addressInput.hint = t("ابحث أو اكتب رابط...", "Search or URL...")

        backBtn.setTextColor(theme.text)
        shieldBtn.setTextColor(if (storage.adBlockEnabled) theme.success else theme.textMuted)
        tabCountBtn.background = roundedBg(Color.TRANSPARENT, 6, theme.textMuted, dp(1))
        tabCountBtn.setTextColor(theme.text)

        ntpClock.setTextColor(theme.text)
        ntpDate.setTextColor(theme.textMuted)
        ntpSearchInput.background = roundedBg(theme.surface, 10, theme.border, 1)
        ntpSearchInput.setTextColor(theme.text)
        ntpSearchInput.setHintTextColor(theme.textMuted)
        ntpSearchInput.hint = t("ابحث أو اكتب رابط موقع...", "Search or type a URL...")
        ntpStats.background = roundedBg(theme.bgAlt, 8, theme.border, 1)
        ntpStats.setTextColor(theme.textMuted)
        rootLayout.findViewWithTag<TextView>("fav_title")?.apply {
            text = t("المواقع المفضلة", "Favorites")
            setTextColor(theme.textMuted)
        }
        rootLayout.findViewWithTag<TextView>("fav_add")?.apply {
            text = t("+ إضافة", "+ Add")
            setTextColor(theme.text)
            background = roundedBg(theme.surface, 6, theme.border, 1)
        }

        updateClockAndStats()
        renderFavorites()
    }

    private fun updateClockAndStats() {
        val now = Date()
        val loc = if (isAr) Locale("ar", "EG") else Locale.US
        ntpClock.text = SimpleDateFormat("HH:mm", loc).format(now)
        ntpDate.text = SimpleDateFormat(if (isAr) "EEEE، d MMMM yyyy" else "EEEE, MMMM d, yyyy", loc).format(now)
        ntpStats.text = "${storage.totalAdsBlocked} ${t("إعلان محظور", "ads blocked")}  •  ${cachedScripts.size} ${t("إضافة", "scripts")}  •  ${storage.searchEngine}"
        tabCountBtn.text = tabs.size.toString()
        shieldBtn.text = (activeTab?.blockedCount ?: 0).toString()
    }

    private fun renderFavorites() {
        favGrid.removeAllViews()
        val bms = storage.getBookmarks()
        if (bms.isEmpty()) {
            val empty = TextView(this).apply {
                text = t("اضغط + إضافة لإضافة مواقعك المفضلة", "Tap + Add to save your favorite sites")
                textSize = 12.5f
                setTextColor(theme.textMuted)
                gravity = Gravity.CENTER
                setPadding(0, dp(16), 0, dp(16))
            }
            favGrid.addView(empty)
            return
        }
        var row: LinearLayout? = null
        bms.forEachIndexed { idx, bm ->
            if (idx % 4 == 0) {
                row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = dp(8)
                    }
                }
                favGrid.addView(row)
            }
            val tile = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(4), dp(10), dp(4), dp(8))
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                setOnClickListener { navigateActive(bm.url) }
                setOnLongClickListener {
                    AlertDialog.Builder(this@MainActivity)
                        .setTitle(bm.title)
                        .setMessage(bm.url)
                        .setPositiveButton(t("حذف", "Delete")) { _, _ ->
                            storage.removeBookmark(bm.id)
                            renderFavorites()
                        }
                        .setNegativeButton(t("إلغاء", "Cancel"), null)
                        .show()
                    true
                }
            }
            val badge = TextView(this).apply {
                text = bm.title.take(1).uppercase(Locale.ROOT)
                textSize = 17f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(theme.text)
                gravity = Gravity.CENTER
                background = roundedBg(theme.surface, 10, theme.border, 1)
                layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
            }
            val label = TextView(this).apply {
                text = bm.title
                textSize = 11.5f
                setTextColor(theme.textMuted)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setPadding(0, dp(5), 0, 0)
            }
            tile.addView(badge)
            tile.addView(label)
            row?.addView(tile)
        }
        val rem = bms.size % 4
        if (rem != 0) {
            repeat(4 - rem) {
                row?.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(0, 1, 1f) })
            }
        }
    }

    private fun resolveUrl(raw: String): String {
        val s = raw.trim()
        if (s.isEmpty() || s == "velo://newtab") return "velo://newtab"
        if (s.startsWith("http://") || s.startsWith("https://")) return s
        if (!s.contains(' ') && s.contains('.')) return "https://$s"
        val q = URLEncoder.encode(s, "UTF-8")
        return when (storage.searchEngine) {
            "DuckDuckGo" -> "https://duckduckgo.com/?q=$q"
            "Bing" -> "https://www.bing.com/search?q=$q"
            "Google" -> "https://www.google.com/search?q=$q"
            else -> "https://search.brave.com/search?q=$q"
        }
    }

    private fun createTab(rawUrl: String = "velo://newtab", select: Boolean = true): TabItem {
        val url = resolveUrl(rawUrl)
        val tab = TabItem(url = url, title = if (url == "velo://newtab") t("تبويب جديد", "New Tab") else domainOf(url))
        tabs.add(tab)
        if (select) selectTab(tab) else updateClockAndStats()
        return tab
    }

    private fun selectTab(tab: TabItem) {
        activeTab?.webView?.visibility = View.GONE
        activeTab?.lastActiveAt = System.currentTimeMillis()
        activeTab = tab
        tab.lastActiveAt = System.currentTimeMillis()

        if (tab.url == "velo://newtab") {
            ntpScroll.visibility = View.VISIBLE
            addressInput.setText("")
            storeBanner.visibility = View.GONE
            progressBar.visibility = View.GONE
            updateClockAndStats()
            renderFavorites()
        } else {
            ntpScroll.visibility = View.GONE
            if (tab.webView == null || tab.sleeping) {
                tab.sleeping = false
                tab.webView = buildWebView(tab)
                viewport.addView(tab.webView)
                tab.webView?.loadUrl(tab.url)
            }
            tab.webView?.visibility = View.VISIBLE
            addressInput.setText(tab.url)
            checkUserscriptBanner(tab.url)
        }
        updateClockAndStats()
    }

    private fun closeTab(tab: TabItem) {
        val idx = tabs.indexOf(tab)
        if (idx < 0) return
        destroyWebView(tab)
        tabs.removeAt(idx)
        if (tabs.isEmpty()) {
            finish()
            return
        }
        if (activeTab == tab) selectTab(tabs[(idx - 1).coerceAtLeast(0)])
        else updateClockAndStats()
    }

    private fun destroyWebView(tab: TabItem) {
        tab.webView?.let { wv ->
            viewport.removeView(wv)
            wv.stopLoading()
            wv.destroy()
        }
        tab.webView = null
    }

    private fun sleepIdleTabs(forceAll: Boolean) {
        val now = System.currentTimeMillis()
        var slept = 0
        for (tab in tabs) {
            if (tab == activeTab || tab.url == "velo://newtab" || tab.webView == null) continue
            if (forceAll || (now - tab.lastActiveAt) > 5 * 60_000L) {
                tab.sleeping = true
                destroyWebView(tab)
                slept++
            }
        }
        if (slept > 0 && forceAll) {
            toast(t("تم تنويم $slept تبويب لتوفير الرام", "Slept $slept idle tabs"))
        }
    }

    private fun navigateActive(raw: String) {
        val tab = activeTab ?: return
        val url = resolveUrl(raw)
        tab.url = url
        if (url == "velo://newtab") {
            destroyWebView(tab)
            tab.title = t("تبويب جديد", "New Tab")
            selectTab(tab)
            return
        }
        if (url.endsWith(".user.js", ignoreCase = true)) {
            installUserscriptFromUrl(url)
            return
        }
        ntpScroll.visibility = View.GONE
        if (tab.webView == null) {
            tab.webView = buildWebView(tab)
            viewport.addView(tab.webView)
        }
        tab.webView?.visibility = View.VISIBLE
        tab.webView?.loadUrl(url)
        addressInput.setText(url)
        checkUserscriptBanner(url)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun buildWebView(tab: TabItem): WebView {
        return WebView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                loadWithOverviewMode = true
                useWideViewPort = true
                builtInZoomControls = true
                displayZoomControls = false
                setSupportMultipleWindows(false)
                cacheMode = WebSettings.LOAD_DEFAULT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                }
            }
            CookieManager.getInstance().setAcceptCookie(true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            }

            setDownloadListener { url, ua, cd, mime, _ ->
                if (url.endsWith(".user.js", ignoreCase = true)) {
                    installUserscriptFromUrl(url)
                    return@setDownloadListener
                }
                startDownload(url, ua, cd, mime)
            }

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
                    val reqUrl = request?.url?.toString() ?: return null
                    if (AdBlocker.shouldBlock(reqUrl, tab.url, storage.adBlockEnabled, storage.blockTrackers, storage.allowlist)) {
                        tab.blockedCount++
                        storage.totalAdsBlocked++
                        ui.post { if (tab == activeTab) shieldBtn.text = tab.blockedCount.toString() }
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return null
                }

                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                    if (!url.isNullOrBlank()) {
                        tab.url = url
                        if (tab == activeTab) {
                            addressInput.setText(url)
                            progressBar.visibility = View.VISIBLE
                            checkUserscriptBanner(url)
                        }
                    }
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    if (tab == activeTab) progressBar.visibility = View.GONE
                    val finalUrl = url ?: return
                    tab.url = finalUrl
                    val pageTitle = view?.title ?: domainOf(finalUrl)
                    tab.title = pageTitle
                    storage.addHistory(pageTitle, finalUrl)

                    if (storage.adBlockEnabled) view?.evaluateJavascript(AdBlocker.COSMETIC_AND_YT_JS, null)
                    if (storage.forceDarkSites) view?.evaluateJavascript(AdBlocker.FORCE_DARK_JS, null)

                    // Inject matching .user.js Userscripts!
                    for (script in cachedScripts) {
                        if (UserscriptManager.matchesUrl(script, finalUrl)) {
                            view?.evaluateJavascript(UserscriptManager.wrapForInjection(script), null)
                        }
                    }
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    if (tab == activeTab) {
                        progressBar.progress = newProgress
                        progressBar.visibility = if (newProgress in 1..99) View.VISIBLE else View.GONE
                    }
                }
                override fun onReceivedTitle(view: WebView?, title: String?) {
                    if (!title.isNullOrBlank()) tab.title = title
                }
                override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                    customView = view
                    customViewCallback = callback
                    customViewContainer.addView(view)
                    customViewContainer.visibility = View.VISIBLE
                    rootLayout.visibility = View.GONE
                }
                override fun onHideCustomView() {
                    customView?.let { customViewContainer.removeView(it) }
                    customView = null
                    customViewCallback?.onCustomViewHidden()
                    customViewContainer.visibility = View.GONE
                    rootLayout.visibility = View.VISIBLE
                }
            }
        }
    }

    private fun startDownload(url: String, userAgent: String?, contentDisposition: String?, mimeType: String?) {
        try {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val req = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription(t("جاري التنزيل...", "Downloading..."))
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
                if (!userAgent.isNullOrBlank()) addRequestHeader("User-Agent", userAgent)
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrBlank()) addRequestHeader("Cookie", cookies)
            }
            val dm = getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(req)
            storage.addDownload(fileName, url, "${Environment.DIRECTORY_DOWNLOADS}/$fileName")
            toast(t("بدأ التنزيل: $fileName", "Downloading: $fileName"))
        } catch (e: Exception) {
            toast(t("فشل التنزيل: ${e.message}", "Download failed: ${e.message}"))
        }
    }

    private fun checkUserscriptBanner(url: String) {
        if (url.contains("greasyfork.org/", ignoreCase = true) && url.contains("/scripts/")) {
            val match = Regex("/scripts/(\\d+)").find(url)
            if (match != null) {
                detectedScriptUrl = "https://greasyfork.org/scripts/${match.groupValues[1]}/code/script.user.js"
                storeBannerText.text = t("تم اكتشاف إضافة Userscript (.user.js)", "Userscript detected (.user.js)")
                storeBanner.visibility = View.VISIBLE
                return
            }
        }
        detectedScriptUrl = null
        storeBanner.visibility = View.GONE
    }

    private fun installUserscriptFromUrl(url: String) {
        toast(t("جاري تحميل الإضافة...", "Downloading script..."))
        io.execute {
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 15_000
                conn.readTimeout = 20_000
                conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 10) AppleWebKit/537.36")
                val code = conn.inputStream.bufferedReader().readText()
                val script = UserscriptManager.parse(code, url)
                storage.saveUserscript(script)
                cachedScripts = storage.getUserscripts()
                ui.post {
                    storeBanner.visibility = View.GONE
                    updateClockAndStats()
                    toast(t("تم تثبيت «${script.name}»", "Installed ${script.name}"))
                }
            } catch (e: Exception) {
                ui.post { toast(t("فشل التثبيت: ${e.message}", "Install failed: ${e.message}")) }
            }
        }
    }

    private fun fetchSuggestions(query: String) {
        io.execute {
            val items = mutableListOf<Pair<String, String>>()
            storage.getBookmarks().filter { it.title.contains(query, true) || it.url.contains(query, true) }.take(2)
                .forEach { items.add("${it.title} — ${domainOf(it.url)}" to it.url) }
            try {
                val hl = if (isAr) "ar" else "en"
                val apiUrl = "https://suggestqueries.google.com/complete/search?client=firefox&hl=$hl&q=${URLEncoder.encode(query, "UTF-8")}"
                val conn = URL(apiUrl).openConnection() as HttpURLConnection
                conn.connectTimeout = 3000; conn.readTimeout = 3000
                val text = conn.inputStream.bufferedReader().readText()
                val arr = JSONArray(text).optJSONArray(1)
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i)
                        if (s.isNotBlank() && items.size < 7) items.add(s to s)
                    }
                }
            } catch (_: Exception) {}
            ui.post {
                ntpSugList.removeAllViews()
                for ((label, target) in items) {
                    val row = TextView(this).apply {
                        text = label
                        textSize = 13.5f
                        setTextColor(theme.text)
                        setPadding(dp(14), dp(10), dp(14), dp(10))
                        setBackgroundColor(theme.surface)
                        setOnClickListener { ntpSearchInput.text.clear(); ntpSugList.removeAllViews(); hideKeyboard(); navigateActive(target) }
                    }
                    ntpSugList.addView(row)
                }
            }
        }
    }

    // ── Dialogs & Sheets ──
    private fun showTabsSheet() {
        val labels = tabs.mapIndexed { i, t ->
            "${i + 1}. ${t.title}" + (if (t.sleeping) t(" (نائم)", " (sleeping)") else "") + (if (t == activeTab) "  •" else "")
        }.toTypedArray()

        AlertDialog.Builder(this)
            .setTitle(t("التبويبات (${tabs.size})", "Tabs (${tabs.size})"))
            .setItems(labels) { _, which -> selectTab(tabs[which]) }
            .setPositiveButton(t("+ تبويب جديد", "+ New Tab")) { _, _ -> createTab("velo://newtab", true) }
            .setNeutralButton(t("تنويم الخامل", "Sleep Idle")) { _, _ -> sleepIdleTabs(true) }
            .setNegativeButton(t("إغلاق التبويب الحالي", "Close Current")) { _, _ -> activeTab?.let { closeTab(it) } }
            .show()
    }

    private fun showMainMenu() {
        val items = arrayOf(
            t("تبويب جديد", "New Tab"),
            t("إضافة للمفضلة", "Bookmark this page"),
            t("السجل", "History"),
            t("التنزيلات", "Downloads"),
            t("الإضافات (.user.js)", "Extensions (.user.js)"),
            t("متجر إضافات GreasyFork", "Browse GreasyFork"),
            t("إعادة تحميل", "Reload"),
            t("الإعدادات", "Settings")
        )
        AlertDialog.Builder(this)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> createTab("velo://newtab", true)
                    1 -> activeTab?.let {
                        if (it.url != "velo://newtab") {
                            storage.addBookmark(it.title.ifBlank { domainOf(it.url) }, it.url)
                            toast(t("تمت الإضافة للمفضلة", "Saved to favorites"))
                        }
                    }
                    2 -> showHistoryDialog()
                    3 -> showDownloadsDialog()
                    4 -> showExtensionsDialog()
                    5 -> navigateActive("https://greasyfork.org")
                    6 -> activeTab?.webView?.reload()
                    7 -> showSettingsDialog()
                }
            }.show()
    }

    private fun showShieldDialog() {
        val host = AdBlocker.normalizeHost(activeTab?.url)
        val allow = storage.allowlist
        val isAllowed = allow.contains(host)
        AlertDialog.Builder(this)
            .setTitle(t("حماية Velo", "Velo Shield"))
            .setMessage("${t("الموقع:", "Site:")} ${host.ifBlank { "Velo" }}\n${t("محظور في هذا التبويب:", "This tab:")} ${activeTab?.blockedCount ?: 0}\n${t("الإجمالي:", "Total:")} ${storage.totalAdsBlocked}")
            .setPositiveButton(if (isAllowed) t("تفعيل الحظر هنا", "Enable here") else t("تعطيل لهذا الموقع", "Allow this site")) { _, _ ->
                if (host.isNotBlank()) {
                    if (isAllowed) allow.remove(host) else allow.add(host)
                    storage.allowlist = allow
                    activeTab?.webView?.reload()
                }
            }
            .setNegativeButton(t("إغلاق", "Close"), null)
            .show()
    }

    private fun showHistoryDialog() {
        val list = storage.getHistory()
        val labels = list.map { "${it.title}\n${domainOf(it.url)}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(t("سجل التصفح", "History"))
            .setItems(if (labels.isEmpty()) arrayOf(t("لا يوجد سجل", "No history yet")) else labels) { _, i ->
                if (list.isNotEmpty()) navigateActive(list[i].url)
            }
            .setPositiveButton(t("مسح الكل", "Clear all")) { _, _ -> storage.clearHistory(); toast(t("تم مسح السجل", "History cleared")) }
            .setNegativeButton(t("إغلاق", "Close"), null)
            .show()
    }

    private fun showDownloadsDialog() {
        val list = storage.getDownloads()
        val labels = list.map { "${it.fileName}\n${it.path}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(t("التنزيلات", "Downloads"))
            .setItems(if (labels.isEmpty()) arrayOf(t("لا توجد تنزيلات", "No downloads yet")) else labels, null)
            .setPositiveButton(t("مسح السجل", "Clear list")) { _, _ -> storage.clearDownloads() }
            .setNegativeButton(t("إغلاق", "Close"), null)
            .show()
    }

    private fun showExtensionsDialog() {
        cachedScripts = storage.getUserscripts()
        val labels = cachedScripts.map { "${if (it.enabled) "ON" else "OFF"} • ${it.name} v${it.version}" }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(t("إضافات Userscripts (.user.js)", "Extensions (.user.js)"))
            .setItems(if (labels.isEmpty()) arrayOf(t("لا توجد إضافات — اضغط + لإضافة رابط", "No scripts yet — tap + Add")) else labels) { _, i ->
                if (cachedScripts.isNotEmpty()) {
                    val s = cachedScripts[i]
                    AlertDialog.Builder(this)
                        .setTitle(s.name)
                        .setMessage(s.description.ifBlank { s.sourceUrl })
                        .setPositiveButton(if (s.enabled) t("إيقاف", "Disable") else t("تفعيل", "Enable")) { _, _ ->
                            s.enabled = !s.enabled
                            storage.saveUserscript(s)
                            cachedScripts = storage.getUserscripts()
                        }
                        .setNeutralButton(t("حذف", "Delete")) { _, _ ->
                            storage.deleteUserscript(s.id)
                            cachedScripts = storage.getUserscripts()
                            updateClockAndStats()
                        }
                        .setNegativeButton(t("إغلاق", "Close"), null)
                        .show()
                }
            }
            .setPositiveButton(t("+ إضافة رابط", "+ Add URL")) { _, _ ->
                val inp = EditText(this).apply { hint = "https://.../script.user.js" }
                AlertDialog.Builder(this)
                    .setTitle(t("تثبيت إضافة .user.js", "Install .user.js"))
                    .setView(inp)
                    .setPositiveButton(t("تثبيت", "Install")) { _, _ ->
                        val u = inp.text.toString().trim()
                        if (u.isNotEmpty()) installUserscriptFromUrl(u)
                    }
                    .setNegativeButton(t("إلغاء", "Cancel"), null)
                    .show()
            }
            .setNeutralButton("GreasyFork") { _, _ -> navigateActive("https://greasyfork.org") }
            .setNegativeButton(t("إغلاق", "Close"), null)
            .show()
    }

    private fun showAddBookmarkDialog() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(10), dp(20), 0) }
        val nameIn = EditText(this).apply { hint = t("اسم الموقع", "Site name") }
        val urlIn = EditText(this).apply { hint = "https://"; setText("https://") }
        box.addView(nameIn); box.addView(urlIn)
        AlertDialog.Builder(this)
            .setTitle(t("إضافة موقع للمفضلة", "Add favorite"))
            .setView(box)
            .setPositiveButton(t("حفظ", "Save")) { _, _ ->
                val url = resolveUrl(urlIn.text.toString())
                if (url != "velo://newtab") {
                    storage.addBookmark(nameIn.text.toString().ifBlank { domainOf(url) }, url)
                    renderFavorites()
                }
            }
            .setNegativeButton(t("إلغاء", "Cancel"), null)
            .show()
    }

    private fun showSettingsDialog() {
        val opts = arrayOf(
            "${t("اللغة", "Language")}: ${if (isAr) "العربية" else "English"}",
            "${t("المظهر", "Theme")}: ${if (isAr) theme.nameAr else theme.nameEn}",
            "${t("محرك البحث", "Search")}: ${storage.searchEngine}",
            "${t("حظر الإعلانات", "AdBlock")}: ${if (storage.adBlockEnabled) "ON" else "OFF"}",
            "${t("الوضع الداكن للمواقع", "Force Dark Sites")}: ${if (storage.forceDarkSites) "ON" else "OFF"}",
            "${t("تنويم التبويبات الخاملة", "Auto-sleep Tabs")}: ${if (storage.autoSleepTabs) "ON" else "OFF"}",
            t("عرض دليل الاستخدام", "Show Usage Guide")
        )
        AlertDialog.Builder(this)
            .setTitle(t("إعدادات Velo", "Velo Settings"))
            .setItems(opts) { _, which ->
                when (which) {
                    0 -> { storage.language = if (isAr) "en" else "ar"; applyTheme(); showSettingsDialog() }
                    1 -> {
                        val names = ThemeManager.presets.map { if (isAr) it.nameAr else it.nameEn }.toTypedArray()
                        AlertDialog.Builder(this).setTitle(t("اختر المظهر", "Theme"))
                            .setItems(names) { _, i -> storage.themeId = ThemeManager.presets[i].id; applyTheme() }.show()
                    }
                    2 -> {
                        val engines = arrayOf("Brave", "DuckDuckGo", "Bing", "Google")
                        AlertDialog.Builder(this).setTitle(t("محرك البحث", "Search Engine"))
                            .setItems(engines) { _, i -> storage.searchEngine = engines[i]; updateClockAndStats() }.show()
                    }
                    3 -> { storage.adBlockEnabled = !storage.adBlockEnabled; applyTheme() }
                    4 -> { storage.forceDarkSites = !storage.forceDarkSites; activeTab?.webView?.reload() }
                    5 -> { storage.autoSleepTabs = !storage.autoSleepTabs }
                    6 -> showOnboardingWizard(1)
                }
            }
            .setNegativeButton(t("إغلاق", "Close"), null)
            .show()
    }

    private fun showOnboardingWizard(step: Int) {
        when (step) {
            1 -> AlertDialog.Builder(this)
                .setCancelable(false)
                .setTitle("Velo Browser • اختر اللغة / Language")
                .setItems(arrayOf("العربية (Arabic)", "English (الإنجليزية)")) { _, i ->
                    storage.language = if (i == 0) "ar" else "en"
                    applyTheme()
                    showOnboardingWizard(2)
                }.show()
            2 -> AlertDialog.Builder(this)
                .setCancelable(false)
                .setTitle(t("محرك البحث الافتراضي", "Default Search Engine"))
                .setItems(arrayOf("Brave Search (${t("مُوصى به بدون تحقق", "No CAPTCHA")})", "DuckDuckGo", "Bing", "Google")) { _, i ->
                    storage.searchEngine = arrayOf("Brave", "DuckDuckGo", "Bing", "Google")[i]
                    updateClockAndStats()
                    showOnboardingWizard(3)
                }.show()
            3 -> AlertDialog.Builder(this)
                .setCancelable(false)
                .setTitle(t("مرحباً بك في Velo Browser", "Welcome to Velo Browser"))
                .setMessage(t(
                    "• شريط البحث في الأسفل لسهولة الاستخدام بيد واحدة.\n" +
                    "• يدعم إضافات أندرويد الخفيفة (.user.js) من GreasyFork بضغطة واحدة.\n" +
                    "• يحظر الإعلانات والمتتبعات تلقائياً (اضغط الرقم بجانب الرابط).\n" +
                    "• ينوّم التبويبات الخاملة تلقائياً للعمل بسلاسة على أندرويد 7 والهواتف الضعيفة.",
                    "• Bottom address bar for comfortable one-hand use.\n" +
                    "• Built-in lightweight Userscripts (.user.js) from GreasyFork.\n" +
                    "• Automatic AdBlock & tracker shield.\n" +
                    "• Idle tab hibernation keeps Android 7+ phones fast & light."
                ))
                .setPositiveButton(t("ابدأ التصفح", "Start Browsing")) { _, _ ->
                    storage.hasCompletedOnboarding = true
                }.show()
        }
    }

    private fun domainOf(url: String): String = AdBlocker.normalizeHost(url).ifBlank { "Velo" }
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    private fun hideKeyboard() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        currentFocus?.let { imm.hideSoftInputFromWindow(it.windowToken, 0) }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        val wv = activeTab?.webView
        if (customView != null) {
            customViewCallback?.onCustomViewHidden()
        } else if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else if (activeTab != null && activeTab?.url != "velo://newtab") {
            navigateActive("velo://newtab")
        } else {
            super.onBackPressed()
        }
    }

    override fun onDestroy() {
        ui.removeCallbacks(sleepTicker)
        for (tab in tabs) destroyWebView(tab)
        io.shutdownNow()
        super.onDestroy()
    }
}
