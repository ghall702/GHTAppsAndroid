package org.fdroid.ui.updatecard

import androidx.annotation.VisibleForTesting
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.fdroid.BuildConfig
import org.fdroid.R
import org.fdroid.ui.FDroidContent
import org.fdroid.ui.utils.MeteredConnectionDialog
import org.fdroid.ui.utils.asRelativeTimeString

/**
 * What the update card says.
 *
 * @property storeUpdate whether there's a new version of this app itself
 * @property appUpdates the number of updates for other apps
 */
data class UpdateCardState(
  val status: Status,
  val storeUpdate: Boolean = false,
  val appUpdates: Int = 0,
  val lastCheck: Long? = null,
) {
  enum class Status {
    Checking,
    UpdatingStore,
    UpdatingApps,
    Failed,
    Ready,
  }
}

@VisibleForTesting
internal fun getUpdateCardState(
  ownPackageName: String,
  updates: Collection<String>,
  installing: Collection<String>,
  isChecking: Boolean,
  hasFailed: Boolean,
  lastCheck: Long,
): UpdateCardState {
  val waiting = updates - installing.toSet()
  val status =
    when {
      ownPackageName in installing -> UpdateCardState.Status.UpdatingStore
      installing.isNotEmpty() -> UpdateCardState.Status.UpdatingApps
      isChecking -> UpdateCardState.Status.Checking
      hasFailed -> UpdateCardState.Status.Failed
      else -> UpdateCardState.Status.Ready
    }
  return UpdateCardState(
    status = status,
    storeUpdate = ownPackageName in waiting,
    appUpdates = waiting.count { it != ownPackageName },
    lastCheck = lastCheck.takeIf { it > 0 },
  )
}

/**
 * Checks for updates, and updates this app itself or everything, with one tap.
 *
 * @param showUpdateAll false where there's already another button for that
 * @param onUpdating called when an update was started. Only "My apps" asks to confirm an install.
 */
@Composable
fun UpdateCard(
  showUpdateAll: Boolean,
  onUpdating: () -> Unit,
  viewModel: UpdateCardViewModel = hiltViewModel(),
) {
  val state by viewModel.state.collectAsStateWithLifecycle()
  val networkState by viewModel.networkState.collectAsStateWithLifecycle()
  var afterWarning by remember { mutableStateOf<(() -> Unit)?>(null) }
  fun update(action: () -> Unit) {
    val run = {
      action()
      onUpdating()
    }
    if (networkState.showWarningDialog) afterWarning = run else run()
  }
  UpdateCard(
    state = state,
    showUpdateAll = showUpdateAll,
    onCheck = viewModel::check,
    onUpdateStore = { update(viewModel::updateStore) },
    onUpdateAll = { update(viewModel::updateAll) },
  )
  afterWarning?.let { run ->
    MeteredConnectionDialog(
      numBytes = null,
      onConfirm = { dontShowAgain ->
        if (dontShowAgain) viewModel.onNotWarnWhenMetered()
        afterWarning = null
        run()
      },
      onDismiss = { afterWarning = null },
    )
  }
}

@Composable
fun UpdateCard(
  state: UpdateCardState,
  showUpdateAll: Boolean,
  onCheck: () -> Unit,
  onUpdateStore: () -> Unit,
  onUpdateAll: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val hasUpdates = state.storeUpdate || state.appUpdates > 0
  val isBusy =
    state.status != UpdateCardState.Status.Ready && state.status != UpdateCardState.Status.Failed
  Card(modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
    Column(verticalArrangement = spacedBy(8.dp), modifier = Modifier.padding(16.dp)) {
      Text(
        text =
          when (state.status) {
            UpdateCardState.Status.Checking -> stringResource(R.string.ght_update_checking)
            UpdateCardState.Status.UpdatingStore -> stringResource(R.string.ght_update_store_busy)
            UpdateCardState.Status.UpdatingApps -> stringResource(R.string.ght_update_apps_busy)
            UpdateCardState.Status.Failed -> stringResource(R.string.ght_update_failed)
            UpdateCardState.Status.Ready ->
              when {
                state.storeUpdate -> stringResource(R.string.ght_update_store_ready)
                hasUpdates ->
                  pluralStringResource(
                    R.plurals.ght_update_apps_ready,
                    state.appUpdates,
                    state.appUpdates,
                  )
                state.lastCheck != null -> stringResource(R.string.ght_update_none)
                else -> stringResource(R.string.ght_update_unknown)
              }
          },
        style = MaterialTheme.typography.titleMedium,
      )
      Text(
        text =
          stringResource(R.string.ght_update_version, BuildConfig.VERSION_NAME) +
            state.lastCheck
              ?.let { "\n" + stringResource(R.string.ght_update_last, it.asRelativeTimeString()) }
              .orEmpty(),
        style = MaterialTheme.typography.bodyMedium,
      )
      if (isBusy) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      } else {
        if (state.storeUpdate) {
          Button(onClick = onUpdateStore, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.ght_update_store))
          }
        }
        if (showUpdateAll && state.appUpdates > 0) {
          Button(onClick = onUpdateAll, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.update_all))
          }
        }
        OutlinedButton(onClick = onCheck, modifier = Modifier.fillMaxWidth()) {
          Text(stringResource(R.string.ght_update_check))
        }
      }
    }
  }
}

@Preview
@Composable
private fun UpdateCardPreview() {
  FDroidContent {
    Column {
      listOf(
          UpdateCardState(UpdateCardState.Status.Ready, lastCheck = System.currentTimeMillis()),
          UpdateCardState(UpdateCardState.Status.Ready, storeUpdate = true, appUpdates = 2),
          UpdateCardState(UpdateCardState.Status.Checking),
        )
        .forEach { UpdateCard(it, true, {}, {}, {}) }
    }
  }
}
