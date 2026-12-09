package com.pixel.callreminderprototype

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.location.Criteria
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.Bundle
import android.telecom.PhoneAccount
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import android.util.Log
import android.util.Base64
import android.widget.FrameLayout
import androidx.webkit.WebViewAssetLoader
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import java.util.Locale
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

/**
 * Android host for the React frontend built from the Google AI Studio UI.
 * All visible product screens are rendered by the bundled web app.
 * Android alarm, storage, weather and Telecom services remain native.
 */
class MainActivity : Activity() {
    private lateinit var webView: WebView
    private lateinit var rootLayout: FrameLayout
    private var productPreviewWebView: WebView? = null
    private var productPreviewRequestId: String? = null
    private lateinit var telecom: TelecomManager
    private lateinit var accountHandle: PhoneAccountHandle
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private var waitingForCityPermission = false
    private val fileChooserRequest = 7401
    private data class PendingWebSpeech(
        val text: String,
        val rate: Float,
        val pitch: Float,
        val utteranceId: String
    )
    private var webSpeechTts: TextToSpeech? = null
    private var webSpeechTtsReady = false
    private var pendingWebSpeech: PendingWebSpeech? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep the shared reminder voice engine warm well before scheduled calls.
        ReminderTtsPreloader.prepare(this)
        // Create/read the per-install identity before any local data store is accessed.
        InstallIdentity.initialize(this)
        telecom = getSystemService(TelecomManager::class.java)
        accountHandle = PhoneAccountHandle(
            ComponentName(this, ReminderConnectionService::class.java),
            "call_reminder_managed_account"
        )

        // Keep the tan status-bar area, but use black behind the app content
        // so no tan strip is exposed at the bottom edge in edge-to-edge screens.
        // Edge-to-edge must be configured at the Window level (targetSdk 35).
        val remindoTan = android.graphics.Color.rgb(250, 223, 182)
        val remindoBlack = android.graphics.Color.rgb(15, 15, 16)
        window.decorView.setBackgroundColor(remindoBlack)
        window.statusBarColor = remindoTan
        if (android.os.Build.VERSION.SDK_INT >= 29) window.isStatusBarContrastEnforced = false
        window.navigationBarColor = android.graphics.Color.rgb(15, 15, 16)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            hide(WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            setBackgroundColor(android.graphics.Color.TRANSPARENT)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = true
            settings.allowContentAccess = true
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            addJavascriptInterface(RemindoBridge(), "RemindoNative")
            webChromeClient = object : WebChromeClient() {
                override fun onShowFileChooser(
                    view: WebView?,
                    callback: ValueCallback<Array<Uri>>?,
                    params: FileChooserParams?
                ): Boolean {
                    fileChooserCallback?.onReceiveValue(null)
                    fileChooserCallback = callback
                    return try {
                        val intent = params?.createIntent()
                            ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                                type = "image/*"
                                addCategory(Intent.CATEGORY_OPENABLE)
                            }
                        startActivityForResult(intent, fileChooserRequest)
                        true
                    } catch (_: Exception) {
                        fileChooserCallback?.onReceiveValue(null)
                        fileChooserCallback = null
                        false
                    }
                }
            }
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                }

                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): android.webkit.WebResourceResponse? {
                    val requestUrl = request?.url ?: return null
                    return assetLoader.shouldInterceptRequest(requestUrl)
                }

                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    return if (uri.scheme == "https" || uri.scheme == "http") {
                        try {
                            startActivity(Intent(Intent.ACTION_VIEW, uri))
                            true
                        } catch (_: Exception) {
                            false
                        }
                    } else false
                }
            }
        }
        rootLayout = FrameLayout(this)
        rootLayout.setBackgroundColor(remindoBlack)
        rootLayout.addView(
            webView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootLayout)
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout) { _, insets ->
            // Root background remains visible behind the status bar. Only the WebView
            // is offset, so React content starts below the clock/status icons.
            val topInset = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val params = webView.layoutParams as FrameLayout.LayoutParams
            if (params.topMargin != topInset) {
                params.topMargin = topInset
                params.height = FrameLayout.LayoutParams.MATCH_PARENT
                webView.layoutParams = params
            }
            insets
        }
        ViewCompat.requestApplyInsets(rootLayout)
        ReminderNotification.createChannel(this)
        DropbuyStore.scheduleAll(this)
        initializeWebSpeechEngine()

        // Load the bundled app directly. Core Remindo screens and local storage work offline.
        webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
    }

    private fun hideSystemNavigationBar() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = true
            hide(WindowInsetsCompat.Type.navigationBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemNavigationBar()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (productPreviewWebView != null) {
            closeProductPreview(
                JSONObject()
                    .put("requestId", productPreviewRequestId ?: "")
                    .put("cancelled", true)
            )
        } else if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            super.onBackPressed()
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == fileChooserRequest) {
            val result = if (resultCode == RESULT_OK && data?.data != null) {
                arrayOf(data.data!!)
            } else null
            fileChooserCallback?.onReceiveValue(result)
            fileChooserCallback = null
        }
    }

    override fun onResume() {
        super.onResume()
        if (::webView.isInitialized) {
            ReminderStore.scheduleAll(this)
            AutomationStore.scheduleAll(this)
            // Telecom settings on some Android builds persist the enabled
            // PhoneAccount shortly after the settings Activity returns.
            // Re-read status more than once so the WebView does not remain
            // stuck on the permission gate with a stale pre-settings result.
            val refreshPermissionEvent = Runnable {
                if (::webView.isInitialized) {
                    webView.evaluateJavascript(
                        "window.dispatchEvent(new Event('remindo-permissions-updated'))",
                        null
                    )
                }
            }
            webView.post(refreshPermissionEvent)
            webView.postDelayed(refreshPermissionEvent, 350)
            webView.postDelayed(refreshPermissionEvent, 900)
            webView.postDelayed(refreshPermissionEvent, 1800)
        }
    }


    private fun closeProductPreview(result: JSONObject? = null) {
        runOnUiThread {
            val preview = productPreviewWebView ?: return@runOnUiThread
            rootLayout.removeView(preview)
            preview.stopLoading()
            preview.destroy()
            productPreviewWebView = null
            productPreviewRequestId = null
            if (result != null) {
                val encoded = JSONObject.quote(result.toString())
                webView.evaluateJavascript(
                    "window.dispatchEvent(new CustomEvent('remindo-product-preview-result',{detail:JSON.parse($encoded)}));",
                    null
                )
            }
        }
    }

    private fun showProductPreview(rawUrl: String, requestId: String): Boolean {
        val uri = Uri.parse(rawUrl.trim())
        if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false
        runOnUiThread {
            try {
                closeProductPreview()
                productPreviewRequestId = requestId
                var previewNavigationStarted = false
                val preview = WebView(this).apply {
                    setBackgroundColor(android.graphics.Color.WHITE)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, pageUrl: String?, favicon: Bitmap?) {
                            super.onPageStarted(view, pageUrl, favicon)
                            if (!previewNavigationStarted) {
                                previewNavigationStarted = true
                                val encodedRequestId = JSONObject.quote(requestId)
                                webView.evaluateJavascript(
                                    "window.dispatchEvent(new CustomEvent('remindo-product-preview-opened',{detail:{requestId:$encodedRequestId}}));",
                                    null
                                )
                            }
                        }

                        override fun onPageFinished(view: WebView?, pageUrl: String?) {
                            super.onPageFinished(view, pageUrl)
                            view?.evaluateJavascript(PRODUCT_PREVIEW_OVERLAY_SCRIPT, null)
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: android.webkit.WebResourceError?
                        ) {
                            super.onReceivedError(view, request, error)
                            if (request?.isForMainFrame == true) {
                                val message = error?.description?.toString() ?: "Network error"
                                closeProductPreview(
                                    JSONObject().put("requestId", requestId)
                                        .put("cancelled", true).put("error", message)
                                )
                            }
                        }

                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val target = request?.url ?: return true
                            if (target.scheme == "remindo-dropbuy") {
                                when (target.host) {
                                    "cancel" -> closeProductPreview(JSONObject().put("requestId", requestId).put("cancelled", true))
                                    "confirm" -> {
                                        val selected = target.getQueryParameter("price").orEmpty()
                                        val payload = JSONObject()
                                            .put("requestId", requestId)
                                            .put("cancelled", false)
                                            .put("url", view?.url ?: rawUrl)
                                            .put("title", target.getQueryParameter("title").orEmpty())
                                            .put("imageUrl", target.getQueryParameter("image").orEmpty())
                                            .put("currentPrice", selected)
                                            .put("currency", target.getQueryParameter("currency").orEmpty())
                                        closeProductPreview(payload)
                                    }
                                }
                                return true
                            }
                            return target.scheme != "https" && target.scheme != "http"
                        }
                    }
                }
                productPreviewWebView = preview
                val topInset = ViewCompat.getRootWindowInsets(rootLayout)
                    ?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
                rootLayout.addView(
                    preview,
                    FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT
                    ).apply { topMargin = topInset }
                )
                preview.loadUrl(uri.toString())
            } catch (error: Exception) {
                productPreviewWebView?.let { rootLayout.removeView(it); it.destroy() }
                productPreviewWebView = null
                productPreviewRequestId = null
                val encodedRequestId = JSONObject.quote(requestId)
                val encodedMessage = JSONObject.quote(error.message ?: "Android could not display the website.")
                webView.evaluateJavascript(
                    "window.dispatchEvent(new CustomEvent('remindo-product-preview-open-error',{detail:{requestId:$encodedRequestId,error:$encodedMessage}}));",
                    null
                )
            }
        }
        return true
    }

    private val PRODUCT_PREVIEW_OVERLAY_SCRIPT = """
        (function () {
          if (document.getElementById('remindo-dropbuy-price-panel')) return;
          var selected = '';
          var mode = 'automatic';
          var panel = document.createElement('div');
          panel.id = 'remindo-dropbuy-price-panel';
          panel.innerHTML = '<div id="rdp-handle"></div><div id="rdp-tabs"><button id="rdp-auto" class="active">AUTOMATIC</button><button id="rdp-manual">MANUAL</button></div><div id="rdp-status">Scanning for prices…</div><div id="rdp-prices"></div><button id="rdp-continue" disabled>CONTINUE</button>';
          var header = document.createElement('div');
          header.id = 'remindo-dropbuy-price-header';
          var host = location.hostname.replace(/^www\./, '');
          header.innerHTML = '<button id="rdp-back" aria-label="Back">‹</button><div><div id="rdp-title">SELECT PRICE</div><div id="rdp-host">🔒 ' + host + '</div></div><div id="rdp-mark">▣</div>';
          var style = document.createElement('style');
          style.textContent =
            'html{scroll-padding-top:76px}body{padding-top:76px!important;padding-bottom:260px!important}' +
            '#remindo-dropbuy-price-header{position:fixed;z-index:2147483646;top:0;left:0;right:0;height:76px;background:#0d0c08;color:#f5edcf;display:flex;align-items:center;justify-content:space-between;padding:8px 18px;box-sizing:border-box;font-family:Arial,sans-serif}' +
            '#rdp-back{width:52px;height:52px;border:2px solid #d6cdb2;border-radius:14px;background:transparent;color:#fff;font-size:34px;line-height:1}' +
            '#rdp-title{text-align:center;font-size:19px;font-weight:900;letter-spacing:1px}' +
            '#rdp-host{margin-top:5px;text-align:center;background:#24221a;color:#d0c9b8;border-radius:5px;padding:4px 10px;font-size:11px}' +
            '#rdp-mark{width:48px;height:48px;border-radius:12px;background:#39c765;color:#06170b;display:flex;align-items:center;justify-content:center;font-size:25px;border:2px solid #c9bda1}' +
            '#remindo-dropbuy-price-panel{position:fixed;z-index:2147483647;left:0;right:0;bottom:0;background:linear-gradient(145deg,#242116,#17150e);color:#f6efd7;padding:12px 16px calc(14px + env(safe-area-inset-bottom));border:2px solid #bcb39a;border-bottom:0;border-radius:24px 24px 0 0;box-shadow:0 -5px 24px rgba(0,0,0,.45);font:14px Arial,sans-serif;box-sizing:border-box;max-height:44vh;overflow:auto}' +
            '#rdp-handle{width:38px;height:4px;border-radius:8px;background:#938b77;margin:0 auto 16px}' +
            '#rdp-tabs{display:flex;gap:0;border:2px solid #c5bda7;border-radius:16px;padding:3px;margin-bottom:14px}' +
            '#rdp-tabs button{flex:1;border:0;border-radius:12px;padding:13px 8px;background:transparent;color:#bcb6a7;font-size:14px;font-weight:900;letter-spacing:.5px}' +
            '#rdp-tabs button.active{background:#eee5c8;color:#17150e}' +
            '#rdp-status{font-size:13px;font-weight:700;color:#eee8d8;text-align:center;margin:8px 0 10px;min-height:18px}' +
            '#rdp-prices{display:flex;flex-direction:column;gap:7px;max-height:112px;overflow:auto}' +
            '#rdp-prices button{width:100%;text-align:left;border:1px solid #a99f86;border-radius:9px;background:#174d2b;padding:10px 13px;color:#f5f1e6;font-weight:800;font-size:14px}' +
            '#rdp-prices button.active{background:#36b85d;border:2px solid #d9d0b8;color:#07180b}' +
            '#rdp-continue{width:100%;height:48px;margin-top:12px;border:0;border-radius:10px;background:#35c65f;color:#06170b;font-size:15px;font-weight:900;letter-spacing:.6px}' +
            '#rdp-continue:disabled{opacity:.45}';
          document.documentElement.appendChild(style);
          document.documentElement.appendChild(header);
          document.body.appendChild(panel);
          var status = panel.querySelector('#rdp-status');
          var prices = panel.querySelector('#rdp-prices');
          var continueButton = panel.querySelector('#rdp-continue');
          function getCandidates() {
            var text = document.body ? document.body.innerText : '';
            var matches = text.match(/(?:₹|Rs\.?\s?|INR\s?)[\s]*[0-9][0-9,]*(?:\.[0-9]{1,2})?/gi) || [];
            return Array.from(new Set(matches.map(function (v) { return v.replace(/\s+/g,' ').trim(); }))).slice(0,10);
          }
          function renderCandidates() {
            var candidates = getCandidates();
            prices.innerHTML = '';
            candidates.forEach(function (candidate) {
              var button = document.createElement('button');
              button.textContent = candidate;
              if (candidate === selected) button.className = 'active';
              button.addEventListener('click', function () {
                selected = candidate;
                renderCandidates();
                status.textContent = 'Selected price: ' + selected;
              });
              prices.appendChild(button);
            });
            continueButton.disabled = !selected;
            if (!selected && candidates.length && mode === 'automatic') {
              selected = candidates[0];
              renderCandidates();
              status.textContent = 'Price detected. Review the selected price.';
            } else if (!candidates.length) {
              status.textContent = mode === 'manual' ? 'Tap the product price on the webpage.' : 'Scanning for prices…';
            } else if (!selected) {
              status.textContent = 'Select the product price to continue.';
            }
          }
          function setMode(next) {
            mode = next;
            panel.querySelector('#rdp-auto').classList.toggle('active', mode === 'automatic');
            panel.querySelector('#rdp-manual').classList.toggle('active', mode === 'manual');
            if (mode === 'automatic') {
              selected = '';
              status.textContent = 'Scanning for prices…';
              renderCandidates();
            } else {
              selected = '';
              renderCandidates();
              status.textContent = 'Tap the product price on the webpage.';
            }
          }
          panel.querySelector('#rdp-auto').addEventListener('click', function () { setMode('automatic'); });
          panel.querySelector('#rdp-manual').addEventListener('click', function () { setMode('manual'); });
          header.querySelector('#rdp-back').addEventListener('click', function () { location.href = 'remindo-dropbuy://cancel'; });
          continueButton.addEventListener('click', function () {
            if (!selected) return;
            var title = document.querySelector('meta[property="og:title"]')?.content || document.title || '';
            var image = document.querySelector('meta[property="og:image"]')?.content || document.querySelector('img')?.src || '';
            var currency = selected.indexOf('₹') >= 0 || /INR|Rs/i.test(selected) ? '₹' : '';
            location.href = 'remindo-dropbuy://confirm?price=' + encodeURIComponent(selected.replace(/^(₹|Rs\.?|INR)\s*/i,'')) + '&title=' + encodeURIComponent(title) + '&image=' + encodeURIComponent(image) + '&currency=' + encodeURIComponent(currency);
          });
          document.addEventListener('click', function (event) {
            if (mode !== 'manual' || panel.contains(event.target) || header.contains(event.target)) return;
            var text = (event.target && (event.target.innerText || event.target.textContent) || '').trim();
            var match = text.match(/(?:₹|Rs\.?\s?|INR\s?)[\s]*[0-9][0-9,]*(?:\.[0-9]{1,2})?/i);
            if (match) {
              selected = match[0].replace(/\s+/g,' ').trim();
              status.textContent = 'Selected price: ' + selected;
              renderCandidates();
            }
          }, true);
          renderCandidates();
          var observer = new MutationObserver(function (records) {
            if (records.every(function (record) { return panel.contains(record.target) || header.contains(record.target); })) return;
            if (mode === 'automatic') renderCandidates();
          });
          observer.observe(document.body, {childList:true,subtree:true,characterData:true});
          setTimeout(renderCandidates, 900);
          setTimeout(renderCandidates, 2200);
        })();
    """.trimIndent()

    private fun readProductMetadata(rawUrl: String): JSONObject {
        val uri = Uri.parse(rawUrl)
        require((uri.scheme == "https" || uri.scheme == "http") && !uri.host.isNullOrBlank()) {
            "Enter a valid product website link."
        }
        val connection = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 9000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")
            setRequestProperty("Accept", "text/html,application/xhtml+xml")
        }
        try {
            val status = connection.responseCode
            require(status in 200..299) { "This store did not allow the product page to be read." }
            require(connection.contentType.orEmpty().contains("html", ignoreCase = true)) {
                "The link did not return a product webpage."
            }
            val html = connection.inputStream.bufferedReader().use { reader ->
                val result = StringBuilder()
                val buffer = CharArray(8192)
                var total = 0
                while (total < 1_500_000) {
                    val count = reader.read(buffer, 0, minOf(buffer.size, 1_500_000 - total))
                    if (count <= 0) break
                    result.append(buffer, 0, count)
                    total += count
                }
                result.toString()
            }
            fun clean(value: String?): String? = value?.let {
                android.text.Html.fromHtml(it, android.text.Html.FROM_HTML_MODE_LEGACY)
                    .toString().trim().takeIf { text -> text.isNotBlank() }
            }
            fun attributes(tag: String): Map<String, String> {
                val pattern = Regex("""([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+))""")
                return pattern.findAll(tag).associate { match ->
                    val value = match.groupValues.drop(2).firstOrNull { it.isNotEmpty() }.orEmpty()
                    match.groupValues[1].lowercase(Locale.ROOT) to value
                }
            }
            fun resolveImage(candidate: String?): String? {
                val value = clean(candidate)?.trim()?.trim('"', '\'') ?: return null
                if (value.isBlank() || value.startsWith("data:", ignoreCase = true) ||
                    value.startsWith("javascript:", ignoreCase = true)) return null
                return try {
                    val resolved = URL(URL(connection.url.toString()), value)
                    if (resolved.protocol == "https" || resolved.protocol == "http") resolved.toString() else null
                } catch (_: Exception) {
                    null
                }
            }
            val metaTags = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
                .findAll(html).map { attributes(it.value) }.toList()
            fun metaValue(vararg keys: String): String? {
                for (key in keys) {
                    val value = metaTags.firstNotNullOfOrNull { tag ->
                        val marker = (tag["property"] ?: tag["name"] ?: tag["itemprop"] ?: "").lowercase(Locale.ROOT)
                        if (marker == key.lowercase(Locale.ROOT)) tag["content"] else null
                    }?.trim()
                    if (!value.isNullOrBlank()) return value
                }
                return null
            }

            val title = clean(metaValue("og:title", "twitter:title", "title"))
                ?: clean(Regex("""<title\b[^>]*>(.*?)</title>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)?.groupValues?.getOrNull(1))

            // Product JSON-LD is often the only place a store publishes its primary product image.
            val structuredImages = mutableListOf<String>()
            val structuredPrices = mutableListOf<Pair<String, String>>()
            fun addImageValue(value: Any?) {
                when (value) {
                    is String -> structuredImages.add(value)
                    is JSONArray -> for (index in 0 until value.length()) addImageValue(value.opt(index))
                    is JSONObject -> {
                        val direct = value.optString("url").takeIf { it.isNotBlank() }
                            ?: value.optString("contentUrl").takeIf { it.isNotBlank() }
                            ?: value.optString("@id").takeIf { it.isNotBlank() }
                        if (direct != null) structuredImages.add(direct)
                    }
                }
            }
            fun collectOfferPrices(value: Any?) {
                when (value) {
                    is JSONArray -> for (index in 0 until value.length()) collectOfferPrices(value.opt(index))
                    is JSONObject -> {
                        val amount = value.optString("price").takeIf { it.isNotBlank() }
                            ?: value.optString("lowPrice").takeIf { it.isNotBlank() }
                            ?: value.optString("priceSpecification").takeIf { it.isNotBlank() }
                        if (amount != null) {
                            val normalized = Regex("""[0-9]+(?:\.[0-9]{1,4})?""")
                                .find(amount.replace(",", ""))?.value
                            if (normalized != null && normalized.toBigDecimalOrNull() != null) {
                                structuredPrices.add(normalized to value.optString("priceCurrency"))
                            }
                        }
                        val keys = value.keys()
                        while (keys.hasNext()) collectOfferPrices(value.opt(keys.next()))
                    }
                }
            }
            fun collectProductImages(value: Any?) {
                when (value) {
                    is JSONArray -> for (index in 0 until value.length()) collectProductImages(value.opt(index))
                    is JSONObject -> {
                        val type = value.opt("@type")
                        val isProduct = when (type) {
                            is String -> type.contains("Product", ignoreCase = true)
                            is JSONArray -> (0 until type.length()).any {
                                type.optString(it).contains("Product", ignoreCase = true)
                            }
                            else -> false
                        }
                        if (isProduct) {
                            addImageValue(value.opt("image"))
                            collectOfferPrices(value.opt("offers"))
                        }
                        val keys = value.keys()
                        while (keys.hasNext()) collectProductImages(value.opt(keys.next()))
                    }
                }
            }
            val jsonLdScripts = Regex(
                """<script\b(?=[^>]*type\s*=\s*["']application/ld\+json["'])[^>]*>(.*?)</script\s*>""",
                setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
            )
            jsonLdScripts.findAll(html).forEach { script ->
                try {
                    val parsed = org.json.JSONTokener(script.groupValues[1].trim()).nextValue()
                    collectProductImages(parsed)
                } catch (_: Exception) {
                    // Ignore malformed JSON-LD and continue through the metadata fallbacks.
                }
            }

            val imageCandidates = mutableListOf<String>()
            imageCandidates.addAll(structuredImages)
            listOf(
                "og:image",
                "og:image:secure_url",
                "og:image:url",
                "twitter:image",
                "twitter:image:src",
                "image"
            ).forEach { key -> metaValue(key)?.let { imageCandidates.add(it) } }

            val imageSourceLink = Regex("""<link\b[^>]*>""", RegexOption.IGNORE_CASE)
                .findAll(html)
                .map { attributes(it.value) }
                .firstOrNull { it["rel"].orEmpty().contains("image_src", ignoreCase = true) }
            imageSourceLink?.get("href")?.let { imageCandidates.add(it) }

            // Last fallback: inspect product/gallery image elements, including lazy-loaded sources.
            val scoredHtmlImages = mutableListOf<Pair<Int, String>>()
            Regex("""<(?:img|source)\b[^>]*>""", RegexOption.IGNORE_CASE).findAll(html).forEach { match ->
                val attrs = attributes(match.value)
                val identity = listOf(attrs["id"], attrs["class"], attrs["alt"], attrs["itemprop"])
                    .filterNotNull().joinToString(" ").lowercase(Locale.ROOT)
                val excluded = listOf("logo", "avatar", "icon", "sprite", "payment", "badge", "flag")
                    .any { identity.contains(it) }
                val score = when {
                    identity.contains("product") || identity.contains("landingimage") -> 100
                    identity.contains("main") || identity.contains("hero") -> 80
                    identity.contains("gallery") || identity.contains("zoom") -> 70
                    attrs["itemprop"].equals("image", ignoreCase = true) -> 65
                    else -> 10
                } - if (excluded) 100 else 0

                listOf("data-old-hires", "data-zoom-image", "data-large-image", "data-src",
                    "data-lazy-src", "src").forEach { key ->
                    attrs[key]?.let { scoredHtmlImages.add(score to it) }
                }
                val srcset = attrs["srcset"] ?: attrs["data-srcset"]
                if (!srcset.isNullOrBlank()) {
                    val largest = srcset.split(",")
                        .map { it.trim().substringBeforeLast(" ").trim() }
                        .lastOrNull { it.isNotBlank() }
                    largest?.let { scoredHtmlImages.add((score + 5) to it) }
                }
            }
            scoredHtmlImages.sortedByDescending { it.first }.forEach { imageCandidates.add(it.second) }

            // Download candidate images natively instead of asking WebView to hotlink
            // retailer CDNs. Many stores require a User-Agent and product-page Referer.
            val pageUrl = connection.url.toString()
            val imageUrl = imageCandidates.asSequence()
                .mapNotNull { resolveImage(it) }
                .distinct()
                .take(12)
                .mapNotNull { candidate -> downloadProductImageDataUrl(candidate, pageUrl) }
                .firstOrNull()

            // Prefer a Product's own Offer data. Generic page metadata often contains
            // unrelated values (shipping, discounts, or recommendation prices).
            val itempropPrice = Regex(
                """<(?:meta|[^ >]+)\b[^>]*itemprop\s*=\s*["']price["'][^>]*(?:content|value)\s*=\s*["']([^"']+)["'][^>]*>""",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1)
            val itempropCurrency = Regex(
                """<(?:meta|[^ >]+)\b[^>]*itemprop\s*=\s*["']priceCurrency["'][^>]*(?:content|value)\s*=\s*["']([^"']+)["'][^>]*>""",
                RegexOption.IGNORE_CASE
            ).find(html)?.groupValues?.getOrNull(1)
            val metaPrice = clean(metaValue("product:price:amount", "og:price:amount", "price", "price:amount"))
            val selectedStructuredPrice = structuredPrices.firstOrNull()
            val price = selectedStructuredPrice?.first ?: clean(itempropPrice) ?: metaPrice
            val currency = selectedStructuredPrice?.second?.takeIf { it.isNotBlank() }
                ?: clean(itempropCurrency)
                ?: clean(metaValue("product:price:currency", "og:price:currency", "priceCurrency"))
            return JSONObject()
                .put("ok", true)
                .put("title", title ?: JSONObject.NULL)
                .put("imageUrl", imageUrl ?: JSONObject.NULL)
                .put("currentPrice", price ?: JSONObject.NULL)
                .put("currency", currency ?: JSONObject.NULL)
                .put("finalUrl", connection.url.toString())
        } finally {
            connection.disconnect()
        }
    }

    private fun downloadProductImageDataUrl(rawImageUrl: String, pageUrl: String): String? {
        var imageUrl = URL(rawImageUrl)
        var connection: HttpURLConnection? = null
        try {
            require(imageUrl.protocol == "https" || imageUrl.protocol == "http")
            fun requirePublicHost(host: String) {
                val addresses = InetAddress.getAllByName(host)
                require(addresses.isNotEmpty() && addresses.all { address ->
                    !address.isAnyLocalAddress && !address.isLoopbackAddress &&
                        !address.isLinkLocalAddress && !address.isSiteLocalAddress &&
                        !address.isMulticastAddress
                }) { "Product image host is not public." }
            }
            requirePublicHost(imageUrl.host)
            connection = (imageUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 7000
                readTimeout = 9000
                instanceFollowRedirects = true
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                )
                setRequestProperty("Referer", pageUrl)
                setRequestProperty("Accept", "image/avif,image/webp,image/apng,image/svg+xml,image/*,*/*;q=0.8")
            }
            val status = connection.responseCode
            if (status !in 200..299) return null
            requirePublicHost(connection.url.host)
            val contentType = connection.contentType.orEmpty().lowercase(Locale.ROOT)
            if (!contentType.startsWith("image/") || contentType.contains("svg")) return null
            val declaredLength = connection.contentLengthLong
            if (declaredLength > 8L * 1024L * 1024L) return null
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count <= 0) break
                    total += count
                    if (total > 8 * 1024 * 1024) return null
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            }
            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
            val maxDimension = 1000
            val scale = minOf(1.0, maxDimension.toDouble() / maxOf(decoded.width, decoded.height))
            val bitmap = if (scale < 1.0) {
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true
                ).also { if (it !== decoded) decoded.recycle() }
            } else decoded
            val output = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, output)
            bitmap.recycle()
            val compressed = output.toByteArray()
            if (compressed.isEmpty() || compressed.size > 900 * 1024) return null
            return "data:image/jpeg;base64," + Base64.encodeToString(compressed, Base64.NO_WRAP)
        } catch (error: Exception) {
            Log.w("DropbuyImage", "Could not download candidate product image", error)
            return null
        } finally {
            connection?.disconnect()
        }
    }

    private fun dispatchCityError(message: String) {
        if (!::webView.isInitialized) return
        val detail = JSONObject().put("message", message).toString()
        webView.post {
            webView.evaluateJavascript(
                "window.dispatchEvent(new CustomEvent('remindo-city-error',{detail:$detail}));",
                null
            )
        }
    }

    private fun dispatchDetectedCity(city: String) {
        if (!::webView.isInitialized) return
        val detail = JSONObject().put("city", city).toString()
        webView.post {
            webView.evaluateJavascript(
                "window.dispatchEvent(new CustomEvent('remindo-city-detected',{detail:$detail}));",
                null
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun fetchCurrentCity() {
        try {
            val manager = getSystemService(LocationManager::class.java)
            val fineGranted = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            val criteria = Criteria().apply {
                accuracy = if (fineGranted) Criteria.ACCURACY_FINE else Criteria.ACCURACY_COARSE
                isCostAllowed = true
            }
            val preferredProvider = if (fineGranted) {
                LocationManager.GPS_PROVIDER
            } else {
                LocationManager.NETWORK_PROVIDER
            }
            val provider = if (manager.isProviderEnabled(preferredProvider)) {
                preferredProvider
            } else {
                manager.getBestProvider(criteria, true)
            }
            if (provider == null) {
                dispatchCityError("Turn on device location and try again.")
                return
            }

            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    try { manager.removeUpdates(this) } catch (_: Exception) {}
                    Thread {
                        try {
                            val addresses = Geocoder(this@MainActivity, Locale.getDefault())
                                .getFromLocation(location.latitude, location.longitude, 1)
                            val district = addresses?.firstOrNull()?.subAdminArea?.trim()
                            runOnUiThread {
                                if (!district.isNullOrBlank()) {
                                    dispatchDetectedCity(district)
                                } else {
                                    dispatchCityError("Your district could not be identified from this location. Please enter your district manually.")
                                }
                            }
                        } catch (_: Exception) {
                            runOnUiThread {
                                dispatchCityError("Your district could not be identified. Please enter it manually.")
                            }
                        }
                    }.start()
                }

                override fun onProviderDisabled(providerName: String) {
                    dispatchCityError("Turn on device location and try again.")
                }
            }
            manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
        } catch (_: SecurityException) {
            dispatchCityError("Location permission is required to detect your district.")
        } catch (_: Exception) {
            dispatchCityError("Unable to detect your district. Please enter it manually.")
        }
    }

    private fun notifyPermissionStatusChanged() {
        if (!::webView.isInitialized) return
        webView.post {
            webView.evaluateJavascript("window.dispatchEvent(new Event('remindo-permissions-updated'))", null)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 913 || requestCode == 914) notifyPermissionStatusChanged()
        if (requestCode == 915) {
            val granted = grantResults.any { it == android.content.pm.PackageManager.PERMISSION_GRANTED }
            if (granted && waitingForCityPermission) fetchCurrentCity()
            else dispatchCityError("Location permission was not granted. You can enter your district manually.")
            waitingForCityPermission = false
        }
    }

    override fun onDestroy() {
        productPreviewWebView?.let { preview ->
            (preview.parent as? FrameLayout)?.removeView(preview)
            preview.stopLoading()
            preview.destroy()
        }
        productPreviewWebView = null
        productPreviewRequestId = null
        if (::webView.isInitialized) {
            webView.removeJavascriptInterface("RemindoNative")
            webView.destroy()
        }
        webSpeechTts?.stop()
        webSpeechTts?.shutdown()
        webSpeechTts = null
        webSpeechTtsReady = false
        pendingWebSpeech = null
        super.onDestroy()
    }


    private fun isMaleEnglishVoice(voice: android.speech.tts.Voice): Boolean {
        val name = voice.name.lowercase(Locale.ROOT)
        val features = voice.features.orEmpty().joinToString(" ").lowercase(Locale.ROOT)
        val explicitMaleName = Regex("(^|[^a-z])(male|masculine|man|david|mark|james|daniel|guy|alex|tom|matthew)([^a-z]|$)")
            .containsMatchIn(name)
        val explicitMaleFeature = Regex("(^|[^a-z])(male|masculine)([^a-z]|$)")
            .containsMatchIn(features)
        val explicitlyFemale = Regex("(^|[^a-z])(female|feminine|woman)([^a-z]|$)")
            .containsMatchIn(name) || Regex("(^|[^a-z])(female|feminine)([^a-z]|$)")
            .containsMatchIn(features)
        return !explicitlyFemale && (explicitMaleName || explicitMaleFeature)
    }

    private fun orderedOfflineEnglishVoices(engine: TextToSpeech): List<android.speech.tts.Voice> {
        return engine.voices
            ?.filter { it.locale.language == "en" && !it.isNetworkConnectionRequired }
            ?.sortedWith(
                compareByDescending<android.speech.tts.Voice> { isMaleEnglishVoice(it) }
                    .thenByDescending { it.quality }
                    .thenByDescending { it.locale.country == "IN" }
                    .thenBy { it.name }
            )
            .orEmpty()
    }

    private fun configureWebSpeechEngine() {
        val engine = webSpeechTts ?: return
        val voices = orderedOfflineEnglishVoices(engine)
        val selected = voices.firstOrNull { isMaleEnglishVoice(it) }
        val requestedLocale = selected?.locale ?: Locale("en", "IN")
        var languageResult = engine.setLanguage(requestedLocale)
        if (languageResult == TextToSpeech.LANG_MISSING_DATA ||
            languageResult == TextToSpeech.LANG_NOT_SUPPORTED
        ) {
            languageResult = engine.setLanguage(Locale.ENGLISH)
        }
        // setLanguage can reset voice selection on some engines; set voice last.
        if (selected != null) {
            engine.voice = selected
            engine.setPitch(1.0f)
            Log.i("RemindoTTS", "Selected actual male web-speech voice: ${selected.name} (${selected.locale})")
        } else {
            engine.setPitch(0.88f)
            Log.e("RemindoTTS", "NO MALE OFFLINE ENGLISH VOICE FOUND. Available voices: ${voices.joinToString { "${it.name} [${it.locale}, features=${it.features}]" }}")
        }
        engine.setSpeechRate(0.96f)
        engine.setAudioAttributes(
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
        )
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {
                if (!utteranceId.isNullOrBlank()) dispatchWebSpeechEvent("start", utteranceId)
            }

            override fun onDone(utteranceId: String?) {
                if (!utteranceId.isNullOrBlank()) dispatchWebSpeechEvent("done", utteranceId)
            }

            override fun onError(utteranceId: String?) {
                if (!utteranceId.isNullOrBlank()) dispatchWebSpeechEvent("error", utteranceId)
            }

            override fun onStop(utteranceId: String?, interrupted: Boolean) {
                if (!utteranceId.isNullOrBlank()) dispatchWebSpeechEvent("stopped", utteranceId)
            }
        })
    }

    private fun initializeWebSpeechEngine() {
        if (webSpeechTts != null) return
        webSpeechTts = TextToSpeech(this) { status ->
            runOnUiThread {
                if (status == TextToSpeech.SUCCESS) {
                    webSpeechTtsReady = true
                    configureWebSpeechEngine()
                    val pending = pendingWebSpeech
                    pendingWebSpeech = null
                    if (pending != null) speakWithWebSpeechEngine(pending)
                } else {
                    webSpeechTtsReady = false
                    pendingWebSpeech?.let { dispatchWebSpeechEvent("error", it.utteranceId) }
                    pendingWebSpeech = null
                }
            }
        }
    }

    private fun dispatchWebSpeechEvent(type: String, utteranceId: String) {
        if (!::webView.isInitialized) return
        val detail = JSONObject().put("type", type).put("id", utteranceId).toString()
        runOnUiThread {
            if (::webView.isInitialized) {
                webView.evaluateJavascript(
                    "window.dispatchEvent(new CustomEvent('remindo-native-speech', { detail: $detail }));",
                    null
                )
            }
        }
    }

    private fun speakWithWebSpeechEngine(request: PendingWebSpeech) {
        val engine = webSpeechTts
        if (engine == null || !webSpeechTtsReady) {
            pendingWebSpeech = request
            return
        }
        engine.setSpeechRate(request.rate)
        engine.setPitch(request.pitch)
        val result = engine.speak(
            request.text,
            TextToSpeech.QUEUE_FLUSH,
            null,
            request.utteranceId
        )
        if (result == TextToSpeech.ERROR) {
            dispatchWebSpeechEvent("error", request.utteranceId)
        }
    }

    private fun stopWebSpeechEngine() {
        pendingWebSpeech = null
        runOnUiThread { webSpeechTts?.stop() }
    }

    private fun registerAccount(openSettings: Boolean) {
        try {
            val account = PhoneAccount.builder(accountHandle, "Call Reminder - Reminder Alerts")
                .setCapabilities(PhoneAccount.CAPABILITY_CALL_PROVIDER)
                .build()
            telecom.registerPhoneAccount(account)
            if (openSettings) openCallingAccountsSettings()
        } catch (error: Exception) {
            Toast.makeText(this, "Calling account setup error: ${error.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun openCallingAccountsSettings() {
        try {
            startActivity(Intent(TelecomManager.ACTION_CHANGE_PHONE_ACCOUNTS))
        } catch (_: Exception) {
            Toast.makeText(this, "Open Phone settings and find Calling Accounts.", Toast.LENGTH_LONG).show()
        }
    }

    private fun requestReminderCall(title: String, message: String): Boolean {
        return try {
            val extras = Bundle().apply {
                putString(ReminderConnectionService.EXTRA_REMINDER_TITLE, title.ifBlank { "Reminder" })
                putString(ReminderConnectionService.EXTRA_SPEECH_LANGUAGE, "en")
                putString(ReminderConnectionService.EXTRA_SPOKEN_MESSAGE, message)
            }
            telecom.addNewIncomingCall(accountHandle, extras)
            true
        } catch (error: Exception) {
            runOnUiThread {
                Toast.makeText(this, "Could not start reminder call: ${error.message}", Toast.LENGTH_LONG).show()
            }
            false
        }
    }

    inner class RemindoBridge {
        @JavascriptInterface
        fun requestCityLocation(): Boolean {
            runOnUiThread {
                val coarse = android.Manifest.permission.ACCESS_COARSE_LOCATION
                val fine = android.Manifest.permission.ACCESS_FINE_LOCATION
                val hasLocationPermission =
                    checkSelfPermission(coarse) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                    checkSelfPermission(fine) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (hasLocationPermission) {
                    fetchCurrentCity()
                } else {
                    waitingForCityPermission = true
                    requestPermissions(arrayOf(coarse, fine), 915)
                }
            }
            return true
        }


        @JavascriptInterface
        fun vibrateTap() {
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(28L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(28L)
                }
            } catch (_: Exception) {
                // Haptics are optional; never interrupt the button action.
            }
        }

        @JavascriptInterface
        fun setStatusBarBackground(colorHex: String) {
            val value = colorHex.trim()
            val showUniverseDust = value == "UNIVERSE_DUST"
            if (!showUniverseDust && !Regex("^#[0-9A-Fa-f]{6}$").matches(value)) return
            val color = if (showUniverseDust) android.graphics.Color.BLACK else {
                try { android.graphics.Color.parseColor(value) } catch (_: Exception) { return }
            }
            runOnUiThread {
                if (!::rootLayout.isInitialized) return@runOnUiThread
                if (showUniverseDust) {
                    val dustBitmap = try {
                        assets.open("www/assets/aistudio/black-universe-dust.png").use { stream ->
                            BitmapFactory.decodeStream(stream)
                        }
                    } catch (_: Exception) {
                        null
                    }
                    if (dustBitmap != null) {
                        // Draw the same universe-dust image behind the edge-to-edge
                        // status bar as well as the app root. The WebView is inset
                        // below the status bar, leaving this image visible at the top.
                        rootLayout.background = android.graphics.drawable.BitmapDrawable(resources, dustBitmap).apply {
                            gravity = android.view.Gravity.FILL
                        }
                        window.decorView.background = android.graphics.drawable.BitmapDrawable(resources, dustBitmap).apply {
                            gravity = android.view.Gravity.FILL
                        }
                        window.statusBarColor = android.graphics.Color.TRANSPARENT
                        // Keep the Android system navigation area transparent so
                        // the same universe-dust window background is visible behind it.
                        window.navigationBarColor = android.graphics.Color.TRANSPARENT
                        if (android.os.Build.VERSION.SDK_INT >= 28) {
                            window.navigationBarDividerColor = android.graphics.Color.TRANSPARENT
                        }
                        if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
                        WindowInsetsControllerCompat(window, window.decorView).apply {
                            isAppearanceLightStatusBars = false
                            isAppearanceLightNavigationBars = false
                        }
                    } else {
                        rootLayout.setBackgroundColor(android.graphics.Color.BLACK)
                        window.decorView.setBackgroundColor(android.graphics.Color.BLACK)
                        window.statusBarColor = android.graphics.Color.BLACK
                        window.navigationBarColor = android.graphics.Color.BLACK
                        WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars = false
                    }
                } else {
                    rootLayout.setBackgroundColor(color)
                    window.statusBarColor = color
                    window.navigationBarColor = color
                    if (android.os.Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
                    WindowInsetsControllerCompat(window, window.decorView).isAppearanceLightStatusBars =
                        android.graphics.Color.luminance(color) > 0.5f
                }
            }
        }

        @JavascriptInterface
        fun getRequiredPermissionStatus(): String {
            val phoneStateGranted = android.os.Build.VERSION.SDK_INT < 23 ||
                checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
            val notificationsGranted =
                android.os.Build.VERSION.SDK_INT < 33 ||
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
            val exactAlarmsGranted =
                android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S ||
                    (getSystemService(android.app.AlarmManager::class.java)?.canScheduleExactAlarms() == true)
            // The enabled-account list is the authoritative user-enabled
            // state for a call-provider account. Query it only after the
            // required runtime permission has been granted; getPhoneAccount()
            // can require a different phone-number permission on newer Android.
            val callingAccountEnabled = if (!phoneStateGranted) {
                false
            } else {
                try {
                    telecom.callCapablePhoneAccounts.contains(accountHandle)
                } catch (_: SecurityException) {
                    false
                } catch (_: Exception) {
                    false
                }
            }
            return JSONObject()
                .put("notifications", notificationsGranted)
                .put("exactAlarms", exactAlarmsGranted)
                .put("phoneState", phoneStateGranted)
                .put("callingAccount", callingAccountEnabled)
                .toString()
        }

        @JavascriptInterface
        fun requestNotificationPermission(): Boolean {
            runOnUiThread {
                if (android.os.Build.VERSION.SDK_INT < 33 ||
                    checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    notifyPermissionStatusChanged()
                    return@runOnUiThread
                }
                val prefs = getSharedPreferences("remindo_permission_setup", MODE_PRIVATE)
                if (!prefs.getBoolean("notification_prompt_attempted", false)) {
                    prefs.edit().putBoolean("notification_prompt_attempted", true).apply()
                    requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 913)
                } else {
                    try {
                        startActivity(
                            Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, packageName)
                        )
                    } catch (_: Exception) {
                        openApplicationSettings()
                    }
                }
            }
            return true
        }

        @JavascriptInterface
        fun requestPhoneStatePermission(): Boolean {
            runOnUiThread {
                if (android.os.Build.VERSION.SDK_INT < 23 ||
                    checkSelfPermission(android.Manifest.permission.READ_PHONE_STATE) ==
                    android.content.pm.PackageManager.PERMISSION_GRANTED
                ) {
                    notifyPermissionStatusChanged()
                } else {
                    requestPermissions(arrayOf(android.Manifest.permission.READ_PHONE_STATE), 914)
                }
            }
            return true
        }

        @JavascriptInterface
        fun openExactAlarmPermissionSettings(): Boolean {
            runOnUiThread {
                if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.S) {
                    notifyPermissionStatusChanged()
                    return@runOnUiThread
                }
                try {
                    startActivity(
                        Intent(
                            android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                            Uri.parse("package:$packageName")
                        )
                    )
                } catch (_: Exception) {
                    openApplicationSettings()
                }
            }
            return true
        }

        @JavascriptInterface
        fun openCallingAccountSetup(): Boolean {
            runOnUiThread { registerAccount(openSettings = true) }
            return true
        }

        private fun openApplicationSettings() {
            try {
                startActivity(
                    Intent(
                        android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:$packageName")
                    )
                )
            } catch (error: Exception) {
                android.util.Log.e("RemindoPermissions", "Could not open app settings", error)
            }
        }

        @JavascriptInterface
        fun getInstallIdentity(): String {
            val identity = InstallIdentity.get(this@MainActivity)
            return JSONObject()
                .put("installationId", identity.installationId)
                .put("firstInstalledAt", identity.firstInstalledAt)
                .put("appVersion", identity.appVersion)
                .put("storageScope", "this-device-installation")
                .toString()
        }

        @JavascriptInterface
        fun getReminders(): String = JSONArray().also { array ->
            ReminderStore.all(this@MainActivity).forEach { item ->
                array.put(JSONObject().apply {
                    put("id", item.id); put("title", item.title); put("timeMillis", item.timeMillis)
                    put("language", item.language); put("repeat", item.repeat); put("enabled", item.enabled)
                    put("description", item.description)
                    if (item.completedOccurrenceAt != null) put("completedOccurrenceAt", item.completedOccurrenceAt)
                    put("hiddenFromHome", item.hiddenFromHome)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceReminders(raw: String): String {
            return try {
                val old = ReminderStore.all(this@MainActivity)
                val parsed = JSONArray(raw)
                val next = mutableListOf<ReminderItem>()
                for (i in 0 until parsed.length()) {
                    val o = parsed.getJSONObject(i)
                    next.add(ReminderItem(
                        id = o.optString("id"),
                        title = o.optString("title"),
                        timeMillis = o.optLong("timeMillis"),
                        language = o.optString("language", "en"),
                        repeat = o.optString("repeat", "None"),
                        enabled = o.optBoolean("enabled", true),
                        description = o.optString("description", ""),
                        completedOccurrenceAt = if (o.has("completedOccurrenceAt") && !o.isNull("completedOccurrenceAt")) o.optLong("completedOccurrenceAt") else null,
                        hiddenFromHome = o.optBoolean("hiddenFromHome", false)
                    ))
                }
                ReminderStore.saveAll(this@MainActivity, next)
                old.filter { previous -> next.none { it.id == previous.id && it.enabled } }
                    .forEach { ReminderStore.cancel(this@MainActivity, it.id) }
                next.filter { it.enabled }.forEach { ReminderStore.schedule(this@MainActivity, it) }
                getReminders()
            } catch (error: Exception) {
                JSONObject().put("error", error.message ?: "Unable to save reminders").toString()
            }
        }

        @JavascriptInterface
        fun getTodos(): String = JSONArray().also { array ->
            TodoStore.all(this@MainActivity).forEach { item ->
                array.put(JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("completed", item.completed)
                    put("createdAt", item.createdAt)
                    if (item.dueAt != null) put("dueAt", item.dueAt)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceTodos(raw: String): String {
            return try {
                val parsed = JSONArray(raw)
                val normalized = JSONArray()
                for (i in 0 until parsed.length()) {
                    val item = parsed.getJSONObject(i)
                    val id = item.optString("id").trim()
                    val title = item.optString("title").trim()
                    if (id.isNotBlank() && title.isNotBlank()) {
                        normalized.put(JSONObject().apply {
                            put("id", id)
                            put("title", title)
                            put("completed", item.optBoolean("completed", false))
                            put("createdAt", item.optLong("createdAt", System.currentTimeMillis()))
                            if (item.has("dueAt") && !item.isNull("dueAt")) put("dueAt", item.optLong("dueAt"))
                        })
                    }
                }
                DurableJsonStore.write(this@MainActivity, "todos", normalized.toString())
                getTodos()
            } catch (error: Exception) {
                JSONObject().put("error", error.message ?: "Unable to save tasks").toString()
            }
        }

        @JavascriptInterface
        fun getAutomations(): String = JSONArray().also { array ->
            AutomationStore.all(this@MainActivity).forEach { item ->
                array.put(JSONObject().apply {
                    put("id", item.id); put("type", item.type); put("title", item.title)
                    put("city", item.city); put("hour", item.hour); put("minute", item.minute)
                    put("language", item.language); put("enabled", item.enabled)
                    put("category", item.category); put("subtitle", item.subtitle)
                    put("mealTiming", item.mealTiming)
                    put("days", JSONArray(item.days))
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceAutomations(raw: String): String {
            return try {
                val old = AutomationStore.all(this@MainActivity)
                val parsed = JSONArray(raw)
                val next = mutableListOf<AutomationItem>()
                for (i in 0 until parsed.length()) {
                    val o = parsed.getJSONObject(i)
                    val days = mutableListOf<Int>()
                    val dayArray = o.optJSONArray("days")
                    if (dayArray != null) for (j in 0 until dayArray.length()) {
                        val day = dayArray.optInt(j, -1)
                        if (day in 0..6 && day !in days) days.add(day)
                    }
                    next.add(AutomationItem(
                        id = o.optString("id"), type = o.optString("type", AutomationStore.TYPE_REMINDER),
                        title = o.optString("title"), city = o.optString("city"),
                        hour = o.optInt("hour", 8).coerceIn(0, 23),
                        minute = o.optInt("minute", 0).coerceIn(0, 59),
                        language = o.optString("language", "en"), enabled = o.optBoolean("enabled", true),
                        category = o.optString("category", "auto"),
                        subtitle = o.optString("subtitle", ""),
                        mealTiming = o.optString("mealTiming", ""),
                        days = days
                    ))
                }
                old.forEach { previous ->
                    if (next.none { it.id == previous.id }) AutomationStore.delete(this@MainActivity, previous.id)
                }
                next.forEach { AutomationStore.save(this@MainActivity, it) }
                getAutomations()
            } catch (error: Exception) {
                JSONObject().put("error", error.message ?: "Unable to save automations").toString()
            }
        }

        @JavascriptInterface
        fun getWeatherSettings(): String {
            val prefs = getSharedPreferences(WeatherAlarmReceiver.PREFS, MODE_PRIVATE)
            return JSONObject().put("city", prefs.getString(WeatherAlarmReceiver.KEY_CITY, "") ?: "")
                .put("language", prefs.getString(WeatherAlarmReceiver.KEY_LANGUAGE, "en") ?: "en")
                .put("enabled", prefs.getBoolean(WeatherAlarmReceiver.KEY_ENABLED, false)).toString()
        }

        @JavascriptInterface
        fun saveWeatherSettings(raw: String): String {
            return try {
                val o = JSONObject(raw)
                val city = o.optString("city", "").trim()
                val enabled = o.optBoolean("enabled", false)
                val prefs = getSharedPreferences(WeatherAlarmReceiver.PREFS, MODE_PRIVATE)
                prefs.edit().putString(WeatherAlarmReceiver.KEY_CITY, city)
                    .putString(WeatherAlarmReceiver.KEY_LANGUAGE, o.optString("language", "en"))
                    .putBoolean(WeatherAlarmReceiver.KEY_ENABLED, enabled).apply()
                if (enabled && city.isNotBlank()) WeatherAlarmReceiver.scheduleNext(this@MainActivity)
                else WeatherAlarmReceiver.cancelScheduled(this@MainActivity)
                getWeatherSettings()
            } catch (error: Exception) {
                JSONObject().put("error", error.message ?: "Unable to save weather settings").toString()
            }
        }

        @SuppressLint("MissingPermission")
        @JavascriptInterface
        fun isCallingAccountEnabled(): Boolean {
            return try {
                telecom.callCapablePhoneAccounts.contains(accountHandle)
            } catch (_: SecurityException) {
                // Some Android builds restrict this Telecom status query.
                // Treat unavailable Telecom status as not enabled.
                false
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun speakText(text: String, rate: Float, pitch: Float, utteranceId: String): Boolean {
            val cleanText = text.trim().take(4000)
            if (cleanText.isBlank()) return false
            val request = PendingWebSpeech(
                text = cleanText,
                rate = rate.coerceIn(0.5f, 2.0f),
                pitch = pitch.coerceIn(0.5f, 2.0f),
                utteranceId = utteranceId.ifBlank { "remindo-${System.currentTimeMillis()}" }.take(100)
            )
            runOnUiThread {
                if (!webSpeechTtsReady) {
                    pendingWebSpeech = request
                    initializeWebSpeechEngine()
                } else {
                    speakWithWebSpeechEngine(request)
                }
            }
            return true
        }

        @JavascriptInterface
        fun stopSpeech() {
            stopWebSpeechEngine()
        }

        @JavascriptInterface
        fun requestIncomingCall(title: String, spokenMessage: String): Boolean =
            requestReminderCall(title, spokenMessage)

        @JavascriptInterface
        fun testWeatherCall(city: String): Boolean {
            val trimmed = city.trim()
            if (trimmed.isBlank()) return false
            WeatherAlarmReceiver.fetchAndCall(this@MainActivity, trimmed, "en")
            return true
        }

        @JavascriptInterface
        fun fetchProductMetadata(url: String, requestId: String): Boolean {
            val safeRequestId = requestId.take(100)
            val cleanUrl = url.trim().take(4096)
            if (cleanUrl.isBlank() || safeRequestId.isBlank()) return false
            Thread {
                val result = try {
                    readProductMetadata(cleanUrl)
                } catch (error: Exception) {
                    JSONObject().put("ok", false)
                        .put("error", error.message ?: "Product details could not be detected.")
                }
                result.put("requestId", safeRequestId)
                val encoded = JSONObject.quote(result.toString())
                webView.post {
                    webView.evaluateJavascript(
                        "window.dispatchEvent(new CustomEvent('remindo-product-metadata',{detail:JSON.parse($encoded)}));",
                        null
                    )
                }
            }.start()
            return true
        }

        @JavascriptInterface
        fun openProductPreview(url: String, requestId: String): Boolean {
            val cleanUrl = url.trim().take(4096)
            val safeRequestId = requestId.trim().take(100)
            if (safeRequestId.isBlank()) return false
            return showProductPreview(cleanUrl, safeRequestId)
        }

        @JavascriptInterface
        fun getDropbuyProducts(): String {
            val array = JSONArray()
            DropbuyStore.all(this@MainActivity).forEach { item ->
                array.put(JSONObject().apply {
                    put("id", item.id)
                    put("url", item.url)
                    put("title", item.title)
                    put("imageUrl", item.imageUrl)
                    put("currentPrice", item.currentPrice)
                    put("currency", item.currency)
                    put("targetPrice", item.targetPrice)
                    put("checkIntervalMinutes", item.checkIntervalMinutes)
                    put("createdAt", item.createdAt)
                    put("lastCheckedAt", item.lastCheckedAt)
                    put("alerted", item.alerted)
                    put("lastCheckError", item.lastCheckError)
                })
            }
            return array.toString()
        }

        @JavascriptInterface
        fun replaceDropbuyProducts(raw: String): String {
            return DropbuyStore.replace(this@MainActivity, raw)
        }

        @JavascriptInterface
        fun getUserAccount(): String {
            // Migrate the previous SharedPreferences account exactly once.
            if (!DurableJsonStore.exists(this@MainActivity, "user-account")) {
                val legacy = getSharedPreferences("call_reminder_user_account", MODE_PRIVATE)
                val firstName = legacy.getString("first_name", "") ?: ""
                val phoneNumber = legacy.getString("phone_number", "") ?: ""
                val email = legacy.getString("email", "") ?: ""
                if (firstName.isNotBlank() && phoneNumber.isNotBlank() && email.isNotBlank()) {
                    val migrated = JSONObject()
                        .put("firstName", firstName.trim())
                        .put("phoneNumber", phoneNumber.trim())
                        .put("email", email.trim().lowercase(Locale.ROOT))
                        .put("createdAt", legacy.getLong("created_at", System.currentTimeMillis()))
                    DurableJsonStore.write(this@MainActivity, "user-account", migrated.toString())
                }
            }

            val raw = DurableJsonStore.read(this@MainActivity, "user-account", "")
            if (raw.isBlank()) return ""
            return try {
                val account = JSONObject(raw)
                val firstName = account.optString("firstName", "").trim()
                val phoneNumber = account.optString("phoneNumber", "").trim()
                val email = account.optString("email", "").trim().lowercase(Locale.ROOT)
                val city = account.optString("city", "").trim()
                if (firstName.isBlank() || phoneNumber.isBlank() || email.isBlank()) return ""
                JSONObject()
                    .put("firstName", firstName)
                    .put("phoneNumber", phoneNumber)
                    .put("email", email)
                    .put("city", city)
                    .put("createdAt", account.optLong("createdAt", System.currentTimeMillis()))
                    .toString()
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun saveUserAccount(raw: String): String {
            return try {
                val o = JSONObject(raw)
                val firstName = o.optString("firstName", "").trim()
                val phoneNumber = o.optString("phoneNumber", "").trim()
                val email = o.optString("email", "").trim().lowercase(Locale.ROOT)
                val city = o.optString("city", "").trim()
                require(firstName.isNotBlank() && phoneNumber.isNotBlank() && email.isNotBlank() && city.isNotBlank()) {
                    "Name, phone number, email and city are required"
                }
                val createdAt = o.optLong("createdAt", System.currentTimeMillis())
                val account = JSONObject()
                    .put("firstName", firstName)
                    .put("phoneNumber", phoneNumber)
                    .put("email", email)
                    .put("city", city)
                    .put("createdAt", createdAt)
                // AtomicFile + fsync: do not report account creation until committed.
                DurableJsonStore.write(this@MainActivity, "user-account", account.toString())
                getUserAccount()
            } catch (error: Exception) {
                JSONObject().put("error", error.message ?: "Unable to save user account").toString()
            }
        }
    }
}
