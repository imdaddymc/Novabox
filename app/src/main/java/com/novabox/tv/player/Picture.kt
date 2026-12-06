package com.novabox.tv.player

import android.app.Activity
import android.content.Context
import android.opengl.GLES20
import android.os.Build
import android.view.Display
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Tracks
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Settings → Picture → Sharpen: a light unsharp mask on the TV's graphics chip, for soft, low-bitrate
 * channels. Built to be cheap on weak TV chips: three texture reads per pixel, at the video's own size
 * (a 720p channel is a quarter of the work of 4K), and nothing at all above 1080p, which doesn't need it.
 */
@OptIn(UnstableApi::class)
class SharpenEffect(private val amount: Float = 0.4f) : GlEffect {
    companion object {
        /** Strength for Settings levels 1 (low), 2 (medium) and 3 (high); 0 is off. */
        fun amountFor(level: Int) = when (level) { 1 -> 0.25f; 2 -> 0.5f; 3 -> 0.8f; else -> 0f }
    }
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = SharpenProgram(useHdr, amount)
}

@OptIn(UnstableApi::class)
private class SharpenProgram(useHdr: Boolean, private val amount: Float) : BaseGlShaderProgram(useHdr, 1) {
    private val program = try {
        GlProgram(VERTEX, FRAGMENT).apply {
            setBufferAttribute("aFramePosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }
    private var width = 1
    private var height = 1

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        width = inputWidth; height = inputHeight
        return Size(inputWidth, inputHeight)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            program.setFloatsUniform("uTexelSize", floatArrayOf(1f / width, 1f / height))
            // Above 1080p the picture is already sharp: copy it through without the filter.
            program.setFloatUniform("uAmount", if (height > 1088) 0f else amount)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try { program.delete() } catch (e: GlUtil.GlException) { throw VideoFrameProcessingException(e) }
    }

    companion object {
        const val VERTEX = """
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = aFramePosition;
  vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
}"""
        const val FRAGMENT = """
precision mediump float;
uniform sampler2D uTexSampler;
uniform vec2 uTexelSize;
uniform float uAmount;
varying vec2 vTexSamplingCoord;
void main() {
  vec4 c = texture2D(uTexSampler, vTexSamplingCoord);
  if (uAmount <= 0.0) { gl_FragColor = c; return; }
  // Two reads half a pixel off on the diagonal: the texture filter averages 4 pixels in each, so
  // together they give a 3x3 blur for the cost of two reads.
  vec2 h = 0.5 * uTexelSize;
  vec3 blur = 0.5 * (texture2D(uTexSampler, vTexSamplingCoord + h).rgb
                   + texture2D(uTexSampler, vTexSamplingCoord - h).rgb);
  // Unsharp mask on brightness only, so colours don't fringe, limited so edges don't ring.
  float d = clamp(dot(c.rgb - blur, vec3(0.299, 0.587, 0.114)), -0.08, 0.08);
  gl_FragColor = vec4(clamp(c.rgb + uAmount * 2.0 * d, 0.0, 1.0), c.a);
}"""
    }
}

/** The frame rate of the video track playing, or 0 if the stream doesn't say. */
fun videoFrameRate(tracks: Tracks): Float {
    for (g in tracks.groups) {
        if (g.type != C.TRACK_TYPE_VIDEO) continue
        for (i in 0 until g.length) if (g.isTrackSelected(i)) {
            val r = g.getTrackFormat(i).frameRate
            if (r != Format.NO_VALUE.toFloat() && r > 0) return r
        }
    }
    return 0f
}

/**
 * The refresh rate to switch the TV to for [fps]: the lowest supported rate that is a whole
 * multiple of it (24 → 24 Hz, else 48, 120…). Null when none fits, so the TV stays as it is.
 */
internal fun bestRefreshRate(fps: Float, rates: List<Float>): Float? {
    if (fps <= 0) return null
    fun err(r: Float) = (r / fps).let { abs(it - it.roundToInt()) }
    // Lowest multiple first; among equals (24 vs 23.976 Hz) the closest.
    return rates.filter { r -> r / fps >= 0.99f && err(r) < 0.01f }
        .minWithOrNull(compareBy<Float>({ (it / fps).roundToInt() }, { err(it) }))
}

/** Settings → Match frame rate: asks the TV for the display mode that fits the video. */
@Suppress("DEPRECATION")
fun matchFrameRate(activity: Activity, fps: Float) {
    val display: Display = (if (Build.VERSION.SDK_INT >= 30) activity.display else activity.windowManager.defaultDisplay) ?: return
    val cur = display.mode
    val same = display.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
    val rate = bestRefreshRate(fps, same.map { it.refreshRate }) ?: return
    val mode = same.firstOrNull { it.refreshRate == rate } ?: return
    if (mode.modeId == activity.window.attributes.preferredDisplayModeId || (mode.modeId == cur.modeId && activity.window.attributes.preferredDisplayModeId == 0)) return
    activity.window.attributes = activity.window.attributes.apply { preferredDisplayModeId = mode.modeId }
}

/** The TV can show HDR (HDR10, HLG or Dolby Vision). */
@Suppress("DEPRECATION")
fun displaySupportsHdr(activity: Activity): Boolean {
    if (Build.VERSION.SDK_INT < 24) return false
    val display = (if (Build.VERSION.SDK_INT >= 30) activity.display else activity.windowManager.defaultDisplay) ?: return false
    return display.hdrCapabilities?.supportedHdrTypes?.isNotEmpty() == true
}

/** "1920x1080" from the profile's screen resolution, or null for no limit. */
fun maxVideoSize(resolution: String?): Pair<Int, Int>? {
    val m = Regex("""(\d{3,4})\s*[xX×]\s*(\d{3,4})""").find(resolution ?: return null) ?: return null
    return m.groupValues[1].toInt() to m.groupValues[2].toInt()
}

/** The TV has a hardware decoder that can play 4K (H.264 or HEVC), so 4K copies are worth trying. */
val canDecode4k: Boolean by lazy {
    runCatching {
        android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            !info.isEncoder && info.supportedTypes.any { t ->
                (t.equals("video/hevc", true) || t.equals("video/avc", true)) &&
                    runCatching { info.getCapabilitiesForType(t).videoCapabilities?.isSizeSupported(3840, 2160) == true }.getOrDefault(false)
            }
        }
    }.getOrDefault(true)
}

/** The best copy worth playing on this TV, as a [com.novabox.tv.data.Variants] rank. */
fun variantMaxRank(resolution: String?): Int =
    com.novabox.tv.data.Variants.maxRankFor(maxVideoSize(resolution)?.second, canDecode4k)
