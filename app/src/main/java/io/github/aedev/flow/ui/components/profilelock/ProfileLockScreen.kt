package io.github.aedev.flow.ui.components.profilelock

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.profile.displayName
import io.github.aedev.flow.data.profile.lock.ProfileLockGate
import io.github.aedev.flow.data.profile.lock.ProfileLockStore
import io.github.aedev.flow.ui.components.profiles.ProfileSwitchViewModel
import io.github.aedev.flow.ui.components.profiles.switchRefusalText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The running profile's own lock. Another profile can be chosen from here, but it opens only with its own PIN.
 */
@Composable
fun ProfileLockScreen(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val profileId = remember { ProfileLockGate.runningProfileId }
    val length = remember { ProfileLockStore.pinLength(profileId).coerceIn(ProfileLockStore.MIN_PIN, ProfileLockStore.MAX_PIN) }
    var pin by rememberSaveable { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var choosing by remember { mutableStateOf(false) }
    val blockedForMs by ProfileLockGate.blockedForMs.collectAsState()

    val switchModel: ProfileSwitchViewModel = hiltViewModel()
    val registry by switchModel.state.collectAsStateWithLifecycle()
    val refused by switchModel.refused.collectAsStateWithLifecycle()
    val name = registry?.profiles?.firstOrNull { it.id == profileId }?.displayName(context).orEmpty()

    BackHandler(enabled = true) {}

    LaunchedEffect(refused) {
        val reason = refused ?: return@LaunchedEffect
        Toast.makeText(context, switchRefusalText(reason.reason), Toast.LENGTH_SHORT).show()
        switchModel.consumeRefused()
    }
    LaunchedEffect(blockedForMs) {
        if (blockedForMs > 0) {
            delay(blockedForMs)
            ProfileLockGate.clearPenaltyDisplay()
        }
    }
    LaunchedEffect(pin) {
        if (pin.length == length && !checking && blockedForMs == 0L) {
            checking = true
            val ok = ProfileLockGate.tryUnlock(pin)
            checking = false
            if (!ok) {
                wrong = true
                pin = ""
            }
        }
    }

    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.profile_lock_title, name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(20.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                repeat(length) { i ->
                    Spacer(
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(if (i < pin.length) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant),
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text =
                    when {
                        blockedForMs > 0 -> stringResource(R.string.profile_lock_wait, (blockedForMs / 1000).toInt().coerceAtLeast(1))
                        wrong -> stringResource(R.string.profile_lock_wrong)
                        else -> " "
                    },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(16.dp))
            val press: (String) -> Unit = { digit ->
                if (blockedForMs == 0L && pin.length < length) {
                    wrong = false
                    pin += digit
                }
            }
            listOf("123", "456", "789").forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                    row.forEach { d -> KeyButton(label = d.toString(), onClick = { press(d.toString()) }) }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.padding(vertical = 6.dp)) {
                Spacer(Modifier.size(KeySize))
                KeyButton(label = "0", onClick = { press("0") })
                FilledTonalButton(
                    onClick = {
                        wrong = false
                        pin = pin.dropLast(1)
                    },
                    modifier = Modifier.size(KeySize),
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Icon(Icons.AutoMirrored.Filled.Backspace, contentDescription = stringResource(R.string.profile_lock_delete))
                }
            }
            Spacer(Modifier.height(16.dp))
            TextButton(onClick = { choosing = true }) { Text(stringResource(R.string.profile_lock_switch)) }
        }
    }

    if (choosing) {
        val others = registry?.profiles.orEmpty().filter { it.id != profileId }
        AlertDialog(
            onDismissRequest = { choosing = false },
            title = { Text(stringResource(R.string.profile_lock_switch)) },
            text = {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        stringResource(R.string.profile_lock_switch_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(8.dp))
                    if (others.isEmpty()) {
                        Text(stringResource(R.string.profile_lock_no_others))
                    }
                    others.forEach { profile ->
                        TextButton(
                            onClick = {
                                choosing = false
                                scope.launch { switchModel.switchTo(profile.id) }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(profile.displayName(context), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Start) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { choosing = false }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

private val KeySize = 72.dp

@Composable
private fun KeyButton(
    label: String,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.size(KeySize),
        shape = CircleShape,
        contentPadding = PaddingValues(0.dp),
    ) {
        Text(label, style = MaterialTheme.typography.headlineSmall)
    }
}
