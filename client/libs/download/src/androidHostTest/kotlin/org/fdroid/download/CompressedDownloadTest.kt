package org.fdroid.download

import com.sun.net.httpserver.HttpServer
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.zip.GZIPOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertNotNull
import kotlinx.coroutines.runBlocking

/** GitHub Pages compresses the catalogue for any client that says it accepts that. */
class CompressedDownloadTest {
  private val content = ByteArray(28_512) { (it % 50).toByte() }
  private val server =
    HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
      createContext("/index-v2.json") { exchange ->
        val gzip = exchange.requestHeaders.getFirst("Accept-Encoding").orEmpty().contains("gzip")
        val body = if (gzip) gzip(content) else content
        if (gzip) exchange.responseHeaders.add("Content-Encoding", "gzip")
        if (exchange.requestMethod == "HEAD") {
          exchange.responseHeaders.add("Content-Length", body.size.toString())
          exchange.sendResponseHeaders(200, -1)
        } else {
          exchange.sendResponseHeaders(200, body.size.toLong())
          exchange.responseBody.use { it.write(body) }
        }
        exchange.close()
      }
      start()
    }
  private val request =
    @Suppress("DEPRECATION")
    DownloadRequest("index-v2.json", listOf(Mirror("http://127.0.0.1:${server.address.port}")))

  @AfterTest fun stop() = server.stop(0)

  @Test
  fun testGet() = runBlocking {
    assertContentEquals(content, HttpManager("test").getBytes(request))
  }

  @Test
  fun testHead() = runBlocking {
    assertNotNull(HttpManager("test").head(request))
    Unit
  }

  private fun gzip(bytes: ByteArray) =
    ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }
      .toByteArray()
}
