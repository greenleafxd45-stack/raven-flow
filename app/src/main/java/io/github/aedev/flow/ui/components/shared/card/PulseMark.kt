package io.github.aedev.flow.ui.components.shared.card

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.History
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.data.recommendation.pulse.PulseReason
import io.github.aedev.flow.data.recommendation.pulse.PulseTracker

/** Why Raven Pulse put [videoId] where it is, or null when Pulse did not move it. */
@Composable
internal fun rememberPulseReason(videoId: String): PulseReason? {
    val marks by PulseTracker.marks.collectAsStateWithLifecycle()
    val reason by remember(videoId) { derivedStateOf { marks[videoId] } }
    return reason
}

/** The tint behind a card Pulse picked; a theme container color, so it follows light, dark and custom themes. */
@Composable
internal fun Modifier.pulseTint(
    reason: PulseReason?,
    shape: androidx.compose.ui.graphics.Shape,
): Modifier =
    if (reason == null) {
        this
    } else {
        this
            .clip(shape)
            .background(MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.32f))
    }

@Composable
internal fun PulseMarkLabel(reason: PulseReason) {
    val (icon, label) = pulseMarkParts(reason)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier =
            Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.tertiaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.size(12.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = 1,
        )
    }
}

@Composable
private fun pulseMarkParts(reason: PulseReason): Pair<ImageVector, String> =
    when (reason) {
        PulseReason.AFFINITY -> Icons.Outlined.AutoAwesome to stringResource(R.string.pulse_mark_affinity)
        PulseReason.REVIVAL -> Icons.Outlined.History to stringResource(R.string.pulse_mark_revival)
        PulseReason.DISCOVERY -> Icons.Outlined.Explore to stringResource(R.string.pulse_mark_discovery)
    }
