package io.github.aedev.flow.ui.components.videoplayer.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.aedev.flow.R
import io.github.aedev.flow.player.filters.VideoFilterController
import io.github.aedev.flow.player.filters.VideoFilterParams
import io.github.aedev.flow.player.filters.VideoFilterPresets
import java.util.Locale

/** The picture filter: presets of the app's and of the viewer's own, and a slider for every adjustment. */
@Composable
internal fun VideoFiltersPage() {
    val context = LocalContext.current
    val params by VideoFilterController.state.collectAsStateWithLifecycle()
    val saved by VideoFilterController.customPresets.collectAsStateWithLifecycle()
    var naming by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(Unit) { VideoFilterController.ensureLoaded(context) }

    fun set(next: VideoFilterParams) = VideoFilterController.update(context, next)

    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        SectionLabel(stringResource(R.string.video_filter_presets))
        LazyRow(
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(VideoFilterPresets.builtIn, key = { it.first }) { (key, preset) ->
                FilterChip(
                    selected = params == preset,
                    onClick = { set(preset) },
                    label = { Text(builtInPresetName(key)) },
                )
            }
            items(saved, key = { "custom:" + it.name }) { preset ->
                FilterChip(
                    selected = params == preset.params,
                    onClick = { set(preset.params) },
                    label = { Text(preset.name) },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedButton(onClick = { naming = true }, enabled = !params.isNeutral) {
                Text(stringResource(R.string.video_filter_save_preset))
            }
            val selectedSaved = saved.firstOrNull { it.params == params }
            if (selectedSaved != null) {
                TextButton(onClick = { VideoFilterController.deletePreset(context, selectedSaved.name) }) {
                    Text(stringResource(R.string.video_filter_delete_preset))
                }
            }
            TextButton(onClick = { VideoFilterController.reset(context) }, enabled = !params.isNeutral) {
                Text(stringResource(R.string.video_filter_reset))
            }
        }

        SectionLabel(stringResource(R.string.video_filter_light))
        FilterSlider(stringResource(R.string.video_filter_brightness), params.brightness, -0.5f..0.5f, 0f) { set(params.copy(brightness = it)) }
        FilterSlider(stringResource(R.string.video_filter_contrast), params.contrast, 0.5f..1.8f, 1f) { set(params.copy(contrast = it)) }
        FilterSlider(stringResource(R.string.video_filter_gamma), params.gamma, 0.5f..2f, 1f) { set(params.copy(gamma = it)) }
        FilterSlider(stringResource(R.string.video_filter_sharpness), params.sharpness, 0f..1f, 0f) { set(params.copy(sharpness = it)) }
        FilterSlider(stringResource(R.string.video_filter_vignette), params.vignette, 0f..1f, 0f) { set(params.copy(vignette = it)) }

        SectionLabel(stringResource(R.string.video_filter_color))
        FilterSlider(stringResource(R.string.video_filter_saturation), params.saturation, 0f..2f, 1f) { set(params.copy(saturation = it)) }
        FilterSlider(stringResource(R.string.video_filter_hue), params.hue, -180f..180f, 0f) { set(params.copy(hue = it)) }

        SectionLabel(stringResource(R.string.video_filter_grading))
        FilterSlider(stringResource(R.string.video_filter_temperature), params.temperature, -1f..1f, 0f) { set(params.copy(temperature = it)) }
        FilterSlider(stringResource(R.string.video_filter_tint), params.tint, -1f..1f, 0f) { set(params.copy(tint = it)) }
        FilterSlider(stringResource(R.string.video_filter_grade), params.grade, 0f..1f, 0f) { set(params.copy(grade = it)) }
    }

    if (naming) {
        AlertDialog(
            onDismissRequest = { naming = false },
            title = { Text(stringResource(R.string.video_filter_save_preset)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(40) },
                    singleLine = true,
                    label = { Text(stringResource(R.string.video_filter_preset_name)) },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        VideoFilterController.savePreset(context, name)
                        name = ""
                        naming = false
                    },
                    enabled = name.isNotBlank(),
                ) { Text(stringResource(R.string.video_filter_save)) }
            },
            dismissButton = {
                TextButton(onClick = { naming = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun FilterSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    neutral: Float,
    onChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                text = String.format(Locale.getDefault(), "%+.2f", value - neutral).takeIf { range.start < 0f || neutral != 0f } ?: String.format(Locale.getDefault(), "%.2f", value),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Slider(value = value.coerceIn(range), onValueChange = onChange, valueRange = range)
    }
}

@Composable
private fun builtInPresetName(key: String): String =
    stringResource(
        when (key) {
            "original" -> R.string.video_filter_preset_original
            "cinematic" -> R.string.video_filter_preset_cinematic
            "hypervisual" -> R.string.video_filter_preset_hypervisual
            "vivid" -> R.string.video_filter_preset_vivid
            "warm_film" -> R.string.video_filter_preset_warm_film
            "cool_night" -> R.string.video_filter_preset_cool_night
            "noir" -> R.string.video_filter_preset_noir
            "retro" -> R.string.video_filter_preset_retro
            "soft_dream" -> R.string.video_filter_preset_soft_dream
            "crisp_hd" -> R.string.video_filter_preset_crisp_hd
            else -> R.string.video_filter_preset_deep_black
        },
    )
