package com.presssix.aether

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/** A saved audio item, or a bookmark when TikTok only shares a URL. */
data class AetherTrack(
    val id: String,
    val title: String,
    val filePath: String = "",
    val publicUri: String = "",
    val sourceUrl: String = "",
    val createdAt: Long = System.currentTimeMillis()
) {
    val isAudio: Boolean get() = filePath.isNotBlank()
}

object AetherStorage {
    private const val PREFS = "aether_library"
    private const val TRACKS = "tracks_json"
    private const val SETTINGS = "aether_settings"

    fun loadTracks(context: Context): List<AetherTrack> {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(TRACKS, "[]") ?: "[]"
        return try {
            val array = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.getJSONObject(i)
                    add(AetherTrack(
                        id = item.optString("id"),
                        title = item.optString("title", "Untitled"),
                        filePath = item.optString("filePath"),
                        publicUri = item.optString("publicUri"),
                        sourceUrl = item.optString("sourceUrl"),
                        createdAt = item.optLong("createdAt")
                    ))
                }
            }
        } catch (_: Exception) { emptyList() }
    }

    fun saveTracks(context: Context, tracks: List<AetherTrack>) {
        val array = org.json.JSONArray()
        tracks.forEach { track ->
            array.put(org.json.JSONObject().apply {
                put("id", track.id)
                put("title", track.title)
                put("filePath", track.filePath)
                put("publicUri", track.publicUri)
                put("sourceUrl", track.sourceUrl)
                put("createdAt", track.createdAt)
            })
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString(TRACKS, array.toString()).apply()
    }

    fun getSetting(context: Context, key: String, fallback: String): String =
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getString(key, fallback) ?: fallback

    fun putSetting(context: Context, key: String, value: String) {
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putString(key, value).apply()
    }

    fun getBoolean(context: Context, key: String, fallback: Boolean): Boolean =
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getBoolean(key, fallback)

    fun putBoolean(context: Context, key: String, value: Boolean) {
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putBoolean(key, value).apply()
    }

    fun getFloat(context: Context, key: String, fallback: Float): Float =
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).getFloat(key, fallback)

    fun putFloat(context: Context, key: String, value: Float) {
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit().putFloat(key, value).apply()
    }

    fun displayName(context: Context, uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) { null }

    /** Copies audio the user explicitly shared or selected into app-private storage and Music/Aether. */
    fun importAudio(context: Context, uri: Uri): AetherTrack {
        val id = UUID.randomUUID().toString()
        val originalName = displayName(context, uri) ?: "Aether audio $id.m4a"
        val ext = originalName.substringAfterLast('.', "m4a").lowercase().takeIf { it.matches(Regex("[a-z0-9]{2,5}")) } ?: "m4a"
        val title = originalName.substringBeforeLast('.', originalName).ifBlank { "Untitled audio" }
        val target = File(File(context.filesDir, "audio").apply { mkdirs() }, "$id.$ext")
        context.contentResolver.openInputStream(uri).use { input ->
            val stream = requireNotNull(input) { "Android could not open the shared audio file." }
            FileOutputStream(target).use { output -> stream.copyTo(output) }
        }
        val mime = context.contentResolver.getType(uri) ?: when (ext) {
            "mp3" -> "audio/mpeg"
            "wav" -> "audio/wav"
            "ogg" -> "audio/ogg"
            else -> "audio/mp4"
        }
        val publicUri = publishToMusic(context, target, "$title.$ext", mime)
        return AetherTrack(id, title, target.absolutePath, publicUri?.toString().orEmpty())
    }

    /** Extracts the audio track from a video file that the user shared or selected. This does not download from TikTok URLs. */
    fun extractAudioFromVideo(context: Context, uri: Uri): AetherTrack {
        val id = UUID.randomUUID().toString()
        val sourceName = displayName(context, uri) ?: "Shared video"
        val title = sourceName.substringBeforeLast('.', sourceName).ifBlank { "Video audio" }
        val target = File(File(context.filesDir, "audio").apply { mkdirs() }, "$id.m4a")
        val extractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        try {
            extractor.setDataSource(context, uri, null)
            var audioTrack = -1
            var format: MediaFormat? = null
            for (index in 0 until extractor.trackCount) {
                val candidate = extractor.getTrackFormat(index)
                val mime = candidate.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrack = index
                    format = candidate
                    break
                }
            }
            require(audioTrack >= 0) { "This video did not contain an audio track." }
            val audioFormat = requireNotNull(format) { "Could not read the video's audio format." }
            extractor.selectTrack(audioTrack)
            val muxerInstance = MediaMuxer(target.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = muxerInstance
            val outputTrack = muxerInstance.addTrack(audioFormat)
            muxerInstance.start()
            muxerStarted = true

            val maxBuffer = if (format.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE))
                format.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE).coerceIn(256 * 1024, 8 * 1024 * 1024)
            else 2 * 1024 * 1024
            val buffer = java.nio.ByteBuffer.allocate(maxBuffer)
            val info = MediaCodec.BufferInfo()
            while (true) {
                buffer.clear()
                val size = extractor.readSampleData(buffer, 0)
                if (size < 0) break
                info.offset = 0
                info.size = size
                info.presentationTimeUs = extractor.sampleTime
                info.flags = extractor.sampleFlags
                if (info.presentationTimeUs >= 0L && size > 0) {
                    muxerInstance.writeSampleData(outputTrack, buffer, info)
                }
                if (!extractor.advance()) break
            }
            muxerInstance.stop()
            muxerStarted = false
        } finally {
            if (muxerStarted) try { muxer?.stop() } catch (_: Exception) { }
            try { muxer?.release() } catch (_: Exception) { }
            extractor.release()
        }
        require(target.exists() && target.length() > 0L) { "Could not extract audio from this video." }
        val publicUri = publishToMusic(context, target, "$title.m4a", "audio/mp4")
        return AetherTrack(id, title, target.absolutePath, publicUri?.toString().orEmpty())
    }

    private fun publishToMusic(context: Context, source: File, displayName: String, mime: String): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Audio.Media.MIME_TYPE, mime)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/Aether")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            resolver.openOutputStream(uri)?.use { output -> source.inputStream().use { it.copyTo(output) } }
                ?: throw IllegalStateException("Could not create the Music/Aether file.")
            val ready = ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }
            resolver.update(uri, ready, null, null)
            return uri
        } catch (error: Exception) {
            resolver.delete(uri, null, null)
            throw error
        }
    }
}
