@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package com.cfsstudio.videoeditor

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.transformer.EncoderUtil
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class Info(val width: Int, val height: Int, val durationMs: Long)

private fun readInfo(context: android.content.Context, uri: Uri): Info? {
    val r = MediaMetadataRetriever()
    return try {
        r.setDataSource(context, uri)
        fun num(k: Int) = r.extractMetadata(k)?.toLongOrNull() ?: 0L
        val w = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt()
        val h = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt()
        val turned = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION) % 180 != 0L
        val d = num(MediaMetadataRetriever.METADATA_KEY_DURATION)
        if (w <= 0 || h <= 0 || d <= 0) null
        else Info(if (turned) h else w, if (turned) w else h, d)
    } catch (e: Exception) {
        null
    } finally {
        r.release()
    }
}

private fun readFps(context: android.content.Context, uri: Uri): Int {
    val extractor = android.media.MediaExtractor()
    return try {
        extractor.setDataSource(context, uri, null)
        (0 until extractor.trackCount).map { extractor.getTrackFormat(it) }
            .first { it.getString("mime")!!.startsWith("video/") }
            .getInteger("frame-rate")
    } catch (e: Exception) {
        0
    } finally {
        extractor.release()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Editor(uri: Uri, saved: org.json.JSONObject? = null) {
    val context = LocalContext.current
    val info = remember { readInfo(context, uri) }
    if (info == null) {
        Text("This video format is not supported.")
        return
    }
    var range by remember { mutableStateOf(0f..info.durationMs.toFloat()) }
    var speed by remember { mutableFloatStateOf(1f) }
    var rotation by remember { mutableIntStateOf(0) }
    val defaults = remember { context.getSharedPreferences("settings", 0) }
    var resolution by remember { mutableStateOf(defaults.getInt("res", 0).takeIf { it > 0 }) }
    var hevc by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Transformer?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var volume by remember { mutableFloatStateOf(1f) }
    var fps by remember { mutableStateOf(defaults.getInt("fps", 0).takeIf { it > 0 }) }
    var mbps by remember { mutableStateOf(defaults.getInt("mbps", 0).takeIf { it > 0 }) }
    var ratio by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val sourceFps = remember { readFps(context, uri) }
    var music by remember { mutableStateOf<Uri?>(null) }
    val addMusic = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { music = it }
    if (fps != null && fps!! >= sourceFps) fps = null
    var message by remember { mutableStateOf("") }
    var mute by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("None") }
    var flip by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var caption by remember { mutableStateOf("") }
    var second by remember { mutableStateOf<Uri?>(null) }
    val addClip = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) {
            if (readInfo(context, it) != null) second = it else message = "Unsupported video"
        }
    }

    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(Unit) {
        onDispose { job?.cancel(); player.release() }
    }
    val view = LocalView.current
    DisposableEffect(job) {
        view.keepScreenOn = job != null
        onDispose { view.keepScreenOn = false }
    }
    fun item() = MediaItem.Builder().setUri(uri).setClippingConfiguration(
        MediaItem.ClippingConfiguration.Builder()
            .setStartPositionMs(range.start.toLong())
            .setEndPositionMs(range.endInclusive.toLong())
            .build()
    ).build()
    fun reload() {
        player.setMediaItem(item())
        player.prepare()
    }
    LaunchedEffect(Unit) { reload() }
    LaunchedEffect(speed) { player.setPlaybackSpeed(speed) }
    LaunchedEffect(mute) { player.volume = if (mute) 0f else minOf(volume, 1f) }
    LaunchedEffect(volume) { player.volume = if (mute) 0f else minOf(volume, 1f) }
    LaunchedEffect(job) {
        val holder = ProgressHolder()
        while (job != null) {
            if (job?.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) progress = holder.progress
            delay(300)
        }
    }

    fun snapshot(): org.json.JSONObject {
        return org.json.JSONObject()
            .put("uri", uri.toString()).put("start", range.start.toDouble()).put("end", range.endInclusive.toDouble())
            .put("speed", speed.toDouble()).put("volume", volume.toDouble()).put("rotation", rotation)
            .put("res", resolution ?: 0).put("fps", fps ?: 0).put("mbps", mbps ?: 0)
            .put("hevc", hevc).put("mute", mute).put("filter", filter).put("flip", flip).put("caption", caption)
            .put("second", second?.toString() ?: "").put("music", music?.toString() ?: "")
            .put("ratio", ratio?.let { "${it.first}:${it.second}" } ?: "")
    }
    fun restore(p: org.json.JSONObject) {
            range = p.getDouble("start").toFloat()..p.getDouble("end").toFloat()
            speed = p.getDouble("speed").toFloat()
            volume = p.getDouble("volume").toFloat()
            rotation = p.getInt("rotation")
            resolution = p.optInt("res").takeIf { it > 0 }
            fps = p.optInt("fps").takeIf { it > 0 }
            mbps = p.optInt("mbps").takeIf { it > 0 }
            hevc = p.getBoolean("hevc")
            mute = p.getBoolean("mute")
            filter = p.optString("filter", "None")
            flip = p.optBoolean("flip")
            caption = p.getString("caption")
            second = p.optString("second").takeIf { it.isNotEmpty() }?.let(Uri::parse)
            music = p.optString("music").takeIf { it.isNotEmpty() }?.let(Uri::parse)
            ratio = p.optString("ratio").takeIf { it.isNotEmpty() }?.split(":")
                ?.let { it[0].toInt() to it[1].toInt() }
            reload()
    }
    val history = remember { mutableStateListOf<String>() }
    var position by remember { mutableIntStateOf(-1) }
    fun commit() {
        val now = snapshot().toString()
        if (history.getOrNull(position) == now) return
        while (history.size > position + 1) history.removeAt(history.lastIndex)
        history.add(now)
        position++
    }
    fun step(by: Int) {
        commit()
        val next = position + by
        if (next in history.indices) {
            position = next
            restore(org.json.JSONObject(history[next]))
        }
    }
    val current = snapshot().toString()
    LaunchedEffect(current) {
        delay(700)
        commit()
    }
    LaunchedEffect(Unit) { saved?.let { restore(it) } }

    AndroidView(
        factory = { PlayerView(it).apply { this.player = player } },
        modifier = Modifier.fillMaxWidth().height(240.dp)
    )
    Text("Trim: %.1f s to %.1f s".format(range.start / 1000, range.endInclusive / 1000))
    RangeSlider(
        value = range,
        onValueChange = { if (it.endInclusive - it.start >= 500f) range = it },
        onValueChangeFinished = { reload() },
        valueRange = 0f..info.durationMs.toFloat(),
        enabled = job == null
    )
    FilledTonalButton(onClick = {
        val at = range.start.toLong() + player.currentPosition
        scope.launch { message = saveFrame(context, uri, at) }
    }) { Text("Save current frame as photo") }
    Choices("Speed", listOf(0.5f, 1f, 1.5f, 2f), speed, { "${it}x" }) { speed = it }
    Choices("Rotate left (seen in export)", listOf(0, 90, 180, 270), rotation, { "$it°" }) { rotation = it }

    val sideways = rotation % 180 != 0
    val outW = if (sideways) info.height else info.width
    val outH = if (sideways) info.width else info.height
    val sizes = listOf<Int?>(null) + listOf(480, 720, 1080, 1440, 2160).filter { it <= minOf(outW, outH) }
    if (resolution !in sizes) resolution = null
    Text("Export settings", style = MaterialTheme.typography.headlineSmall)
    Text("Your video: ${info.width}x${info.height}, $sourceFps FPS. Higher values than the source are hidden. " +
        "The file is saved as MP4 at the quality you choose.")
    Choices("Resolution", sizes, resolution, { if (it == null) "Original" else resName(it) }) { resolution = it }
    val canHevc = remember { EncoderUtil.getSupportedEncoders(MimeTypes.VIDEO_H265).isNotEmpty() }
    Choices("Codec", if (canHevc) listOf(false, true) else listOf(false), hevc,
        { if (it) "H.265" else "H.264" }) { hevc = it }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(selected = mute, onClick = { mute = !mute }, label = { Text("Mute") })
        FilterChip(selected = flip, onClick = { flip = !flip }, label = { Text("Flip (mirror)") })
    }
    Choices("Filter (seen in export)",
        listOf("None", "Black & white", "Warm", "Cool", "Vivid", "Bright", "Contrast", "Invert"),
        filter, { it }) { filter = it }
    OutlinedTextField(caption, { caption = it }, Modifier.fillMaxWidth(), label = { Text("Text on video") })
    FilledTonalButton(onClick = { if (second == null) addClip.launch(arrayOf("video/*")) else second = null }) {
        Text(if (second == null) "Merge: add a second video" else "Remove second video")
    }

    Text("Volume: ${(volume * 100).toInt()}%")
    Slider(volume, { volume = it }, valueRange = 0f..2f, enabled = !mute)
    Choices("Crop (center)", listOf(null, 1 to 1, 16 to 9, 9 to 16), ratio,
        { if (it == null) "None" else "${it.first}:${it.second}" }) { ratio = it }
    Choices("Frame rate", listOf<Int?>(null) + listOf(24, 30, 60, 90, 120).filter { it < sourceFps }, fps,
        { if (it == null) "Original" else "$it FPS" }) { fps = it }
    val rates = listOf(null to "Auto", 4 to "Standard", 8 to "High", 16 to "Very High", 35 to "Maximum")
    Choices("Quality (video bitrate)", rates.map { it.first }, mbps,
        { v -> rates.first { it.first == v }.second + if (v == null) "" else " $v Mbps" }) { mbps = it }
    mbps?.let {
        val secondMs = second?.let { u -> readInfo(context, u)?.durationMs } ?: 0L
        val seconds = (range.endInclusive - range.start + secondMs) / 1000 / speed
        Text("Estimated size: about %.0f MB".format((it * 1_000_000 + 128_000) * seconds / 8 / 1_000_000))
    }

    FilledTonalButton(onClick = { if (music == null) addMusic.launch(arrayOf("audio/*")) else music = null }) {
        Text(if (music == null) "Add music you own or licensed" else "Remove music")
    }

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = { step(-1) }, enabled = job == null) { Text("Undo") }
        FilledTonalButton(onClick = { step(1) }, enabled = job == null && position < history.lastIndex) { Text("Redo") }
    }
    FilledTonalButton(onClick = {
        listOfNotNull(uri, second, music).filter { it.scheme == "content" }.forEach {
            runCatching {
                context.contentResolver.takePersistableUriPermission(it, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
        val project = snapshot()
        context.getSharedPreferences("projects", 0).edit()
            .putString(uri.toString(), project.toString()).apply()
        message = "Project saved"
    }) { Text("Save project") }

    if (job == null) {
        Button(onClick = {
            player.pause()
            progress = 0
            message = ""
            val target = resolution?.let { if (outH > outW) it * outH / outW / 2 * 2 else it }
            val items = listOfNotNull(item(), second?.let { MediaItem.fromUri(it) })
            var h = target ?: outH
            var w = outW * h / outH
            ratio?.let { (a, b) ->
                val short = resolution ?: minOf(outW, outH)
                w = if (a >= b) short * a / b else short
                h = if (a >= b) short else short * b / a
                if (resolution == null && (w > outW || h > outH)) {
                    w = minOf(outW, outH * a / b)
                    h = w * b / a
                }
            }
            w = w / 2 * 2
            h = h / 2 * 2
            job = export(context, items, speed, rotation, w, h, hevc, mute, filter, flip, caption,
                volume, fps, mbps, ratio != null, music) {
                job = null
                message = it
            }
        }, Modifier.fillMaxWidth()) { Text("Export: ${resolution?.let { resName(it) } ?: "Original"}, ${fps?.let { "$it FPS" } ?: "original FPS"}") }
    } else {
        LinearProgressIndicator(progress = { progress / 100f }, Modifier.fillMaxWidth())
        FilledTonalButton(onClick = { job?.cancel(); job = null; message = "Export cancelled" }) {
            Text("Cancel ($progress%)")
        }
    }
    Text(message)
}

@Composable
fun <T> Choices(title: String, options: List<T>, selected: T, label: (T) -> String, onPick: (T) -> Unit) {
    Text(title, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach {
            FilterChip(selected = it == selected, onClick = { onPick(it) }, label = { Text(label(it)) })
        }
    }
}

fun resName(p: Int) = when (p) {
    720 -> "720p HD"
    1080 -> "1080p Full HD"
    1440 -> "2K"
    2160 -> "4K"
    else -> "${p}p"
}
