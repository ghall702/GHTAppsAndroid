package org.fdroid.ui.updatecard

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.application
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted.Companion.WhileSubscribed
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.fdroid.download.NetworkMonitor
import org.fdroid.index.IndexUpdateResult
import org.fdroid.install.AppInstallManager
import org.fdroid.repo.MIN_UPDATE_INTERVAL_MILLIS
import org.fdroid.repo.RepoUpdateFinished
import org.fdroid.repo.RepoUpdateManager
import org.fdroid.repo.RepoUpdateWorker
import org.fdroid.settings.SettingsManager
import org.fdroid.updates.UpdatesManager
import org.fdroid.utils.IoDispatcher

private const val CHECK_WHEN_OLDER_MILLIS = 60 * 60 * 1000L

@HiltViewModel
class UpdateCardViewModel
@Inject
constructor(
  app: Application,
  @param:IoDispatcher private val scope: CoroutineScope,
  private val repoUpdateManager: RepoUpdateManager,
  private val updatesManager: UpdatesManager,
  private val settingsManager: SettingsManager,
  private val networkMonitor: NetworkMonitor,
  appInstallManager: AppInstallManager,
) : AndroidViewModel(app) {

  private val wasTapped = MutableStateFlow(false)
  private val isChecking = combine(wasTapped, repoUpdateManager.isUpdating) { a, b -> a || b }
  private val hasFailed = repoUpdateManager.repoUpdateState.map { it.isError() }
  private val installing =
    appInstallManager.appInstallStates.map { states -> states.filterValues { it.showProgress }.keys }

  val networkState = networkMonitor.networkState
  val state =
    combine(
        updatesManager.updates,
        installing,
        isChecking,
        hasFailed,
        settingsManager.lastRepoUpdateFlow,
      ) { updates, installing, isChecking, hasFailed, lastCheck ->
        getUpdateCardState(
          ownPackageName = app.packageName,
          updates = updates.orEmpty().map { it.packageName },
          installing = installing,
          // the updates aren't loaded yet, right after the start
          isChecking = isChecking || updates == null,
          hasFailed = hasFailed,
          lastCheck = lastCheck,
        )
      }
      .stateIn(
        viewModelScope,
        WhileSubscribed(5_000),
        UpdateCardState(UpdateCardState.Status.Checking),
      )

  init {
    // so what the card says when opening the app is right
    val network = networkState.value
    if (
      timeSinceLastCheck() > CHECK_WHEN_OLDER_MILLIS && network.isOnline && !network.showWarningDialog
    ) {
      check()
    }
  }

  fun check() {
    if (wasTapped.value) return
    wasTapped.value = true
    viewModelScope.launch {
      try {
        // checks right after another one get skipped, but we want to really try again after an error
        if (repoUpdateManager.repoUpdateState.value.isError()) {
          delay((MIN_UPDATE_INTERVAL_MILLIS - timeSinceLastCheck()).coerceIn(0, 15_000))
        }
        RepoUpdateWorker.updateNow(application)
        withTimeoutOrNull(3.seconds) { repoUpdateManager.isUpdating.first { it } }
        repoUpdateManager.isUpdating.first { !it }
      } finally {
        wasTapped.value = false
      }
    }
  }

  fun updateStore() {
    scope.launch { updatesManager.updateOwnApp() }
  }

  fun updateAll() {
    scope.launch { updatesManager.updateAll(true) }
  }

  fun onNotWarnWhenMetered() = settingsManager.onDontWarnOnMeteredNetwork()

  private fun timeSinceLastCheck() = System.currentTimeMillis() - settingsManager.lastRepoUpdate

  private fun Any?.isError() = (this as? RepoUpdateFinished)?.result is IndexUpdateResult.Error
}
