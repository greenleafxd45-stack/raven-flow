package io.github.aedev.flow.player.filters

import kotlinx.serialization.Serializable
import kotlin.math.abs

/**
 * One look for the video picture. Neutral values leave the picture untouched; the sliders on the Video
 * filters page move each one inside the range given beside it.
 */
@Serializable
data class VideoFilterParams(
    /** -0.5..0.5, added to every channel. */
    val brightness: Float = 0f,
    /** 0.5..1.8, around mid grey. */
    val contrast: Float = 1f,
    /** 0..2, where 0 is black and white. */
    val saturation: Float = 1f,
    /** -180..180 degrees around the colour wheel. */
    val hue: Float = 0f,
    /** 0.5..2, above 1 lifts the midtones. */
    val gamma: Float = 1f,
    /** 0..1, unsharp mask strength. */
    val sharpness: Float = 0f,
    /** -1..1, cool to warm. */
    val temperature: Float = 0f,
    /** -1..1, green to magenta. */
    val tint: Float = 0f,
    /** 0..1, shadows toward teal and highlights toward orange. */
    val grade: Float = 0f,
    /** 0..1, darkens the corners. */
    val vignette: Float = 0f,
) {
    val isNeutral: Boolean
        get() =
            abs(brightness) < NEUTRAL_EPS && abs(contrast - 1f) < NEUTRAL_EPS && abs(saturation - 1f) < NEUTRAL_EPS &&
                abs(hue) < NEUTRAL_EPS && abs(gamma - 1f) < NEUTRAL_EPS && sharpness < NEUTRAL_EPS &&
                abs(temperature) < NEUTRAL_EPS && abs(tint) < NEUTRAL_EPS && grade < NEUTRAL_EPS && vignette < NEUTRAL_EPS
}

private const val NEUTRAL_EPS = 0.002f

@Serializable
data class VideoFilterPreset(
    val name: String,
    val params: VideoFilterParams,
)

/** The presets that ship with the app; saved presets of the viewer's own sit beside them. */
object VideoFilterPresets {
    val builtIn: List<Pair<String, VideoFilterParams>> =
        listOf(
            "original" to VideoFilterParams(),
            "cinematic" to
                VideoFilterParams(contrast = 1.15f, saturation = 0.92f, sharpness = 0.15f, temperature = 0.05f, grade = 0.55f, vignette = 0.25f),
            "hypervisual" to
                VideoFilterParams(brightness = 0.02f, contrast = 1.18f, saturation = 1.5f, gamma = 1.05f, sharpness = 0.7f),
            "vivid" to VideoFilterParams(contrast = 1.08f, saturation = 1.35f, sharpness = 0.2f),
            "warm_film" to
                VideoFilterParams(contrast = 1.05f, saturation = 0.9f, temperature = 0.35f, grade = 0.2f, vignette = 0.2f),
            "cool_night" to
                VideoFilterParams(brightness = 0.03f, saturation = 0.9f, gamma = 1.15f, temperature = -0.35f, tint = -0.05f),
            "noir" to VideoFilterParams(contrast = 1.3f, saturation = 0f, vignette = 0.35f),
            "retro" to
                VideoFilterParams(brightness = 0.03f, contrast = 0.95f, saturation = 0.8f, temperature = 0.25f, tint = 0.1f, vignette = 0.3f),
            "soft_dream" to VideoFilterParams(brightness = 0.05f, contrast = 0.9f, saturation = 1.1f, gamma = 1.1f),
            "crisp_hd" to VideoFilterParams(contrast = 1.08f, sharpness = 0.9f),
            "deep_black" to VideoFilterParams(brightness = -0.04f, contrast = 1.15f, saturation = 1.1f, gamma = 0.9f),
        )
}
