package org.fdroid.download

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.edit
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// not in a companion object, because the serializer below lives there and has to be public
private val PUBLIC_APK_NAME = Regex("_[0-9]+\\.apk$")

/**
 * The APKs that are listed in our catalogue, but downloaded from our own server with a key.
 *
 * marketplace/build_site.py names public APKs `<app ID>_<version code>.apk`, and never gives a file
 * on the server such a name. So new ones work without updating the store first.
 *
 * @property checkFile a file on the server, for checking whether a key is right
 */
@Serializable
data class ServerAppsConfig(val address: String, val checkFile: String) {
  fun has(fileName: String): Boolean =
    fileName.endsWith(".apk") && !fileName.contains(PUBLIC_APK_NAME)

  /** Sends downloads of our server's files there, and the key nowhere else. */
  fun redirect(request: DownloadRequest, key: String?): DownloadRequest =
    if (has(request.indexFile.name)) {
      request.copy(
        mirrors = listOf(Mirror(address)),
        username = null,
        password = null,
        tryFirstMirror = null,
        bearerToken = key,
      )
    } else {
      request
    }
}

enum class KeyResult {
  Saved,
  WrongKey,
  NoConnection,
}

@Singleton
class ServerApps @Inject constructor(@ApplicationContext context: Context) {
  private val prefs = context.getSharedPreferences("server_apps", Context.MODE_PRIVATE)
  private val config: ServerAppsConfig by lazy {
    context.assets.open("server_apps.json").use {
      Json.decodeFromString<ServerAppsConfig>(it.readBytes().decodeToString())
    }
  }
  private val _hasKey = MutableStateFlow(key != null)
  val hasKey = _hasKey.asStateFlow()

  private val key: String?
    get() = prefs.getString("key", null)

  fun redirect(request: DownloadRequest): DownloadRequest = config.redirect(request, key)

  fun save(newKey: String) {
    prefs.edit(commit = true) { putString("key", newKey) }
    _hasKey.value = true
  }

  /** Saves the key if the server accepts it. */
  suspend fun checkAndSave(newKey: String): KeyResult =
    withContext(Dispatchers.IO) {
      try {
        val url = URL("${config.address}/${config.checkFile}")
        val connection = url.openConnection() as HttpURLConnection
        try {
          connection.requestMethod = "HEAD"
          connection.instanceFollowRedirects = false
          connection.connectTimeout = 15_000
          connection.readTimeout = 15_000
          connection.setRequestProperty("Authorization", "Bearer $newKey")
          when (connection.responseCode) {
            200 -> {
              save(newKey)
              KeyResult.Saved
            }
            401,
            403 -> KeyResult.WrongKey
            else -> KeyResult.NoConnection
          }
        } finally {
          connection.disconnect()
        }
      } catch (_: IOException) {
        KeyResult.NoConnection
      } catch (_: IllegalArgumentException) {
        // a key with characters that can't be sent
        KeyResult.WrongKey
      }
    }
}

/**
 * Lets tablets/setup-tablet.sh give the store its key over USB. The manifest only accepts this from
 * holders of the DUMP permission: adb and the system, not other apps.
 */
@AndroidEntryPoint
class ServerKeyReceiver : BroadcastReceiver() {
  @Inject lateinit var serverApps: ServerApps

  override fun onReceive(context: Context, intent: Intent) {
    val key = intent.getStringExtra("key")?.trim()
    if (key.isNullOrEmpty()) return
    serverApps.save(key)
    if (isOrderedBroadcast) resultData = "saved"
  }
}
