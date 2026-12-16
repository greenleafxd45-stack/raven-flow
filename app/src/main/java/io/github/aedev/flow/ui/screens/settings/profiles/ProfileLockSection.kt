package io.github.aedev.flow.ui.screens.settings.profiles

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.LockOpen
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.profile.lock.ProfileLockStore
import io.github.aedev.flow.ui.components.shared.FlowNavRow
import io.github.aedev.flow.ui.components.shared.FlowRowGroup
import io.github.aedev.flow.ui.components.shared.flowRowGroupShape
import kotlinx.coroutines.launch

private enum class LockDialog { SET, CHANGE, REMOVE }

/** Sets, changes or removes one profile's own PIN. Changing or removing asks for the current one first. */
@Composable
internal fun ProfileLockSection(profileId: String) {
    val context = LocalContext.current
    val locked by ProfileLockStore.lockedIds.collectAsStateWithLifecycle()
    var dialog by remember { mutableStateOf<LockDialog?>(null) }
    val on = profileId in locked

    LaunchedEffect(Unit) { ProfileLockStore.ensureLoaded(context) }

    val rows = if (on) 2 else 1
    FlowRowGroup {
        FlowNavRow(
            leadingIcon = Icons.Outlined.Lock,
            title = stringResource(if (on) R.string.profile_lock_change else R.string.profile_lock_set),
            trailingText = stringResource(if (on) R.string.profile_lock_on else R.string.profile_lock_off),
            shape = flowRowGroupShape(0, rows),
            onClick = { dialog = if (on) LockDialog.CHANGE else LockDialog.SET },
        )
        if (on) {
            FlowNavRow(
                leadingIcon = Icons.Outlined.LockOpen,
                title = stringResource(R.string.profile_lock_remove),
                shape = flowRowGroupShape(1, rows),
                onClick = { dialog = LockDialog.REMOVE },
            )
        }
    }

    dialog?.let { mode -> PinDialog(profileId = profileId, mode = mode, onDone = { dialog = null }) }
}

@Composable
private fun PinDialog(
    profileId: String,
    mode: LockDialog,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var current by remember { mutableStateOf("") }
    var first by remember { mutableStateOf("") }
    var second by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val needsCurrent = mode != LockDialog.SET
    val needsNew = mode != LockDialog.REMOVE

    AlertDialog(
        onDismissRequest = { if (!busy) onDone() },
        title = {
            Text(
                stringResource(
                    when (mode) {
                        LockDialog.SET -> R.string.profile_lock_set
                        LockDialog.CHANGE -> R.string.profile_lock_change
                        LockDialog.REMOVE -> R.string.profile_lock_remove
                    },
                ),
            )
        },
        text = {
            Column {
                if (needsCurrent) PinField(current, R.string.profile_lock_current) { current = it }
                if (needsNew) {
                    PinField(first, R.string.profile_lock_new) { first = it }
                    PinField(second, R.string.profile_lock_confirm) { second = it }
                    Text(
                        stringResource(R.string.profile_lock_rules, ProfileLockStore.MIN_PIN, ProfileLockStore.MAX_PIN),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                error?.let { Text(stringResource(it), color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !busy,
                onClick = {
                    scope.launch {
                        busy = true
                        error = null
                        val currentOk = !needsCurrent || ProfileLockStore.verify(context, profileId, current)
                        when {
                            !currentOk -> error = R.string.profile_lock_wrong
                            needsNew && !ProfileLockStore.isValidPin(first) -> error = R.string.profile_lock_invalid
                            needsNew && first != second -> error = R.string.profile_lock_mismatch
                            mode == LockDialog.REMOVE -> {
                                if (ProfileLockStore.remove(context, profileId)) onDone() else error = R.string.profile_lock_failed
                            }
                            else -> {
                                if (ProfileLockStore.setPin(context, profileId, first)) onDone() else error = R.string.profile_lock_failed
                            }
                        }
                        busy = false
                    }
                },
            ) { Text(stringResource(R.string.video_filter_save)) }
        },
        dismissButton = { TextButton(enabled = !busy, onClick = onDone) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun PinField(
    value: String,
    label: Int,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { if (it.length <= ProfileLockStore.MAX_PIN && it.all { c -> c in '0'..'9' }) onChange(it) },
        label = { Text(stringResource(label)) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
    )
}
