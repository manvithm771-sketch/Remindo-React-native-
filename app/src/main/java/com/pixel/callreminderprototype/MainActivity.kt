package com.pixel.callreminderprototype

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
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
import android.widget.LinearLayout
import android.widget.TextView
import android.view.Gravity
import android.view.View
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
    private var productPreviewActionBar: LinearLayout? = null
    private var productPreviewOriginalNavigationBarColor: Int? = null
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
            show(WindowInsetsCompat.Type.navigationBars())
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
            // Keep the app content below the status bar and above the visible
            // Android system navigation area. The root background remains visible
            // behind both system bars so each page can supply its matching colour/artwork.
            val topInset = insets.getInsets(WindowInsetsCompat.Type.statusBars()).top
            val bottomInset = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            val params = webView.layoutParams as FrameLayout.LayoutParams
            if (params.topMargin != topInset || params.bottomMargin != bottomInset) {
                params.topMargin = topInset
                params.bottomMargin = bottomInset
                params.height = FrameLayout.LayoutParams.MATCH_PARENT
                webView.layoutParams = params
            }
            insets
        }
        ViewCompat.requestApplyInsets(rootLayout)
        ReminderNotification.createChannel(this)
        DropbuyStore.scheduleAll(this)
        TodoStore.scheduleAll(this)
        initializeWebSpeechEngine()

        // Load the bundled app directly. Core Remindo screens and local storage work offline.
        webView.loadUrl("https://appassets.androidplatform.net/assets/www/index.html")
    }

    private fun showSystemNavigationBar() {
        WindowInsetsControllerCompat(window, window.decorView).apply {
            show(WindowInsetsCompat.Type.navigationBars())
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) showSystemNavigationBar()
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
            TodoStore.scheduleAll(this)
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
            val preview = productPreviewWebView
            val actionBar = productPreviewActionBar
            if (preview == null && actionBar == null) return@runOnUiThread

            if (preview != null) {
                rootLayout.removeView(preview)
                preview.stopLoading()
                preview.destroy()
            }
            actionBar?.let { rootLayout.removeView(it) }
            productPreviewWebView = null
            productPreviewActionBar = null
            productPreviewRequestId = null
            productPreviewOriginalNavigationBarColor?.let { window.navigationBarColor = it }
            productPreviewOriginalNavigationBarColor = null

            if (result != null && ::webView.isInitialized) {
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
                val topInset = ViewCompat.getRootWindowInsets(rootLayout)?.getInsets(WindowInsetsCompat.Type.statusBars())?.top ?: 0
                val panelHeight = dp(236)
                var chosenPrice = ""
                var currency = "₹"
                var priceLabel: TextView? = null
                var detectionStarted = false
                var pollProductDetection: ((WebView, Int, String, Int) -> Unit)? = null
                var continueWithSelectedPrice: (() -> Unit)? = null
                val cream = android.graphics.Color.rgb(235,228,202)
                val green = android.graphics.Color.rgb(50,171,91)
                val greenText = android.graphics.Color.rgb(10,44,24)
                val edge = android.graphics.Color.rgb(174,164,127)
                fun shape(color: Int, stroke: Int? = null, radius: Int = 14) = GradientDrawable().apply {
                    setColor(color); cornerRadius = dp(radius).toFloat()
                    if (stroke != null) setStroke(dp(2), stroke)
                }
                fun label(value: String, size: Float, color: Int, bold: Boolean = false) = TextView(this).apply {
                    text = value; textSize = size; setTextColor(color); gravity = Gravity.CENTER_VERTICAL
                    if (bold) setTypeface(null, Typeface.BOLD)
                }
                val preview = WebView(this).apply {
                    setBackgroundColor(android.graphics.Color.WHITE)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    android.webkit.CookieManager.getInstance().setAcceptCookie(true)
                    android.webkit.CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webChromeClient = WebChromeClient()
                    webViewClient = object : WebViewClient() {
                        override fun onPageFinished(view: WebView?, pageUrl: String?) {
                            super.onPageFinished(view, pageUrl)
                            val id = JSONObject.quote(requestId)
                            webView.post { webView.evaluateJavascript("window.dispatchEvent(new CustomEvent('remindo-product-preview-opened',{detail:{requestId:$id}}));", null) }
                            if (!detectionStarted) {
                                detectionStarted = true
                                view?.let { loadedView ->
                                    loadedView.postDelayed({ pollProductDetection?.invoke(loadedView, 0, "", 0) }, 500)
                                }
                            }
                        }
                        override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: android.webkit.WebResourceError?) {
                            super.onReceivedError(view, request, error)
                            if (request?.isForMainFrame == true) closeProductPreview(JSONObject().put("requestId",requestId).put("cancelled",true).put("error",error?.description?.toString() ?: "Network error"))
                        }
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                            val target = request?.url ?: return true
                            return target.scheme != "https" && target.scheme != "http"
                        }
                    }
                }
                val panel = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; setPadding(dp(18),dp(14),dp(18),dp(18))
                    background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,intArrayOf(android.graphics.Color.rgb(31,29,18),android.graphics.Color.rgb(13,13,10))).apply {
                        cornerRadii = floatArrayOf(dp(48).toFloat(),dp(48).toFloat(),dp(48).toFloat(),dp(48).toFloat(),0f,0f,0f,0f)
                        setStroke(dp(2),edge)
                    }
                    clipToOutline = true
                    elevation = dp(12).toFloat()
                }
                val handle = View(this).apply { background = shape(android.graphics.Color.rgb(105,101,79),null,20) }
                panel.addView(handle,LinearLayout.LayoutParams(dp(58),dp(5)).apply { gravity = Gravity.CENTER; bottomMargin = dp(16) })
                val priceCard = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16),dp(10),dp(16),dp(10))
                    background = shape(green,edge,18); isClickable = true
                }
                priceLabel = label("Checking product image and price…",16f,greenText,true)
                priceCard.addView(priceLabel,LinearLayout.LayoutParams(-1,dp(30)))
                panel.addView(priceCard,LinearLayout.LayoutParams(-1,dp(68)).apply { bottomMargin = dp(12) })

                val actionRow = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                }
                val cancelButton = label("CANCEL",14f,cream,true).apply {
                    gravity = Gravity.CENTER
                    background = shape(android.graphics.Color.rgb(33,31,24),edge,15)
                    isClickable = true
                    isFocusable = true
                }
                val continueButton = label("CONTINUE",14f,greenText,true).apply {
                    gravity = Gravity.CENTER
                    background = shape(green,edge,15)
                    isClickable = true
                    isFocusable = true
                }
                actionRow.addView(cancelButton,LinearLayout.LayoutParams(0,dp(54),1f).apply { rightMargin = dp(6) })
                actionRow.addView(continueButton,LinearLayout.LayoutParams(0,dp(54),1f).apply { leftMargin = dp(6) })

                var detectedImageUrl = ""
                var detectedProductTitle = ""
                var detectedShopName = ""
                var detectionFinished = false
                pollProductDetection = fun(target: WebView, attempt: Int, previousSignature: String, stableReads: Int) {
                    if (productPreviewWebView !== target || detectionFinished) return
                    if (attempt >= 18) {
                        priceLabel?.text = "Could not verify image and price"
                        continueButton.text = "RETRY DETECTION"
                        continueButton.isEnabled = true
                        continueButton.setOnClickListener {
                            detectionFinished = false
                            detectionStarted = true
                            chosenPrice = ""
                            detectedImageUrl = ""
                            detectedProductTitle = ""
                            detectedShopName = ""
                            continueButton.isEnabled = false
                            continueButton.text = "DETECTING…"
                            priceLabel?.text = "Checking product image and price…"
                            pollProductDetection?.invoke(target, 0, "", 0)
                        }
                        return
                    }
                    target.evaluateJavascript(PRODUCT_PREVIEW_DATA_SCRIPT) { raw ->
                        try {
                            val decoded = org.json.JSONTokener(raw ?: "null").nextValue() as? String
                            val data = if (decoded.isNullOrBlank()) JSONObject() else JSONObject(decoded)
                            val amount = data.optString("price", "").trim()
                            val image = data.optString("image", "").trim()
                            val title = data.optString("title", "").trim()
                            val shopName = data.optString("shopName", "").trim()
                            val validAmount = amount.toBigDecimalOrNull()?.let { it > java.math.BigDecimal.ZERO } == true
                            val validImage = image.startsWith("https://") || image.startsWith("http://")
                            val signature = if (validAmount && validImage && title.isNotBlank() && shopName.isNotBlank()) "$amount|$image|$title|$shopName|${data.optString("currency", "")}" else ""
                            val nextStable = if (signature.isNotBlank() && signature == previousSignature) stableReads + 1 else if (signature.isNotBlank()) 1 else 0
                            if (validAmount && validImage && nextStable >= 2) {
                                chosenPrice = amount
                                currency = data.optString("currency", "₹").ifBlank { "₹" }
                                detectedImageUrl = image
                                detectedProductTitle = title
                                detectedShopName = shopName
                                detectionFinished = true
                                priceLabel?.text = "$currency$chosenPrice  •  Image verified"
                                continueButton.text = "CONTINUE"
                                continueButton.isEnabled = true
                                continueButton.setOnClickListener { continueWithSelectedPrice?.invoke() }
                            } else {
                                priceLabel?.text = when {
                                    validAmount && !validImage -> "Price found — locating product image…"
                                    !validAmount && validImage -> "Image found — locating selling price…"
                                    else -> "Checking product image and price…"
                                }
                                continueButton.text = "DETECTING…"
                                continueButton.isEnabled = false
                                target.postDelayed({ pollProductDetection?.invoke(target, attempt + 1, signature, nextStable) }, 700)
                            }
                        } catch (_: Exception) {
                            target.postDelayed({ pollProductDetection?.invoke(target, attempt + 1, "", 0) }, 700)
                        }
                    }
                }

                continueWithSelectedPrice = continueAction@{
                    val amount = chosenPrice
                    if (!detectionFinished || amount.toBigDecimalOrNull()?.let { it > java.math.BigDecimal.ZERO } != true || detectedImageUrl.isBlank()) {
                        Toast.makeText(this@MainActivity,"Wait until the product image and selling price are verified",Toast.LENGTH_SHORT).show()
                        return@continueAction
                    }
                    val current = productPreviewWebView ?: return@continueAction
                    continueButton.isEnabled = false
                    continueButton.text = "PLEASE WAIT…"
                    val candidates = JSONArray().put(detectedImageUrl)
                    val result = JSONObject().put("requestId",requestId).put("cancelled",false)
                        .put("url",current.url ?: rawUrl).put("title", detectedProductTitle)
                        .put("shopName", detectedShopName)
                        .put("imageUrl",detectedImageUrl).put("imageUrls",candidates)
                        .put("currentPrice",amount).put("currency",currency)
                    closeProductPreview(result)
                }

                cancelButton.setOnClickListener {
                    closeProductPreview(JSONObject().put("requestId",requestId).put("cancelled",true))
                }
                continueButton.text = "DETECTING…"
                continueButton.isEnabled = false
                continueButton.setOnClickListener { continueWithSelectedPrice?.invoke() }
                panel.addView(actionRow,LinearLayout.LayoutParams(-1,dp(54)).apply { topMargin = dp(2) })
                productPreviewWebView = preview
                productPreviewActionBar = panel
                rootLayout.setBackgroundColor(android.graphics.Color.rgb(31,29,18))
                if (productPreviewOriginalNavigationBarColor == null) {
                    productPreviewOriginalNavigationBarColor = window.navigationBarColor
                }
                window.navigationBarColor = android.graphics.Color.rgb(13,13,10)
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                    window.isNavigationBarContrastEnforced = false
                }
                rootLayout.addView(preview,FrameLayout.LayoutParams(-1,-1).apply { topMargin = topInset; bottomMargin = panelHeight })
                rootLayout.addView(panel,FrameLayout.LayoutParams(-1,panelHeight,Gravity.BOTTOM))
                preview.loadUrl(uri.toString())
            } catch (error: Exception) {
                productPreviewWebView?.let { rootLayout.removeView(it); it.destroy() }
                productPreviewActionBar?.let { rootLayout.removeView(it) }
                productPreviewWebView = null; productPreviewActionBar = null; productPreviewRequestId = null
                val encodedRequestId = JSONObject.quote(requestId)
                val encodedMessage = JSONObject.quote(error.message ?: "Android could not display the website.")
                webView.evaluateJavascript("window.dispatchEvent(new CustomEvent('remindo-product-preview-open-error',{detail:{requestId:$encodedRequestId,error:$encodedMessage}}));",null)
            }
        }
        return true
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).toInt()

    private val PRODUCT_PREVIEW_DATA_SCRIPT = """
        (function () {
          function meta(names) {
            for (var i = 0; i < names.length; i++) {
              var nodes = document.querySelectorAll('meta[property="' + names[i] + '"],meta[name="' + names[i] + '"]');
              for (var j = 0; j < nodes.length; j++) {
                var value = (nodes[j].getAttribute('content') || '').trim();
                if (value) return value;
              }
            }
            return '';
          }
          function cleanPrice(value) {
            if (value == null) return '';
            var text = String(value).replace(/\u00a0/g, ' ').trim();
            var match = text.match(/(?:₹|Rs\.?|INR|\$|USD|€|EUR|£|GBP)?\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?/i);
            return match ? match[0].replace(/\s+/g, ' ').trim() : '';
          }
          function visible(node) {
            if (!node) return false;
            var style = window.getComputedStyle(node);
            var rect = node.getBoundingClientRect();
            return style.display !== 'none' && style.visibility !== 'hidden' && Number(style.opacity || 1) > 0 && rect.width > 0 && rect.height > 0;
          }
          // Prefer the actual product heading/structured product name over social titles,
          // which commonly append the retailer name or describe a campaign page.
          var headingNode = document.querySelector('h1,[itemprop="name"],[data-testid*="product-title"],[class*="product-title"]');
          var structuredProduct = null;
          function findProduct(value, depth) {
            if (!value || depth > 5) return null;
            if (Array.isArray(value)) {
              for (var ai = 0; ai < value.length; ai++) { var foundArray = findProduct(value[ai], depth + 1); if (foundArray) return foundArray; }
              return null;
            }
            if (typeof value !== 'object') return null;
            var type = value['@type'];
            if ((type === 'Product' || (Array.isArray(type) && type.indexOf('Product') >= 0)) && (value.name || value.image)) return value;
            if (value['@graph']) { var graph = findProduct(value['@graph'], depth + 1); if (graph) return graph; }
            return null;
          }
          Array.prototype.forEach.call(document.querySelectorAll('script[type="application/ld+json"]'), function (node) {
            if (structuredProduct) return;
            try { structuredProduct = findProduct(JSON.parse(node.textContent || ''), 0); } catch (_) {}
          });
          var headingTitle = headingNode && (headingNode.innerText || headingNode.textContent) ? String(headingNode.innerText || headingNode.textContent).trim() : '';
          var title = headingTitle || (structuredProduct && typeof structuredProduct.name === 'string' ? structuredProduct.name.trim() : '') || meta(['og:title','twitter:title']) || document.title || '';
          title = String(title).replace(/\\s+/g, ' ').trim();
          // Never use the broad Amazon right column as the product root: it can include
          // sponsored and recommendation modules. Keep the primary detail/gallery roots.
          var productRegion = null;
          var productRegionSelectors = [
            '#dp-container','#ppd','#centerCol','[data-testid="product-detail"]',
            '[data-testid*="product-detail"]','[itemtype*="Product"]',
            '.product-detail','.product-info','.pdp-details','.product__info-container','main'
          ];
          for (var pr = 0; pr < productRegionSelectors.length && !productRegion; pr++) {
            productRegion = document.querySelector(productRegionSelectors[pr]);
          }
          if (!productRegion && headingNode) {
            productRegion = headingNode.closest('[itemtype*="Product"],[data-testid*="product"],.product-detail,.product-info,.pdp-details,.product__info-container,main');
          }
          var imageCandidates = [];
          function addImageCandidate(value, score) {
            if (!value || typeof value !== 'string') return;
            var resolved = '';
            try { resolved = new URL(value.trim(), location.href).href; } catch (_) { return; }
            if (!/^https?:/i.test(resolved) || /\\.(svg|gif)(?:[?#]|$)/i.test(resolved)) return;
            var existing = imageCandidates.find(function (entry) { return entry.url === resolved; });
            if (existing) { existing.score = Math.max(existing.score, score || 0); return; }
            imageCandidates.push({ url: resolved, score: score || 0 });
          }
          function nodeContext(node) {
            var parts = [];
            var current = node;
            for (var depth = 0; current && depth < 5; depth++, current = current.parentElement) {
              parts.push(String(current.id || ''), String(current.className || ''), String(current.getAttribute && (current.getAttribute('aria-label') || current.getAttribute('data-testid')) || ''));
            }
            return parts.join(' ').toLowerCase();
          }
          function excludedImage(img) {
            var context = nodeContext(img);
            var alt = String(img.alt || '').toLowerCase();
            return /recommend|related|also[-_ ]?view|sponsored|advert|\\bad\\b|banner|logo|brand[-_ ]?logo|review|rating|avatar|payment|badge|thumbnail|upsell|cross[-_ ]?sell|recently[-_ ]?viewed/.test(context) ||
              /logo|icon|avatar|banner|sprite|payment|badge|recommend|related|review|thumbnail/.test(alt);
          }
          var primaryImageSelectors = [
            '#landingImage','#imgTagWrapperId img','#main-image-container img','#imageBlock img',
            '[data-testid="product-image"] img','[data-testid*="product-image"] img',
            '[data-testid*="image-gallery"] img','[data-product-media] img','.product__media img',
            '.product-gallery img','.pdp-image img','.CXW8mj img','.DByuf4 img',
            'img[itemprop="image"]','#product-zoom img','.swiper-slide-active img'
          ];
          primaryImageSelectors.forEach(function (selector, selectorIndex) {
            Array.prototype.forEach.call(document.querySelectorAll(selector), function (img) {
              if (!visible(img) || !img.complete || img.naturalWidth < 160 || img.naturalHeight < 160 || excludedImage(img)) return;
              var rect = img.getBoundingClientRect();
              var score = 1000 - selectorIndex * 12 + Math.min(rect.width * rect.height, 500000) / 5000;
              if (productRegion && productRegion.contains(img)) score += 220;
              addImageCandidate(img.currentSrc || img.src || img.getAttribute('data-zoom-image') || img.getAttribute('data-src') || img.getAttribute('data-original'), score);
            });
          });
          Array.prototype.forEach.call(document.images || [], function (img) {
            if (!visible(img) || !img.complete || img.naturalWidth < 160 || img.naturalHeight < 160 || excludedImage(img)) return;
            var rect = img.getBoundingClientRect();
            var width = Math.max(rect.width, img.naturalWidth || 0);
            var height = Math.max(rect.height, img.naturalHeight || 0);
            if (width < 160 || height < 160) return;
            var context = nodeContext(img);
            var alt = String(img.alt || img.title || '').toLowerCase();
            var score = 100 + Math.min(rect.width, 700) / 4 + Math.min(rect.height, 700) / 5;
            if (productRegion && productRegion.contains(img)) score += 300;
            if (/product|gallery|pdp|main[-_ ]?image|hero|zoom|carousel|media/.test(context)) score += 160;
            if (/thumb|thumbnail|recommend|related/.test(context)) score -= 260;
            if (title && alt && title.toLowerCase().split(/\\s+/).filter(function (word) { return word.length > 3 && alt.indexOf(word) >= 0; }).length >= 2) score += 130;
            if (rect.top > window.innerHeight * 1.8) score -= 120;
            if (rect.width > 0 && rect.height > 0) score += 30;
            addImageCandidate(img.currentSrc || img.src || img.getAttribute('data-zoom-image') || img.getAttribute('data-src') || img.getAttribute('data-original'), score);
          });
          // Use Product JSON-LD image only when the page exposes no loaded gallery image.
          if (imageCandidates.length === 0 && structuredProduct && structuredProduct.image) {
            var schemaImages = Array.isArray(structuredProduct.image) ? structuredProduct.image : [structuredProduct.image];
            schemaImages.forEach(function (schemaImage) {
              var schemaUrl = typeof schemaImage === 'string' ? schemaImage : (schemaImage && (schemaImage.url || schemaImage.contentUrl));
              addImageCandidate(schemaUrl, 500);
            });
          }
          imageCandidates.sort(function (a, b) { return b.score - a.score; });
          imageCandidates = imageCandidates.slice(0, 6).map(function (entry) { return entry.url; });
          var image = imageCandidates[0] || '';
          var shopName = meta(['og:site_name','application-name']);
          if (!shopName) {
            var hostParts = location.hostname.replace(/^www\\./i, '').split('.');
            var compoundSuffix = hostParts.slice(-2).join('.');
            var storeLabelIndex = /^(co|com|net|org|gov|ac)\\.(in|uk|au|nz|sg|za|br|mx|jp|kr)$/i.test(compoundSuffix) ? hostParts.length - 3 : hostParts.length - 2;
            shopName = hostParts.length > 1 ? hostParts[Math.max(0, storeLabelIndex)].replace(/[-_]/g, ' ').replace(/\\b\\w/g, function (letter) { return letter.toUpperCase(); }) : location.hostname;
          }

          // Read the live, visible selling-price element from the product details area.
          // Do not use generic page metadata or aggregate JSON-LD prices: those frequently
          // describe another variant, MRP, or a non-visible offer.
          var price = '';
          var currency = '';
          var source = '';
          var priceSelectors = [
            '[data-testid="product-price"]','[data-testid="price"]',
            '[itemprop="price"][content]',
            '#corePriceDisplay_mobile_feature_div .a-price:not(.a-text-price) .a-offscreen',
            '#corePriceDisplay_mobile_feature_div .a-price:not(.a-text-price)',
            '#apex_mobile .a-price:not(.a-text-price) .a-offscreen',
            '#apex_mobile .a-price:not(.a-text-price)',
            '#corePriceDisplay_desktop_feature_div .a-price:not(.a-text-price) .a-offscreen',
            '#corePriceDisplay_desktop_feature_div .a-price:not(.a-text-price)',
            '#corePrice_feature_div .a-price:not(.a-text-price) .a-offscreen',
            '#corePrice_feature_div .a-price:not(.a-text-price)',
            '#apex_desktop .a-price:not(.a-text-price) .a-offscreen',
            '#apex_desktop .a-price:not(.a-text-price)',
            '#apexPriceToPay .a-offscreen','#apexPriceToPay .a-price:not(.a-text-price)',
            '.apexPriceToPay .a-offscreen','.a-price:not(.a-text-price) .a-offscreen',
            '.priceToPay .a-offscreen','#priceblock_dealprice','#priceblock_ourprice',
            '.a-price:not(.a-text-price) .a-offscreen',
            '.Nx9bqj.CxhGGd','._30jeq3._16Jk6d',
            '.pdp-price .selling-price','.pdp-price strong',
            '.price__current','.price-item--sale','.product__price .price',
            '.product-price .current-price','.selling-price','[data-product-price]'
          ];
          function priceNodeIsExcluded(node) {
            var cls = '';
            var cur = node;
            for (var depth = 0; cur && depth < 4; depth++, cur = cur.parentElement) {
              cls += ' ' + String(cur.className || '') + ' ' + String(cur.id || '');
            }
            return /mrp|list-price|old-price|was-price|compare-at|strike|emi|installment|saving|discount|related|recommend|cross-sell/i.test(cls) ||
              !!node.closest('del,s, strike,[aria-label*="MRP" i]');
          }
          function parseVisiblePrice(node) {
            // Amazon's .a-offscreen price text is intentionally visually hidden for
            // accessibility. Accept it only when its enclosing current-price block
            // is visible; requiring the text node itself to be visible rejects valid
            // Amazon mobile prices.
            var amazonPriceBlock = node.matches('.a-offscreen') ? node.closest('.a-price:not(.a-text-price)') : null;
            var visiblePriceContainer = amazonPriceBlock || node;
            if ((!visible(node) && !(amazonPriceBlock && visible(amazonPriceBlock))) || priceNodeIsExcluded(node) ||
                (amazonPriceBlock && priceNodeIsExcluded(amazonPriceBlock))) return null;
            var raw = node.getAttribute('content') || node.getAttribute('data-price') ||
              node.getAttribute('aria-label') || node.innerText || node.textContent || '';
            if (!raw && amazonPriceBlock) raw = amazonPriceBlock.innerText || amazonPriceBlock.textContent || '';
            raw = String(raw).replace(/\u00a0/g, ' ').trim();
            if (!/(₹|Rs\.?|INR|\$|USD|€|EUR|£|GBP)/i.test(raw) && !/^\s*[0-9][0-9,.]*\s*$/.test(raw)) return null;
            var match = raw.match(/(?:₹|Rs\.?|INR|\$|USD|€|EUR|£|GBP)?\s*[0-9][0-9,]*(?:\.[0-9]{1,2})?/i);
            if (!match) return null;
            var amount = match[0].replace(/\s+/g, ' ').trim();
            var parentText = String((node.parentElement && node.parentElement.innerText) || '').toLowerCase();
            if (/emi|per month|save |you save|cashback|coupon|mrp|list price|was /.test(parentText) &&
                !/selling|deal price|sale price|current price/.test(parentText)) return null;
            return { text: amount, node: node };
          }
          var bestPrice = null;
          // Search Amazon's dedicated current-price containers first. The general
          // product region can also contain sponsored/recommended products.
          var amazonPriceRoot = document.querySelector(
            '#corePriceDisplay_mobile_feature_div, #apex_mobile, #corePrice_feature_div, #corePriceDisplay_desktop_feature_div, #apex_desktop, #apexPriceToPay'
          );
          var priceSearchRoot = amazonPriceRoot || productRegion || document;
          for (var i = 0; i < priceSelectors.length; i++) {
            var priceNodes = priceSearchRoot.querySelectorAll(priceSelectors[i]);
            for (var j = 0; j < priceNodes.length; j++) {
              var candidate = parseVisiblePrice(priceNodes[j]);
              if (!candidate) continue;
              bestPrice = candidate;
              break;
            }
            if (bestPrice) break;
          }

          if (bestPrice) {
            price = bestPrice.text;
            source = 'visible-product-selling-price';
          }

          var fullPrice = price;
          var symbolMatch = fullPrice.match(/^(₹|Rs\.?|INR|\$|USD|€|EUR|£|GBP)\s*/i);
          if (symbolMatch) {
            var token = symbolMatch[1].toUpperCase();
            currency = token === 'INR' || token.indexOf('RS') === 0 ? '₹' :
              token === 'USD' ? '$' : token === 'EUR' ? '€' : token === 'GBP' ? '£' : symbolMatch[1];
            price = fullPrice.slice(symbolMatch[0].length).trim();
          }
          var numericPrice = price.replace(/,/g, '');
          var validAmount = /^\d+(?:\.\d{1,2})?$/.test(numericPrice) && Number(numericPrice) > 0;
          if (!currency) {
            var schemaOffers = structuredProduct && structuredProduct.offers;
            if (Array.isArray(schemaOffers)) schemaOffers = schemaOffers[0];
            var schemaCurrency = schemaOffers && typeof schemaOffers.priceCurrency === 'string' ? schemaOffers.priceCurrency : '';
            var currencyCode = String(schemaCurrency || meta(['product:price:currency','og:price:currency','priceCurrency']) || '').toUpperCase();
            var dollar = String.fromCharCode(36);
            var currencySymbols = { INR:'₹', USD:dollar, EUR:'€', GBP:'£', JPY:'¥', CNY:'¥', AUD:'A' + dollar, CAD:'C' + dollar, SGD:'S' + dollar, AED:'د.إ', SAR:'﷼', NZD:'NZ' + dollar, CHF:'CHF', KRW:'₩', BRL:'R' + dollar, MXN:'MX' + dollar, ZAR:'R' };
            currency = currencySymbols[currencyCode] || currencyCode;
          }
          return JSON.stringify({
            title:title || '',
            shopName:shopName || '',
            image:image || '',
            images:imageCandidates,
            price:validAmount ? numericPrice : '',
            currency:currency || '',
            priceSource:source || '',
            imageVerified:!!image,
            priceVerified:!!validAmount
          });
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
        fun vibrateAddSuccess() {
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(2000L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(2000L)
                }
            } catch (_: Exception) {
                // Haptics are optional; never interrupt the add action.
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
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = android.graphics.Color.luminance(color) > 0.5f
                        isAppearanceLightNavigationBars = android.graphics.Color.luminance(color) > 0.5f
                    }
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
                    put("hasTime", item.hasTime)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceTodos(raw: String): String {
            return try {
                val oldTodos = TodoStore.all(this@MainActivity)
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
                            put("hasTime", item.optBoolean("hasTime", false))
                        })
                    }
                }
                DurableJsonStore.write(this@MainActivity, "todos", normalized.toString())
                oldTodos.forEach { TodoStore.cancel(this@MainActivity, it.id) }
                TodoStore.scheduleAll(this@MainActivity)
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
        fun openExternalLink(rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false

            val openIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            return try {
                runOnUiThread {
                    try {
                        if (openIntent.resolveActivity(packageManager) != null) {
                            startActivity(openIntent)
                        } else {
                            Toast.makeText(this@MainActivity, "No browser is available to open this link.", Toast.LENGTH_LONG).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open this product link.", Toast.LENGTH_LONG).show()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun shareProduct(title: String, text: String, rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false
            val shareText = text.trim().ifBlank { uri.toString() }
            return try {
                runOnUiThread {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title.take(200))
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Share product"))
                }
                true
            } catch (_: Exception) { false }
        }
        @JavascriptInterface
        fun getDropbuyProducts(): String {
            val array = JSONArray()
            DropbuyStore.all(this@MainActivity).forEach { item ->
                array.put(JSONObject().apply {
                    put("id", item.id)
                    put("url", item.url)
                    put("title", item.title)
                    put("storeName", item.storeName)
                    put("imageUrl", item.imageUrl)
                    put("currentPrice", item.currentPrice)
                    put("currency", item.currency)
                    put("targetPrice", item.targetPrice)
                    put("checkIntervalMinutes", item.checkIntervalMinutes)
                    put("createdAt", item.createdAt)
                    put("lastCheckedAt", item.lastCheckedAt)
                    put("priceHistory", JSONArray().apply { item.priceHistory.forEach { point -> put(JSONObject().apply { put("price", point.price); put("timestamp", point.timestamp); put("currency", point.currency) }) } })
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
, EUR:'€', GBP:'£', JPY:'¥', CNY:'¥', AUD:'A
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
        fun vibrateAddSuccess() {
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(2000L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(2000L)
                }
            } catch (_: Exception) {
                // Haptics are optional; never interrupt the add action.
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
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = android.graphics.Color.luminance(color) > 0.5f
                        isAppearanceLightNavigationBars = android.graphics.Color.luminance(color) > 0.5f
                    }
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
                    put("hasTime", item.hasTime)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceTodos(raw: String): String {
            return try {
                val oldTodos = TodoStore.all(this@MainActivity)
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
                            put("hasTime", item.optBoolean("hasTime", false))
                        })
                    }
                }
                DurableJsonStore.write(this@MainActivity, "todos", normalized.toString())
                oldTodos.forEach { TodoStore.cancel(this@MainActivity, it.id) }
                TodoStore.scheduleAll(this@MainActivity)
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
        fun openExternalLink(rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false

            val openIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            return try {
                runOnUiThread {
                    try {
                        if (openIntent.resolveActivity(packageManager) != null) {
                            startActivity(openIntent)
                        } else {
                            Toast.makeText(this@MainActivity, "No browser is available to open this link.", Toast.LENGTH_LONG).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open this product link.", Toast.LENGTH_LONG).show()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun shareProduct(title: String, text: String, rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false
            val shareText = text.trim().ifBlank { uri.toString() }
            return try {
                runOnUiThread {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title.take(200))
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Share product"))
                }
                true
            } catch (_: Exception) { false }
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
                    put("priceHistory", JSONArray().apply { item.priceHistory.forEach { point -> put(JSONObject().apply { put("price", point.price); put("timestamp", point.timestamp); put("currency", point.currency) }) } })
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
, CAD:'C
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
        fun vibrateAddSuccess() {
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(2000L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(2000L)
                }
            } catch (_: Exception) {
                // Haptics are optional; never interrupt the add action.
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
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = android.graphics.Color.luminance(color) > 0.5f
                        isAppearanceLightNavigationBars = android.graphics.Color.luminance(color) > 0.5f
                    }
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
                    put("hasTime", item.hasTime)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceTodos(raw: String): String {
            return try {
                val oldTodos = TodoStore.all(this@MainActivity)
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
                            put("hasTime", item.optBoolean("hasTime", false))
                        })
                    }
                }
                DurableJsonStore.write(this@MainActivity, "todos", normalized.toString())
                oldTodos.forEach { TodoStore.cancel(this@MainActivity, it.id) }
                TodoStore.scheduleAll(this@MainActivity)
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
        fun openExternalLink(rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false

            val openIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            return try {
                runOnUiThread {
                    try {
                        if (openIntent.resolveActivity(packageManager) != null) {
                            startActivity(openIntent)
                        } else {
                            Toast.makeText(this@MainActivity, "No browser is available to open this link.", Toast.LENGTH_LONG).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open this product link.", Toast.LENGTH_LONG).show()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun shareProduct(title: String, text: String, rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false
            val shareText = text.trim().ifBlank { uri.toString() }
            return try {
                runOnUiThread {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title.take(200))
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Share product"))
                }
                true
            } catch (_: Exception) { false }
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
                    put("priceHistory", JSONArray().apply { item.priceHistory.forEach { point -> put(JSONObject().apply { put("price", point.price); put("timestamp", point.timestamp); put("currency", point.currency) }) } })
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
, SGD:'S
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
        fun vibrateAddSuccess() {
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(2000L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(2000L)
                }
            } catch (_: Exception) {
                // Haptics are optional; never interrupt the add action.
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
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = android.graphics.Color.luminance(color) > 0.5f
                        isAppearanceLightNavigationBars = android.graphics.Color.luminance(color) > 0.5f
                    }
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
                    put("hasTime", item.hasTime)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceTodos(raw: String): String {
            return try {
                val oldTodos = TodoStore.all(this@MainActivity)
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
                            put("hasTime", item.optBoolean("hasTime", false))
                        })
                    }
                }
                DurableJsonStore.write(this@MainActivity, "todos", normalized.toString())
                oldTodos.forEach { TodoStore.cancel(this@MainActivity, it.id) }
                TodoStore.scheduleAll(this@MainActivity)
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
        fun openExternalLink(rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false

            val openIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            return try {
                runOnUiThread {
                    try {
                        if (openIntent.resolveActivity(packageManager) != null) {
                            startActivity(openIntent)
                        } else {
                            Toast.makeText(this@MainActivity, "No browser is available to open this link.", Toast.LENGTH_LONG).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open this product link.", Toast.LENGTH_LONG).show()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun shareProduct(title: String, text: String, rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false
            val shareText = text.trim().ifBlank { uri.toString() }
            return try {
                runOnUiThread {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title.take(200))
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Share product"))
                }
                true
            } catch (_: Exception) { false }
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
                    put("priceHistory", JSONArray().apply { item.priceHistory.forEach { point -> put(JSONObject().apply { put("price", point.price); put("timestamp", point.timestamp); put("currency", point.currency) }) } })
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
, AED:'د.إ', SAR:'﷼', NZD:'NZ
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
        fun vibrateAddSuccess() {
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(2000L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(2000L)
                }
            } catch (_: Exception) {
                // Haptics are optional; never interrupt the add action.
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
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = android.graphics.Color.luminance(color) > 0.5f
                        isAppearanceLightNavigationBars = android.graphics.Color.luminance(color) > 0.5f
                    }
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
                    put("hasTime", item.hasTime)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceTodos(raw: String): String {
            return try {
                val oldTodos = TodoStore.all(this@MainActivity)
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
                            put("hasTime", item.optBoolean("hasTime", false))
                        })
                    }
                }
                DurableJsonStore.write(this@MainActivity, "todos", normalized.toString())
                oldTodos.forEach { TodoStore.cancel(this@MainActivity, it.id) }
                TodoStore.scheduleAll(this@MainActivity)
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
        fun openExternalLink(rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false

            val openIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            return try {
                runOnUiThread {
                    try {
                        if (openIntent.resolveActivity(packageManager) != null) {
                            startActivity(openIntent)
                        } else {
                            Toast.makeText(this@MainActivity, "No browser is available to open this link.", Toast.LENGTH_LONG).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open this product link.", Toast.LENGTH_LONG).show()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun shareProduct(title: String, text: String, rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false
            val shareText = text.trim().ifBlank { uri.toString() }
            return try {
                runOnUiThread {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title.take(200))
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Share product"))
                }
                true
            } catch (_: Exception) { false }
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
                    put("priceHistory", JSONArray().apply { item.priceHistory.forEach { point -> put(JSONObject().apply { put("price", point.price); put("timestamp", point.timestamp); put("currency", point.currency) }) } })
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
, CHF:'CHF', KRW:'₩', BRL:'R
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
        fun vibrateAddSuccess() {
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(2000L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(2000L)
                }
            } catch (_: Exception) {
                // Haptics are optional; never interrupt the add action.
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
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = android.graphics.Color.luminance(color) > 0.5f
                        isAppearanceLightNavigationBars = android.graphics.Color.luminance(color) > 0.5f
                    }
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
                    put("hasTime", item.hasTime)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceTodos(raw: String): String {
            return try {
                val oldTodos = TodoStore.all(this@MainActivity)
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
                            put("hasTime", item.optBoolean("hasTime", false))
                        })
                    }
                }
                DurableJsonStore.write(this@MainActivity, "todos", normalized.toString())
                oldTodos.forEach { TodoStore.cancel(this@MainActivity, it.id) }
                TodoStore.scheduleAll(this@MainActivity)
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
        fun openExternalLink(rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false

            val openIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            return try {
                runOnUiThread {
                    try {
                        if (openIntent.resolveActivity(packageManager) != null) {
                            startActivity(openIntent)
                        } else {
                            Toast.makeText(this@MainActivity, "No browser is available to open this link.", Toast.LENGTH_LONG).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open this product link.", Toast.LENGTH_LONG).show()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun shareProduct(title: String, text: String, rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false
            val shareText = text.trim().ifBlank { uri.toString() }
            return try {
                runOnUiThread {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title.take(200))
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Share product"))
                }
                true
            } catch (_: Exception) { false }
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
                    put("priceHistory", JSONArray().apply { item.priceHistory.forEach { point -> put(JSONObject().apply { put("price", point.price); put("timestamp", point.timestamp); put("currency", point.currency) }) } })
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
, MXN:'MX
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
        fun vibrateAddSuccess() {
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(2000L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(2000L)
                }
            } catch (_: Exception) {
                // Haptics are optional; never interrupt the add action.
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
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = android.graphics.Color.luminance(color) > 0.5f
                        isAppearanceLightNavigationBars = android.graphics.Color.luminance(color) > 0.5f
                    }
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
                    put("hasTime", item.hasTime)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceTodos(raw: String): String {
            return try {
                val oldTodos = TodoStore.all(this@MainActivity)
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
                            put("hasTime", item.optBoolean("hasTime", false))
                        })
                    }
                }
                DurableJsonStore.write(this@MainActivity, "todos", normalized.toString())
                oldTodos.forEach { TodoStore.cancel(this@MainActivity, it.id) }
                TodoStore.scheduleAll(this@MainActivity)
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
        fun openExternalLink(rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false

            val openIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            return try {
                runOnUiThread {
                    try {
                        if (openIntent.resolveActivity(packageManager) != null) {
                            startActivity(openIntent)
                        } else {
                            Toast.makeText(this@MainActivity, "No browser is available to open this link.", Toast.LENGTH_LONG).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open this product link.", Toast.LENGTH_LONG).show()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun shareProduct(title: String, text: String, rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false
            val shareText = text.trim().ifBlank { uri.toString() }
            return try {
                runOnUiThread {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title.take(200))
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Share product"))
                }
                true
            } catch (_: Exception) { false }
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
                    put("priceHistory", JSONArray().apply { item.priceHistory.forEach { point -> put(JSONObject().apply { put("price", point.price); put("timestamp", point.timestamp); put("currency", point.currency) }) } })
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
, ZAR:'R' };
            currency = currencySymbols[currencyCode] || currencyCode;
          }
          return JSON.stringify({
            title:title || '',
            shopName:shopName || '',
            image:image || '',
            images:imageCandidates,
            price:validAmount ? numericPrice : '',
            currency:currency || '',
            priceSource:source || '',
            imageVerified:!!image,
            priceVerified:!!validAmount
          });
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
        fun vibrateAddSuccess() {
            try {
                val vibrator = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    getSystemService(android.os.VibratorManager::class.java)?.defaultVibrator
                } else {
                    @Suppress("DEPRECATION")
                    getSystemService(android.content.Context.VIBRATOR_SERVICE) as? android.os.Vibrator
                } ?: return
                if (!vibrator.hasVibrator()) return
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                    vibrator.vibrate(android.os.VibrationEffect.createOneShot(2000L, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
                } else {
                    @Suppress("DEPRECATION")
                    vibrator.vibrate(2000L)
                }
            } catch (_: Exception) {
                // Haptics are optional; never interrupt the add action.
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
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = android.graphics.Color.luminance(color) > 0.5f
                        isAppearanceLightNavigationBars = android.graphics.Color.luminance(color) > 0.5f
                    }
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
                    put("hasTime", item.hasTime)
                })
            }
        }.toString()

        @JavascriptInterface
        fun replaceTodos(raw: String): String {
            return try {
                val oldTodos = TodoStore.all(this@MainActivity)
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
                            put("hasTime", item.optBoolean("hasTime", false))
                        })
                    }
                }
                DurableJsonStore.write(this@MainActivity, "todos", normalized.toString())
                oldTodos.forEach { TodoStore.cancel(this@MainActivity, it.id) }
                TodoStore.scheduleAll(this@MainActivity)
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
        fun openExternalLink(rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false

            val openIntent = Intent(Intent.ACTION_VIEW, uri).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
            }
            return try {
                runOnUiThread {
                    try {
                        if (openIntent.resolveActivity(packageManager) != null) {
                            startActivity(openIntent)
                        } else {
                            Toast.makeText(this@MainActivity, "No browser is available to open this link.", Toast.LENGTH_LONG).show()
                        }
                    } catch (_: Exception) {
                        Toast.makeText(this@MainActivity, "Unable to open this product link.", Toast.LENGTH_LONG).show()
                    }
                }
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun shareProduct(title: String, text: String, rawUrl: String): Boolean {
            val uri = try { Uri.parse(rawUrl.trim()) } catch (_: Exception) { return false }
            if ((uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) return false
            val shareText = text.trim().ifBlank { uri.toString() }
            return try {
                runOnUiThread {
                    val sendIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, title.take(200))
                        putExtra(Intent.EXTRA_TEXT, shareText)
                    }
                    startActivity(Intent.createChooser(sendIntent, "Share product"))
                }
                true
            } catch (_: Exception) { false }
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
                    put("priceHistory", JSONArray().apply { item.priceHistory.forEach { point -> put(JSONObject().apply { put("price", point.price); put("timestamp", point.timestamp); put("currency", point.currency) }) } })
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
