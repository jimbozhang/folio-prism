package com.jimbozhang.folioprism.data.price

import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request

interface HttpFetcher {
  suspend fun get(url: String): String
}

class OkHttpFetcher(private val client: OkHttpClient = defaultClient()) : HttpFetcher {

  override suspend fun get(url: String): String =
      withContext(Dispatchers.IO) {
        val request =
            Request.Builder()
                .url(url)
                .header(
                    "User-Agent",
                    "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/120 Mobile Safari/537.36",
                )
                .header("Accept", "application/json, text/plain, */*")
                .apply { refererFor(url)?.let { header("Referer", it) } }
                .build()

        client.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            error("HTTP ${response.code} for $url")
          }
          response.body?.string() ?: error("Empty response for $url")
        }
      }

  private fun refererFor(url: String): String? =
      when {
        url.contains("eastmoney.com") || url.contains("1234567.com.cn") ->
            "https://quote.eastmoney.com/"
        url.contains("gtimg.cn") -> "https://gu.qq.com/"
        else -> null
      }

  companion object {
    fun defaultClient(): OkHttpClient =
        OkHttpClient.Builder()
            .dns(BoundedDns(DNS_TIMEOUT_MS))
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()

    /** Stricter timeouts for live-quote fetches: small responses that must not stall startup. */
    fun quickClient(): OkHttpClient =
        OkHttpClient.Builder()
            .dns(BoundedDns(DNS_TIMEOUT_MS))
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(8, TimeUnit.SECONDS)
            .build()

    /**
     * Android's DNS resolver can block in a native getaddrinfo call that OkHttp's call timeout
     * cannot interrupt, leaving the fetch hung indefinitely. Running the lookup on a separate
     * thread with a deadline turns that into a bounded failure instead.
     */
    private class BoundedDns(private val timeoutMs: Long) : Dns {
      private val executor by lazy {
        Executors.newCachedThreadPool { runnable ->
          Thread(runnable, "http-dns").apply { isDaemon = true }
        }
      }

      override fun lookup(hostname: String): List<InetAddress> {
        val future = executor.submit(Callable { Dns.SYSTEM.lookup(hostname) })
        return try {
          future.get(timeoutMs, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
          future.cancel(true)
          throw UnknownHostException("DNS lookup timed out or failed for $hostname: ${e.message}")
        }
      }
    }

    private const val DNS_TIMEOUT_MS = 4000L
  }
}
