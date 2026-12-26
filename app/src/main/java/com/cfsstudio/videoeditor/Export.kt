@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cfsstudio.videoeditor

import android.content.ContentValues
import android.content.Context
import android.graphics.Color
import android.text.SpannableString
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.TextOverlay
import androidx.media3.effect.TextureOverlay
import com.google.common.collect.ImmutableList
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.SpeedChangeEffect
import androidx.media3.transformer.*
import java.io.File

fun export(
    context: Context, items: List<MediaItem>, speed: Float, rotation: Int,
    width: Int, height: Int, hevc: Boolean, mute: Boolean, filter: String, flip: Boolean, caption: String,
    volume: Float, fps: Int?, mbps: Int?, crop: Boolean, music: android.net.Uri?, done: (String) -> Unit
): Transformer {
    fun edited(item: MediaItem, first: Boolean): EditedMediaItem {
        val video = mutableListOf<Effect>()
        val audio = mutableListOf<AudioProcessor>()
        if (speed != 1f) {
            video += SpeedChangeEffect(speed)
            audio += SonicAudioProcessor().apply { setSpeed(speed) }
        }
        if (first && rotation != 0) {
            video += ScaleAndRotateTransformation.Builder().setRotationDegrees(rotation.toFloat()).build()
        }
        if (volume != 1f) {
            val mixer = ChannelMixingAudioProcessor()
            for (n in 1..2) mixer.putChannelMixingMatrix(ChannelMixingMatrix.create(n, n).scaleBy(volume))
            audio += mixer
        }
        if (fps != null) video += FrameDropEffect.createDefaultFrameDropEffect(fps.toFloat())
        video += Presentation.createForWidthAndHeight(
            width, height,
            if (crop) Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP else Presentation.LAYOUT_SCALE_TO_FIT
        )
        if (flip) video += ScaleAndRotateTransformation.Builder().setScale(-1f, 1f).build()
        fun tint(r: Float, b: Float) = RgbAdjustment.Builder().setRedScale(r).setBlueScale(b).build()
        when (filter) {
            "Black & white" -> video += RgbFilter.createGrayscaleFilter()
            "Invert" -> video += RgbFilter.createInvertedFilter()
            "Warm" -> video += tint(1.15f, 0.85f)
            "Cool" -> video += tint(0.85f, 1.15f)
            "Vivid" -> video += HslAdjustment.Builder().adjustSaturation(35f).build()
            "Bright" -> video += Brightness(0.12f)
            "Contrast" -> video += Contrast(0.25f)
        }
        if (caption.isNotBlank()) {
            val text = SpannableString(caption)
            text.setSpan(AbsoluteSizeSpan(height / 15), 0, text.length, 0)
            text.setSpan(ForegroundColorSpan(Color.WHITE), 0, text.length, 0)
            video += OverlayEffect(ImmutableList.of<TextureOverlay>(TextOverlay.createStaticTextOverlay(text)))
        }
        return EditedMediaItem.Builder(item).setRemoveAudio(mute).setEffects(Effects(audio, video)).build()
    }

    val temp = File(context.cacheDir, "cfs_${System.currentTimeMillis()}.mp4")
    val encoders = DefaultEncoderFactory.Builder(context)
    if (mbps != null) {
        encoders.setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(mbps * 1_000_000).build())
    }
    val transformer = Transformer.Builder(context)
        .setEncoderFactory(encoders.build())
        .setVideoMimeType(if (hevc) MimeTypes.VIDEO_H265 else MimeTypes.VIDEO_H264)
        .setAudioMimeType(MimeTypes.AUDIO_AAC)
        .addListener(object : Transformer.Listener {
            override fun onCompleted(composition: Composition, result: ExportResult) {
                done(
                    try {
                        save(context, temp)
                        "Saved to Movies/CFS Studio"
                    } catch (e: Exception) {
                        "Could not save: ${e.message}"
                    } finally {
                        temp.delete()
                    }
                )
            }

            override fun onError(composition: Composition, result: ExportResult, exception: ExportException) {
                temp.delete()
                done("Export failed: ${exception.errorCodeName}")
            }
        })
        .build()
    val clips = items.mapIndexed { i, item -> edited(item, i == 0) }
    val tracks = mutableListOf(EditedMediaItemSequence(clips))
    if (music != null) {
        val song = EditedMediaItem.Builder(MediaItem.fromUri(music)).setRemoveVideo(true).build()
        tracks += EditedMediaItemSequence(listOf(song), true)
    }
    transformer.start(Composition.Builder(tracks).build(), temp.absolutePath)
    return transformer
}

private fun save(context: Context, file: File) {
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CFS Studio")
    }
    val resolver = context.contentResolver
    val uri = checkNotNull(resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values))
    try {
        checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}
