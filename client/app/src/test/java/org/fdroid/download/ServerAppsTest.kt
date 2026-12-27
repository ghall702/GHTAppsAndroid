package org.fdroid.download

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import org.fdroid.IndexFile
import org.junit.Test

class ServerAppsTest {
  private val config = ServerAppsConfig("https://server.example/dl", "check.apk")
  private val public = Mirror("https://public.example/repo")

  private fun request(fileName: String) =
    DownloadRequest(
      indexFile =
        object : IndexFile {
          override val name = fileName
          override val sha256: String? = null
          override val size = 0L
          override val ipfsCidV1: String? = null

          override fun serialize(): String = error("unused")
        },
      mirrors = listOf(public),
      username = "user",
      password = "pass",
      tryFirstMirror = public,
    )

  @Test
  fun testReadsTheRealConfig() {
    val json = File("src/main/assets/server_apps.json").readText()
    val real = Json.decodeFromString<ServerAppsConfig>(json)
    assertTrue(real.has("/" + real.checkFile))
  }

  @Test
  fun testServerFileComesOnlyFromServerWithKey() {
    val result = config.redirect(request("/secret.apk"), "key")
    assertEquals(
      "https://server.example/dl/secret.apk",
      result.mirrors.single().getUrl(result.indexFile.name).toString(),
    )
    assertEquals("key", result.bearerToken)
    assertNull(result.username)
    assertNull(result.tryFirstMirror)
  }

  @Test
  fun testKeyIsNotSentAnywhereElse() {
    listOf("/com.example.app_12.apk", "/index-v2.json", "/entry.jar", "/a.b/en-US/icon_x=.png").forEach {
      val request = request(it)
      assertEquals(request, config.redirect(request, "key"))
      assertNull(request.bearerToken)
    }
  }
}
