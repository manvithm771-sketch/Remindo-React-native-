package com.pixel.callreminderprototype

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class DropbuyPricePoint(
    val price: String,
    val timestamp: Long,
    val currency: String = ""
)

data class DropbuyProduct(
    val id: String,
    val url: String,
    val title: String,
    val storeName: String = "",
    val imageUrl: String,
    val currentPrice: String,
    val currency: String,
    val targetPrice: String,
    val checkIntervalMinutes: Int = 120,
    val createdAt: Long,
    val lastCheckedAt: Long = 0L,
    val totalChecks: Int = 0,
    val priceHistory: List<DropbuyPricePoint> = emptyList(),
    val alerted: Boolean = false,
    val lastCheckError: String = ""
)

object DropbuyStore {
    private const val DATA_FILE = "dropbuy-products"
    private const val MAX_PRICE_HISTORY_POINTS = 2000
    private const val UNIQUE_WORK_PREFIX = "remindo-dropbuy-price-check-"
    const val DEFAULT_CHECK_INTERVAL_MINUTES = 120
    private fun isValidCheckInterval(minutes: Int): Boolean = minutes in 5..120

    private fun parsePriceHistory(array: JSONArray?): List<DropbuyPricePoint> {
        if (array == null) return emptyList()
        val points = mutableListOf<DropbuyPricePoint>()
        for (index in 0 until array.length()) {
            val item = array.optJSONObject(index) ?: continue
            val price = item.optString("price").trim()
            val timestamp = item.optLong("timestamp", 0L)
            if (price.toBigDecimalOrNull() != null && timestamp > 0L) {
                points.add(DropbuyPricePoint(price, timestamp, item.optString("currency", "")))
            }
        }
        return points.takeLast(MAX_PRICE_HISTORY_POINTS)
    }

    private fun appendPricePoint(
        history: List<DropbuyPricePoint>,
        price: String,
        timestamp: Long,
        currency: String
    ): List<DropbuyPricePoint> {
        val normalized = price.toBigDecimalOrNull()?.stripTrailingZeros()?.toPlainString() ?: return history
        return (history + DropbuyPricePoint(normalized, timestamp, currency)).takeLast(MAX_PRICE_HISTORY_POINTS)
    }

    fun all(context: Context): MutableList<DropbuyProduct> {
        val raw = DurableJsonStore.read(context, DATA_FILE, "[]")
        val result = mutableListOf<DropbuyProduct>()
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val id = item.optString("id").trim()
                val url = item.optString("url").trim()
                val title = item.optString("title").trim()
                val targetPrice = item.optString("targetPrice").trim()
                if (id.isBlank() || !isValidProductUrl(url) || title.isBlank()) continue
                if (targetPrice.toBigDecimalOrNull() == null || targetPrice.toBigDecimalOrNull()!! <= java.math.BigDecimal.ZERO) continue
                result.add(
                    DropbuyProduct(
                        id = id,
                        url = url,
                        title = title,
                        storeName = item.optString("storeName", "").trim().take(200),
                        imageUrl = item.optString("imageUrl", ""),
                        currentPrice = item.optString("currentPrice", ""),
                        currency = item.optString("currency", ""),
                        targetPrice = targetPrice,
                        checkIntervalMinutes = item.optInt("checkIntervalMinutes", DEFAULT_CHECK_INTERVAL_MINUTES).takeIf(::isValidCheckInterval) ?: DEFAULT_CHECK_INTERVAL_MINUTES,
                        createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                        lastCheckedAt = item.optLong("lastCheckedAt", 0L),
                        totalChecks = item.optInt("totalChecks", 0).coerceAtLeast(0),
                        priceHistory = parsePriceHistory(item.optJSONArray("priceHistory")),
                        alerted = item.optBoolean("alerted", false),
                        lastCheckError = item.optString("lastCheckError", "")
                    )
                )
            }
        } catch (_: Exception) {
            // Keep the last committed file untouched if it cannot be parsed.
        }
        return result
    }

    fun replace(context: Context, raw: String): String {
        return try {
            val incoming = JSONArray(raw)
            val normalized = mutableListOf<DropbuyProduct>()
            for (index in 0 until incoming.length()) {
                val item = incoming.optJSONObject(index) ?: continue
                val id = item.optString("id").trim().take(120)
                val url = item.optString("url").trim().take(4096)
                val title = item.optString("title").trim().take(500)
                val targetPrice = item.optString("targetPrice").trim()
                val target = targetPrice.toBigDecimalOrNull()
                require(id.isNotBlank() && title.isNotBlank() && isValidProductUrl(url)) {
                    "A product needs a valid ID, title and web link."
                }
                require(target != null && target > java.math.BigDecimal.ZERO) {
                    "Each product needs a target price greater than zero."
                }
                val previous = all(context).firstOrNull { it.id == id }
                normalized.add(
                    DropbuyProduct(
                        id = id,
                        url = url,
                        title = title,
                        storeName = item.optString("storeName", "").trim().take(200),
                        imageUrl = item.optString("imageUrl", "").take(1_200_000),
                        currentPrice = item.optString("currentPrice", "").take(80),
                        currency = item.optString("currency", "").take(12),
                        targetPrice = target.stripTrailingZeros().toPlainString(),
                        checkIntervalMinutes = item.optInt("checkIntervalMinutes", DEFAULT_CHECK_INTERVAL_MINUTES).takeIf(::isValidCheckInterval) ?: DEFAULT_CHECK_INTERVAL_MINUTES,
                        createdAt = item.optLong("createdAt", System.currentTimeMillis()),
                        lastCheckedAt = previous?.lastCheckedAt ?: item.optLong("lastCheckedAt", 0L),
                        totalChecks = previous?.totalChecks ?: item.optInt("totalChecks", 0).coerceAtLeast(0),
                        priceHistory = previous?.priceHistory?.takeIf { it.isNotEmpty() } ?: parsePriceHistory(item.optJSONArray("priceHistory")).ifEmpty {
                            val initialPrice = item.optString("currentPrice", "").trim()
                            val initialTimestamp = item.optLong("createdAt", System.currentTimeMillis())
                            if (initialPrice.toBigDecimalOrNull() != null && initialTimestamp > 0L) {
                                listOf(DropbuyPricePoint(initialPrice, initialTimestamp, item.optString("currency", "")))
                            } else emptyList()
                        },
                        alerted = previous?.alerted ?: item.optBoolean("alerted", false),
                        lastCheckError = previous?.lastCheckError ?: item.optString("lastCheckError", "")
                    )
                )
            }
            val uniqueIds = normalized.map { it.id }.toSet()
            require(uniqueIds.size == normalized.size) { "Duplicate product IDs are not allowed." }
            val previousIds = all(context).map { it.id }.toSet()
            save(context, normalized)
            schedule(context, normalized, previousIds, runImmediately = true)
            JSONArray().apply { normalized.forEach { put(it.toJson()) } }.toString()
        } catch (error: Exception) {
            JSONObject().put("error", error.message ?: "Unable to save Dropbuy products").toString()
        }
    }

    fun save(context: Context, items: List<DropbuyProduct>) {
        val array = JSONArray()
        items.forEach { array.put(it.toJson()) }
        DurableJsonStore.write(context, DATA_FILE, array.toString())
    }

    @Synchronized
    fun claimTargetAlert(
        context: Context,
        id: String,
        currentPrice: String,
        currency: String,
        checkedAt: Long
    ): Boolean {
        val items = all(context)
        val index = items.indexOfFirst { it.id == id }
        if (index < 0 || items[index].alerted) return false
        items[index] = items[index].copy(
            currentPrice = currentPrice,
            currency = currency.takeIf { it.isNotBlank() } ?: items[index].currency,
            lastCheckedAt = checkedAt,
            totalChecks = items[index].totalChecks + 1,
            priceHistory = appendPricePoint(items[index].priceHistory, currentPrice, checkedAt, currency),
            alerted = true,
            lastCheckError = ""
        )
        save(context, items)
        return true
    }

    fun updateChecked(
        context: Context,
        id: String,
        currentPrice: String?,
        checkedAt: Long,
        error: String? = null,
        reachedTarget: Boolean = false,
        currency: String? = null
    ): DropbuyProduct? {
        val items = all(context)
        val index = items.indexOfFirst { it.id == id }
        if (index < 0) return null
        val old = items[index]
        val updated = old.copy(
            currentPrice = currentPrice ?: old.currentPrice,
            currency = currency?.takeIf { it.isNotBlank() } ?: old.currency,
            lastCheckedAt = checkedAt,
            totalChecks = old.totalChecks + 1,
            priceHistory = if (currentPrice != null) appendPricePoint(old.priceHistory, currentPrice, checkedAt, currency ?: old.currency) else old.priceHistory,
            alerted = old.alerted || reachedTarget,
            lastCheckError = error.orEmpty()
        )
        items[index] = updated
        save(context, items)
        return updated
    }

    fun scheduleAll(context: Context) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        all(context).filterNot { it.alerted }.forEach { product ->
            val request = OneTimeWorkRequestBuilder<DropbuyPriceWorker>()
                .setInputData(androidx.work.workDataOf("dropbuy_product_id" to product.id))
                .setInitialDelay(product.checkIntervalMinutes.toLong(), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag("remindo-dropbuy-product")
                .build()
            workManager.enqueueUniqueWork(UNIQUE_WORK_PREFIX + product.id, ExistingWorkPolicy.KEEP, request)
        }
    }

    fun scheduleNext(context: Context, productId: String, delayMillis: Long, replaceExisting: Boolean = false) {
        val product = all(context).firstOrNull { it.id == productId } ?: return
        if (product.alerted) return
        val request = OneTimeWorkRequestBuilder<DropbuyPriceWorker>()
            .setInputData(androidx.work.workDataOf("dropbuy_product_id" to productId))
            .setInitialDelay(delayMillis.coerceAtLeast(0L), TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag("remindo-dropbuy-product")
            .build()
        val policy = if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE
        WorkManager.getInstance(context.applicationContext).enqueueUniqueWork(UNIQUE_WORK_PREFIX + productId, policy, request)
    }

    private fun schedule(context: Context, products: List<DropbuyProduct>, previousIds: Set<String>, runImmediately: Boolean) {
        val workManager = WorkManager.getInstance(context.applicationContext)
        val currentIds = products.map { it.id }.toSet()
        (previousIds - currentIds).forEach { workManager.cancelUniqueWork(UNIQUE_WORK_PREFIX + it) }
        products.forEach { product ->
            if (product.alerted) workManager.cancelUniqueWork(UNIQUE_WORK_PREFIX + product.id)
            else scheduleNext(context, product.id, if (runImmediately) 0L else product.checkIntervalMinutes.toLong() * 60_000L, replaceExisting = runImmediately)
        }
    }
    private fun isValidProductUrl(raw: String): Boolean {
        return try {
            val uri = android.net.Uri.parse(raw)
            (uri.scheme == "https" || uri.scheme == "http") &&
                !uri.host.isNullOrBlank() &&
                uri.userInfo.isNullOrBlank() &&
                (uri.port == -1 || uri.port == 80 || uri.port == 443)
        } catch (_: Exception) {
            false
        }
    }

    private fun DropbuyProduct.toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("url", url)
        put("title", title)
        put("imageUrl", imageUrl)
        put("currentPrice", currentPrice)
        put("currency", currency)
        put("targetPrice", targetPrice)
        put("checkIntervalMinutes", checkIntervalMinutes)
        put("createdAt", createdAt)
        put("lastCheckedAt", lastCheckedAt)
        put("totalChecks", totalChecks)
        put("priceHistory", JSONArray().apply { priceHistory.forEach { point -> put(JSONObject().apply { put("price", point.price); put("timestamp", point.timestamp); put("currency", point.currency) }) } })
        put("alerted", alerted)
        put("lastCheckError", lastCheckError)
    }
}
