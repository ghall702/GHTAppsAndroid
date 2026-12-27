package org.fdroid.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.fdroid.R
import org.fdroid.index.RepoManager
import org.fdroid.repo.PrivateRepo
import org.fdroid.repo.UnlockResult

data class UnlockState(val isChecking: Boolean = false, val result: UnlockResult? = null)

@HiltViewModel
class PrivateAppsViewModel
@Inject
constructor(private val privateRepo: PrivateRepo, repoManager: RepoManager) : ViewModel() {
  val isAvailable = privateRepo.config != null
  val isUnlocked =
    repoManager.repositoriesState.map { repos ->
      repos?.any { it.certificate == privateRepo.config?.certificate } == true
    }
  private val _state = MutableStateFlow(UnlockState())
  val state = _state.asStateFlow()

  fun unlock(code: String) {
    if (_state.value.isChecking) return
    _state.value = UnlockState(isChecking = true)
    viewModelScope.launch { _state.value = UnlockState(result = privateRepo.unlock(code)) }
  }

  fun reset() {
    _state.value = UnlockState()
  }
}

/** Lets staff unlock the private apps. Shows nothing until there is a server for them. */
@Composable
fun PrivateAppsSetting(viewModel: PrivateAppsViewModel = hiltViewModel()) {
  if (!viewModel.isAvailable) return
  val isUnlocked by viewModel.isUnlocked.collectAsStateWithLifecycle(false)
  val state by viewModel.state.collectAsStateWithLifecycle()
  var showDialog by rememberSaveable { mutableStateOf(false) }
  ListItem(
    headlineContent = { Text(stringResource(R.string.ght_private_apps)) },
    supportingContent = {
      Text(
        stringResource(
          if (isUnlocked) R.string.ght_private_apps_on else R.string.ght_private_apps_enter
        )
      )
    },
    leadingContent = { Icon(Icons.Default.Key, contentDescription = null) },
    modifier =
      Modifier.clickable {
        viewModel.reset()
        showDialog = true
      },
  )
  if (showDialog && state.result != UnlockResult.Unlocked) {
    AccessCodeDialog(state, onCode = viewModel::unlock, onDismiss = { showDialog = false })
  }
}

@Composable
fun AccessCodeDialog(state: UnlockState, onCode: (String) -> Unit, onDismiss: () -> Unit) {
  var code by rememberSaveable { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.ght_private_apps_enter)) },
    text = {
      OutlinedTextField(
        value = code,
        onValueChange = { code = it },
        singleLine = true,
        enabled = !state.isChecking,
        isError = state.result != null,
        label = { Text(stringResource(R.string.ght_private_apps_code)) },
        supportingText = {
          when (state.result) {
            UnlockResult.WrongCode -> Text(stringResource(R.string.ght_private_apps_wrong))
            UnlockResult.NoConnection -> Text(stringResource(R.string.ght_private_apps_offline))
            else -> {}
          }
        },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
      )
    },
    confirmButton = {
      TextButton(onClick = { onCode(code.trim()) }, enabled = code.isNotBlank() && !state.isChecking) {
        Text(stringResource(android.R.string.ok))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
    },
  )
}
