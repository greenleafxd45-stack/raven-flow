package io.github.aedev.flow.player.filters

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram

/**
 * Every adjustment on the Video filters page in one pass over the frame. It reads the live values from
 * [VideoFilterController] on each frame, so dragging a slider needs no new effect and no pause in playback.
 */
@OptIn(UnstableApi::class)
internal class VideoFilterEffect : GlEffect {
    override fun toGlShaderProgram(
        context: Context,
        useHdr: Boolean,
    ): GlShaderProgram = VideoFilterShaderProgram(useHdr)

    override fun isNoOp(
        inputWidth: Int,
        inputHeight: Int,
    ): Boolean = VideoFilterController.live.isNeutral
}

@OptIn(UnstableApi::class)
private class VideoFilterShaderProgram(
    useHdr: Boolean,
) : BaseGlShaderProgram(useHdr, 1) {
    private val glProgram: GlProgram =
        try {
            GlProgram(VERTEX_SHADER, FRAGMENT_SHADER)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    private var texelX = 0f
    private var texelY = 0f

    init {
        glProgram.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
    }

    override fun configure(
        inputWidth: Int,
        inputHeight: Int,
    ): Size {
        texelX = 1f / inputWidth.coerceAtLeast(1)
        texelY = 1f / inputHeight.coerceAtLeast(1)
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(
        inputTexId: Int,
        presentationTimeUs: Long,
    ) {
        val p = VideoFilterController.live
        try {
            glProgram.use()
            glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            glProgram.setFloatUniform("uBrightness", p.brightness)
            glProgram.setFloatUniform("uContrast", p.contrast)
            glProgram.setFloatUniform("uSaturation", p.saturation)
            glProgram.setFloatUniform("uHue", Math.toRadians(p.hue.toDouble()).toFloat())
            glProgram.setFloatUniform("uGamma", p.gamma.coerceIn(0.3f, 3f))
            glProgram.setFloatUniform("uSharp", p.sharpness)
            glProgram.setFloatUniform("uTemp", p.temperature)
            glProgram.setFloatUniform("uTint", p.tint)
            glProgram.setFloatUniform("uGrade", p.grade)
            glProgram.setFloatUniform("uVignette", p.vignette)
            glProgram.setFloatsUniform("uTexel", floatArrayOf(texelX, texelY))
            glProgram.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            glProgram.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    private companion object {
        const val VERTEX_SHADER = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = aFramePosition;
  vTexSamplingCoord = aFramePosition.xy * 0.5 + 0.5;
}
"""

        // Frames arrive in linear light; the adjustments are made in a gamma-encoded space, where a
        // slider step looks even, and the result is converted back.
        const val FRAGMENT_SHADER = """
precision highp float;
uniform sampler2D uTexSampler;
varying vec2 vTexSamplingCoord;
uniform float uBrightness;
uniform float uContrast;
uniform float uSaturation;
uniform float uHue;
uniform float uGamma;
uniform float uSharp;
uniform float uTemp;
uniform float uTint;
uniform float uGrade;
uniform float uVignette;
uniform vec2 uTexel;

vec3 encode(vec3 c) { return pow(max(c, vec3(0.0)), vec3(1.0 / 2.2)); }
vec3 decode(vec3 c) { return pow(max(c, vec3(0.0)), vec3(2.2)); }

void main() {
  vec2 uv = vTexSamplingCoord;
  vec3 c = encode(texture2D(uTexSampler, uv).rgb);

  if (uSharp > 0.0) {
    vec3 around =
        encode(texture2D(uTexSampler, uv + vec2(uTexel.x, 0.0)).rgb) +
        encode(texture2D(uTexSampler, uv - vec2(uTexel.x, 0.0)).rgb) +
        encode(texture2D(uTexSampler, uv + vec2(0.0, uTexel.y)).rgb) +
        encode(texture2D(uTexSampler, uv - vec2(0.0, uTexel.y)).rgb);
    c += (c - around * 0.25) * uSharp * 1.6;
  }

  // Colour grading: white balance first, then the teal and orange split.
  c.r += uTemp * 0.10;
  c.b -= uTemp * 0.10;
  c.g += uTint * 0.08;
  c.r -= uTint * 0.03;
  c.b -= uTint * 0.03;
  float luma0 = dot(c, vec3(0.2126, 0.7152, 0.0722));
  c += uGrade * (1.0 - luma0) * vec3(-0.06, 0.02, 0.07);
  c += uGrade * luma0 * vec3(0.07, 0.025, -0.06);

  c += uBrightness;
  c = (c - 0.5) * uContrast + 0.5;

  float luma = dot(c, vec3(0.2126, 0.7152, 0.0722));
  c = mix(vec3(luma), c, uSaturation);

  // Hue turns the chroma around the grey axis.
  float cosH = cos(uHue);
  float sinH = sin(uHue);
  const vec3 k = vec3(0.57735);
  c = c * cosH + cross(k, c) * sinH + k * dot(k, c) * (1.0 - cosH);

  c = pow(clamp(c, 0.0, 1.0), vec3(1.0 / uGamma));

  vec2 d = uv - vec2(0.5);
  c *= 1.0 - uVignette * smoothstep(0.35, 0.85, length(d) * 1.35);

  gl_FragColor = vec4(decode(clamp(c, 0.0, 1.0)), 1.0);
}
"""
    }
}
