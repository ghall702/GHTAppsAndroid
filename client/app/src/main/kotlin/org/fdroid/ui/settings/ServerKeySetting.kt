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
import kotlinx.coroutines.launch
import org.fdroid.R
import org.fdroid.download.KeyResult
import org.fdroid.download.ServerApps

data class KeyState(val isChecking: Boolean = false, val result: KeyResult? = null)

@HiltViewModel
class ServerKeyViewModel @Inject constructor(private val serverApps: ServerApps) : ViewModel() {
  val hasKey = serverApps.hasKey
  private val _state = MutableStateFlow(KeyState())
  val state = _state.asStateFlow()

  fun save(key: String) {
    if (_state.value.isChecking) return
    _state.value = KeyState(isChecking = true)
    viewModelScope.launch { _state.value = KeyState(result = serverApps.checkAndSave(key)) }
  }

  fun reset() {
    _state.value = KeyState()
  }
}

/** The key for the apps on our own server. Usually set by tablets/setup-tablet.sh instead. */
@Composable
fun ServerKeySetting(viewModel: ServerKeyViewModel = hiltViewModel()) {
  val hasKey by viewModel.hasKey.collectAsStateWithLifecycle()
  val state by viewModel.state.collectAsStateWithLifecycle()
  var showDialog by rememberSaveable { mutableStateOf(false) }
  ListItem(
    headlineContent = { Text(stringResource(R.string.ght_server_key)) },
    supportingContent = {
      Text(
        stringResource(
          if (hasKey) R.string.ght_server_key_on else R.string.ght_server_key_enter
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
  if (showDialog && state.result != KeyResult.Saved) {
    ServerKeyDialog(state, onKey = viewModel::save, onDismiss = { showDialog = false })
  }
}

@Composable
fun ServerKeyDialog(state: KeyState, onKey: (String) -> Unit, onDismiss: () -> Unit) {
  var key by rememberSaveable { mutableStateOf("") }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(stringResource(R.string.ght_server_key)) },
    text = {
      OutlinedTextField(
        value = key,
        onValueChange = { key = it },
        singleLine = true,
        enabled = !state.isChecking,
        isError = state.result != null,
        label = { Text(stringResource(R.string.ght_server_key_label)) },
        supportingText = {
          when (state.result) {
            KeyResult.WrongKey -> Text(stringResource(R.string.ght_server_key_wrong))
            KeyResult.NoConnection -> Text(stringResource(R.string.ght_server_key_offline))
            else -> {}
          }
        },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
      )
    },
    confirmButton = {
      TextButton(onClick = { onKey(key.trim()) }, enabled = key.isNotBlank() && !state.isChecking) {
        Text(stringResource(android.R.string.ok))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
    },
  )
}
