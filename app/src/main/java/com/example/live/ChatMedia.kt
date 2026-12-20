package com.example.live

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/** A photo ready to send: JPEG bytes no larger than [ChatImages.MAX_EDGE] on the long side. */
class PreparedImage(val bytes: ByteArray, val width: Int, val height: Int)

object ChatImages {
    const val MAX_EDGE = 1280
    const val QUALITY = 80

    /** Target size for a photo whose long side is capped at [maxEdge], keeping its shape. */
    fun scaledSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val longest = maxOf(width, height)
        if (longest <= maxEdge) return width to height
        val scale = maxEdge.toDouble() / longest
        return maxOf(1, (width * scale).toInt()) to maxOf(1, (height * scale).toInt())
    }

    suspend fun fromUri(context: Context, uri: Uri): PreparedImage? = withContext(Dispatchers.IO) {
        runCatching {
            val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val src = ImageDecoder.createSource(context.contentResolver, uri)
                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                    val (w, h) = scaledSize(info.size.width, info.size.height)
                    decoder.setTargetSize(w, h)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }
            } else {
                decodeSampled(context, uri) ?: return@runCatching null
            }
            fromBitmap(bitmap)
        }.getOrNull()
    }

    /**
     * Android 7–8: reads the size first, then decodes at a power-of-two sample size, so a 50 MP photo
     * never loads at full resolution (the old MediaStore.getBitmap did, which could run out of memory).
     */
    private fun decodeSampled(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight) }
        return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    /** Largest power of two that keeps the long side at or above [maxEdge] (the exact scale happens after). */
    fun sampleSize(width: Int, height: Int, maxEdge: Int = MAX_EDGE): Int {
        var sample = 1
        val longest = maxOf(width, height)
        while (longest / (sample * 2) >= maxEdge) sample *= 2
        return sample
    }

    fun fromBitmap(source: Bitmap): PreparedImage {
        val (w, h) = scaledSize(source.width, source.height)
        val bitmap = if (w != source.width || h != source.height) Bitmap.createScaledBitmap(source, w, h, true) else source
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, out)
        return PreparedImage(out.toByteArray(), bitmap.width, bitmap.height)
    }

    fun decode(bytes: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
}

/**
 * Photos and voice notes of the current session, fetched from the server once and kept in
 * memory (photos) or the app's cache folder (voice notes). Cleared when the session ends.
 */
class MediaCache(private val context: Context, private val api: LiveApi, private val scope: CoroutineScope) {
    private val images = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val loading = mutableMapOf<String, Job>()
    private val _version = MutableStateFlow(0)
    /** Bumps whenever something finishes loading, so the UI can look again. */
    val version: StateFlow<Int> = _version.asStateFlow()
    private val dir = File(context.cacheDir, "chat-media").apply { mkdirs() }

    fun image(key: String): Bitmap? = images.get(key)

    fun voiceFile(key: String): File? = File(dir, "$key.m4a").takeIf { it.exists() && it.length() > 0 }

    /** Keeps my own photo under the id it will have, so it shows instantly instead of re-downloading. */
    suspend fun putImage(key: String, bytes: ByteArray) {
        withContext(Dispatchers.Default) { ChatImages.decode(bytes) }?.let { images.put(key, it) }
        _version.value++
    }

    /** Keeps an already-prepared bitmap (the preview's), so it isn't decoded a second time. */
    fun putBitmap(key: String, bitmap: Bitmap) {
        images.put(key, bitmap)
        _version.value++
    }

    suspend fun putVoiceBytes(key: String, bytes: ByteArray) {
        withContext(Dispatchers.IO) { File(dir, "$key.m4a").writeBytes(bytes) }
        _version.value++
    }

    fun putVoice(key: String, file: File) {
        if (file.exists()) file.copyTo(File(dir, "$key.m4a"), overwrite = true)
        _version.value++
    }

    fun ensure(token: String, mediaId: String, kind: MessageKind) {
        if ((kind == MessageKind.IMAGE && images.get(mediaId) != null) || (kind == MessageKind.VOICE && voiceFile(mediaId) != null)) return
        if (loading[mediaId]?.isActive == true) return
        loading[mediaId] = scope.launch {
            api.downloadMedia(token, mediaId).onSuccess { bytes ->
                if (kind == MessageKind.IMAGE) {
                    withContext(Dispatchers.Default) { ChatImages.decode(bytes) }?.let { images.put(mediaId, it) }
                } else {
                    withContext(Dispatchers.IO) { File(dir, "$mediaId.m4a").writeBytes(bytes) }
                }
                _version.value++
            }
        }
    }

    fun clear() {
        loading.values.forEach { it.cancel() }
        loading.clear()
        images.evictAll()
        dir.listFiles()?.forEach { it.delete() }
        _version.value++
    }
}

/** Records one voice note at a time as AAC in an .m4a file. */
class VoiceRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    val isRecording: Boolean get() = recorder != null

    fun start(): Boolean {
        if (recorder != null) return true
        val f = File(context.cacheDir, "voice-${UUID.randomUUID()}.m4a")
        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return try {
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(44_100)
            r.setAudioEncodingBitRate(48_000)
            r.setMaxDuration(MAX_MS.toInt())
            r.setOutputFile(f.absolutePath)
            r.prepare()
            r.start()
            recorder = r
            file = f
            startedAt = System.currentTimeMillis()
            true
        } catch (e: Exception) {
            r.release()
            f.delete()
            false
        }
    }

    fun elapsedMs(): Long = if (recorder != null) System.currentTimeMillis() - startedAt else 0

    /** Stops and returns the file and its length, or null if it was too short or failed. */
    fun stop(): Pair<File, Long>? {
        val r = recorder ?: return null
        val f = file
        val duration = elapsedMs()
        recorder = null
        file = null
        val ok = try {
            r.stop()
            true
        } catch (e: RuntimeException) {
            false // stopped too soon: no audio was written
        } finally {
            r.release()
        }
        if (!ok || f == null || duration < MIN_MS) {
            f?.delete()
            return null
        }
        return f to duration
    }

    fun cancel() {
        stop()?.first?.delete()
    }

    companion object {
        const val MIN_MS = 700L
        const val MAX_MS = 120_000L
    }
}

data class PlaybackState(val key: String? = null, val playing: Boolean = false, val positionMs: Long = 0, val durationMs: Long = 0)

/** Plays one voice note at a time and reports progress for the bubble's scrubber. */
class VoicePlayer(private val scope: CoroutineScope) {
    private var player: MediaPlayer? = null
    private var ticker: Job? = null
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    fun toggle(key: String, file: File) {
        val s = _state.value
        val p = player
        if (s.key == key && p != null) {
            if (p.isPlaying) {
                p.pause()
                _state.value = s.copy(playing = false)
            } else {
                p.start()
                _state.value = s.copy(playing = true)
                tick()
            }
            return
        }
        release()
        val mp = MediaPlayer()
        try {
            mp.setDataSource(file.absolutePath)
            mp.prepare()
        } catch (e: Exception) {
            mp.release()
            return
        }
        mp.setOnCompletionListener {
            _state.value = _state.value.copy(playing = false, positionMs = 0)
            ticker?.cancel()
        }
        mp.start()
        player = mp
        _state.value = PlaybackState(key, true, 0, mp.duration.toLong())
        tick()
    }

    fun seek(key: String, fraction: Float) {
        val p = player ?: return
        if (_state.value.key != key) return
        val pos = (p.duration * fraction.coerceIn(0f, 1f)).toInt()
        p.seekTo(pos)
        _state.value = _state.value.copy(positionMs = pos.toLong())
    }

    private fun tick() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                val p = player ?: break
                if (!p.isPlaying) break
                _state.value = _state.value.copy(positionMs = p.currentPosition.toLong())
                delay(100)
            }
        }
    }

    fun release() {
        ticker?.cancel()
        player?.release()
        player = null
        _state.value = PlaybackState()
    }
}
