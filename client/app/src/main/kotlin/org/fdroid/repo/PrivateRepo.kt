package org.fdroid.repo

import android.content.Context
import android.util.Base64
import androidx.annotation.WorkerThread
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.fdroid.database.FDroidDatabase
import org.fdroid.database.NewRepository
import org.fdroid.index.IndexFormatVersion
import org.fdroid.index.RepoManager

/** Where the private apps are. The address is empty until there is a server for them. */
@Serializable
data class PrivateRepoConfig(val name: String, val address: String, val certificate: String)

enum class UnlockResult {
  Unlocked,
  WrongCode,
  NoConnection,
}

/**
 * A second repository that needs an access code. The server refuses the catalogue and the apps
 * without it, so nothing in it is public. See the `private` folder at the top of this project.
 */
@Singleton
class PrivateRepo
@Inject
constructor(
  @param:ApplicationContext private val context: Context,
  private val db: FDroidDatabase,
  private val repoManager: RepoManager,
) {
  companion object {
    /** The server checks the code as a password for this user name. */
    const val USERNAME = "tablet"

    /** Whether the server let us in, or null if it answered with something unexpected. */
    fun isAccepted(responseCode: Int): Boolean? =
      when (responseCode) {
        200 -> true
        401,
        403 -> false
        else -> null
      }
  }

  val config: PrivateRepoConfig? by lazy {
    context.assets
      .open("private_repo.json")
      .use { Json.decodeFromString<PrivateRepoConfig>(it.readBytes().decodeToString()) }
      .takeIf { it.address.startsWith("https://") }
  }

  /** Checks the [code] with the server, then adds the private apps to the store. */
  suspend fun unlock(code: String): UnlockResult =
    withContext(Dispatchers.IO) {
      val config = config ?: return@withContext UnlockResult.NoConnection
      when (checkCode(config, code)) {
        null -> UnlockResult.NoConnection
        false -> UnlockResult.WrongCode
        true -> {
          val repoId = save(config, code)
          // the worker only finds repositories that were already loaded from the DB
          repoManager.repositoriesState.first { repos ->
            repos?.any { it.repoId == repoId && it.password == code } == true
          }
          withContext(Dispatchers.Main) { RepoUpdateWorker.updateNow(context, repoId) }
          UnlockResult.Unlocked
        }
      }
    }

  @WorkerThread
  private fun checkCode(config: PrivateRepoConfig, code: String): Boolean? =
    try {
      val connection = URL("${config.address}/entry.jar").openConnection() as HttpURLConnection
      try {
        val login = "$USERNAME:$code".toByteArray()
        connection.requestMethod = "HEAD"
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15_000
        connection.readTimeout = 15_000
        connection.setRequestProperty(
          "Authorization",
          "Basic " + Base64.encodeToString(login, Base64.NO_WRAP),
        )
        isAccepted(connection.responseCode)
      } finally {
        connection.disconnect()
      }
    } catch (_: IOException) {
      null
    }

  @WorkerThread
  private fun save(config: PrivateRepoConfig, code: String): Long {
    val dao = db.getRepositoryDao()
    val existing = dao.getRepositories().find { it.certificate == config.certificate }
    if (existing != null && existing.address == config.address) {
      dao.updateUsernameAndPassword(existing.repoId, USERNAME, code)
      return existing.repoId
    }
    // the server has moved
    if (existing != null) dao.deleteRepository(existing.repoId)
    return dao.insert(
      NewRepository(
        name = mapOf("en-US" to config.name),
        icon = emptyMap(),
        address = config.address,
        formatVersion = IndexFormatVersion.TWO,
        certificate = config.certificate,
        username = USERNAME,
        password = code,
      )
    )
  }
}
