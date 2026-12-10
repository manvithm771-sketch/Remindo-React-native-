package com.pixel.callreminderprototype

import android.content.ComponentName
import android.content.Context
import android.telecom.PhoneAccountHandle
import android.telecom.TelecomManager
import android.util.Log
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.math.BigDecimal
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.Locale

/**
 * Checks saved product pages locally. Product URLs and prices are not uploaded
 * to a Remindo-operated server. Stores may block requests or omit price data.
 */
class DropbuyPriceWorker(appContext: Context, params: WorkerParameters) :
    Worker(appContext, params) {

    companion object {
        private const val TAG = "DropbuyPriceWorker"
        private const val MAX_HTML_BYTES = 1_500_000
        private const val MAX_REDIRECTS = 5
    }

    override fun doWork(): Result {
        val productId = inputData.getString("dropbuy_product_id") ?: return Result.success()
        val products = DropbuyStore.all(applicationContext).filter { it.id == productId }
        if (products.isEmpty()) return Result.success()

        var transientFailures = 0
        products.filterNot { it.alerted }.forEach { product ->
            try {
                val price = fetchProductPrice(product.url)
                if (price == null) {
                    DropbuyStore.updateChecked(
                        applicationContext, product.id, null, System.currentTimeMillis(),
                        "The store did not publish a readable product price."
                    )
                    return@forEach
                }

                val target = product.targetPrice.toBigDecimalOrNull() ?: return@forEach
                val current = price.amount.toBigDecimalOrNull()
                if (current == null || current < BigDecimal.ZERO) {
                    DropbuyStore.updateChecked(
                        applicationContext, product.id, null, System.currentTimeMillis(),
                        "The store returned an invalid price."
                    )
                    return@forEach
                }

                val expectedCurrency = product.currency.trim().uppercase(Locale.ROOT)
                val actualCurrency = price.currency.trim().uppercase(Locale.ROOT)
                if (expectedCurrency.isNotBlank() && actualCurrency.isNotBlank() &&
                    expectedCurrency != actualCurrency
                ) {
                    DropbuyStore.updateChecked(
                        applicationContext, product.id, price.amount, System.currentTimeMillis(),
                        "The store currency changed; target comparison was paused."
                    )
                    return@forEach
                }

                val checkedAt = System.currentTimeMillis()
                val reached = current <= target
                if (reached) {
                    // Atomically claim the one-shot alert before asking Telecom.
                    // A second worker will see the claimed state and skip the call.
                    val claimed = DropbuyStore.claimTargetAlert(
                        applicationContext, product.id, price.amount, actualCurrency, checkedAt
                    )
                    if (claimed) requestPriceDropAlert(product, price.amount, actualCurrency)
                } else {
                    DropbuyStore.updateChecked(
                        applicationContext, product.id, price.amount, checkedAt,
                        null, currency = actualCurrency
                    )
                }
            } catch (error: Exception) {
                if (error is java.io.IOException || error is java.net.SocketTimeoutException) {
                    transientFailures++
                }
                Log.w(TAG, "Price check failed for product id=" + product.id, error)
                DropbuyStore.updateChecked(
                    applicationContext, product.id, null, System.currentTimeMillis(),
                    error.message ?: "Could not check this product right now."
                )
            }
        }
        if (transientFailures > 0) return Result.retry()
        val latest = DropbuyStore.all(applicationContext).firstOrNull { it.id == productId }
        if (latest != null && !latest.alerted) {
            // Keep the check cadence anchored to the product's added time.
            // If Android runs a check late, schedule the next future interval slot
            // rather than shifting every later check by the same delay.
            val intervalMillis = latest.checkIntervalMinutes.coerceIn(5, 120).toLong() * 60_000L
            val elapsedMillis = (System.currentTimeMillis() - latest.createdAt).coerceAtLeast(0L)
            val nextSlot = latest.createdAt + ((elapsedMillis / intervalMillis) + 1L) * intervalMillis
            val delayMillis = (nextSlot - System.currentTimeMillis()).coerceAtLeast(0L)
            DropbuyStore.scheduleNext(applicationContext, latest.id, delayMillis)
        }
        return Result.success()
    }

    private data class ParsedPrice(val amount: String, val currency: String)

    private fun fetchProductPrice(rawUrl: String): ParsedPrice? {
        var currentUrl = URL(rawUrl)
        for (redirectCount in 0..MAX_REDIRECTS) {
            ensurePublicHost(currentUrl.host)
            val connection = (currentUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8000
                readTimeout = 10000
                instanceFollowRedirects = false
                setRequestProperty(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36"
                )
                setRequestProperty("Accept", "text/html,application/xhtml+xml")
            }
            try {
                val status = connection.responseCode
                if (status in 300..399) {
                    if (redirectCount == MAX_REDIRECTS) {
                        throw IllegalStateException("The product page redirected too many times.")
                    }
                    val location = connection.getHeaderField("Location")
                        ?: throw IllegalStateException("The store returned an invalid redirect.")
                    currentUrl = URL(currentUrl, location)
                    continue
                }
                if (status !in 200..299) {
                    throw IllegalStateException("The store could not be checked (HTTP " + status + ").")
                }
                if (!connection.contentType.orEmpty().contains("html", ignoreCase = true)) {
                    throw IllegalStateException("The product link did not return a webpage.")
                }
                ensurePublicHost(connection.url.host)
                val html = connection.inputStream.bufferedReader().use { reader ->
                    val output = StringBuilder()
                    val buffer = CharArray(8192)
                    var total = 0
                    while (total < MAX_HTML_BYTES) {
                        val count = reader.read(buffer, 0, minOf(buffer.size, MAX_HTML_BYTES - total))
                        if (count <= 0) break
                        output.append(buffer, 0, count)
                        total += count
                    }
                    output.toString()
                }
                return parsePrice(html)
            } finally {
                connection.disconnect()
            }
        }
        return null
    }

    private fun ensurePublicHost(host: String) {
        require(host.isNotBlank()) { "The product link has no website host." }
        val addresses = InetAddress.getAllByName(host)
        require(addresses.isNotEmpty() && addresses.all { address ->
            !address.isAnyLocalAddress && !address.isLoopbackAddress &&
                !address.isLinkLocalAddress && !address.isSiteLocalAddress &&
                !address.isMulticastAddress
        }) { "This product link does not point to a public website." }
    }

    private fun parsePrice(html: String): ParsedPrice? {
        fun attrs(tag: String): Map<String, String> =
            Regex("""([a-zA-Z_:][-a-zA-Z0-9_:.]*)\s*=\s*["']([^"']*)["']""")
                .findAll(tag)
                .associate { it.groupValues[1].lowercase(Locale.ROOT) to it.groupValues[2] }

        val metaTags = Regex("""<meta\b[^>]*>""", RegexOption.IGNORE_CASE)
            .findAll(html).map { attrs(it.value) }.toList()

        fun meta(vararg names: String): String? {
            for (name in names) {
                val found = metaTags.firstNotNullOfOrNull { tag ->
                    val key = (tag["property"] ?: tag["name"] ?: tag["itemprop"] ?: "")
                        .lowercase(Locale.ROOT)
                    if (key == name.lowercase(Locale.ROOT)) tag["content"] else null
                }?.trim()
                if (!found.isNullOrBlank()) return found
            }
            return null
        }

        fun normalize(raw: String?): String? {
            if (raw.isNullOrBlank()) return null
            val candidate = Regex("""[0-9]+(?:\.[0-9]{1,4})?""")
                .find(raw.replace(",", ""))?.value ?: return null
            return candidate.toBigDecimalOrNull()?.takeIf { it >= BigDecimal.ZERO }
                ?.stripTrailingZeros()?.toPlainString()
        }

        fun currency(raw: String?): String =
            raw?.trim()?.uppercase(Locale.ROOT)
                ?.takeIf { it.matches(Regex("[A-Z]{3}")) }.orEmpty()

        val scripts = Regex(
            """<script\b[^>]*type\s*=\s*["']application/ld\+json["'][^>]*>(.*?)</script>""",
            setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
        ).findAll(html)
        for (script in scripts) {
            val raw = script.groupValues.getOrNull(1)?.trim().orEmpty()
            if (raw.isBlank()) continue
            try {
                findOfferPrice(JSONTokener(raw).nextValue())?.let { return it }
            } catch (_: Exception) {
                // Continue to metadata if this store's JSON-LD is malformed.
            }
        }

        val itempropPrice = Regex(
            """<(?:meta|[^ >]+)\b[^>]*itemprop\s*=\s*["']price["'][^>]*(?:content|value)\s*=\s*["']([^"']+)["'][^>]*>""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)
        val itempropCurrency = Regex(
            """<(?:meta|[^ >]+)\b[^>]*itemprop\s*=\s*["']priceCurrency["'][^>]*(?:content|value)\s*=\s*["']([^"']+)["'][^>]*>""",
            RegexOption.IGNORE_CASE
        ).find(html)?.groupValues?.getOrNull(1)
        val amount = normalize(itempropPrice)
            ?: normalize(meta("product:price:amount", "og:price:amount", "price", "price:amount"))
            ?: return null
        return ParsedPrice(
            amount,
            currency(itempropCurrency ?: meta("product:price:currency", "og:price:currency", "priceCurrency"))
        )
    }

    private fun findOfferPrice(value: Any?): ParsedPrice? {
        when (value) {
            is JSONObject -> {
                val offers = value.opt("offers")
                if (offers != null) findOfferPrice(offers)?.let { return it }

                val rawAmount = value.optString("price").takeIf { it.isNotBlank() }
                    ?: value.optString("lowPrice").takeIf { it.isNotBlank() }
                if (rawAmount != null) {
                    val amount = rawAmount.replace(",", "").toBigDecimalOrNull()
                        ?.takeIf { it >= BigDecimal.ZERO }?.stripTrailingZeros()?.toPlainString()
                    if (amount != null) {
                        return ParsedPrice(amount, value.optString("priceCurrency").uppercase(Locale.ROOT))
                    }
                }

                val keys = value.keys()
                while (keys.hasNext()) {
                    findOfferPrice(value.opt(keys.next()))?.let { return it }
                }
            }
            is JSONArray -> {
                for (index in 0 until value.length()) {
                    findOfferPrice(value.opt(index))?.let { return it }
                }
            }
        }
        return null
    }

    private fun requestPriceDropAlert(product: DropbuyProduct, currentPrice: String, currency: String) {
        val priceLabel = if (currency.isNotBlank()) currency + " " + currentPrice else currentPrice
        val targetLabel = if (product.currency.isNotBlank()) {
            product.currency + " " + product.targetPrice
        } else product.targetPrice
        val title = ("Dropbuy: " + product.title).take(120)
        val spoken = "The price of " + product.title + " has dropped to your target price " + targetLabel +
            ". Open the Remindo app, open your product link, and buy the product. Do it quick!"

        ReminderNotification.show(
            applicationContext,
            "Dropbuy price reached",
            product.title + " is now " + priceLabel + " (your target: " + targetLabel + ").",
            "dropbuy:" + product.id
        )

        try {
            val handle = PhoneAccountHandle(
                ComponentName(applicationContext, ReminderConnectionService::class.java),
                "call_reminder_managed_account"
            )
            val extras = android.os.Bundle().apply {
                putString(ReminderConnectionService.EXTRA_REMINDER_TITLE, title)
                putString(ReminderConnectionService.EXTRA_CALLER_NAME, "Dropbuy")
                putString(ReminderConnectionService.EXTRA_SPEECH_LANGUAGE, "en")
                putString(ReminderConnectionService.EXTRA_SPOKEN_MESSAGE, spoken)
            }
            applicationContext.getSystemService(TelecomManager::class.java)
                .addNewIncomingCall(handle, extras)
            Log.i(TAG, "Dropbuy target reached; reminder call requested for product id=" + product.id)
        } catch (error: Exception) {
            Log.e(TAG, "Could not request Dropbuy reminder call; notification fallback was posted", error)
        }
    }
}
