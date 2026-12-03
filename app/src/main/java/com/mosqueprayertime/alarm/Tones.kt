package com.mosqueprayertime.alarm

import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.provider.OpenableColumns
import com.mosqueprayertime.R
import com.mosqueprayertime.core.ToneRef
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** Finds, imports and previews alarm tones. */
object Tones {
    private const val MAX_FILE_BYTES = 20L * 1024 * 1024

    private val builtInRes = mapOf(
        "chime" to R.raw.tone_chime,
        "morning_bells" to R.raw.tone_morning_bells,
        "gentle_rise" to R.raw.tone_gentle_rise,
        "classic" to R.raw.tone_classic,
    )

    val alarmAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ALARM)
        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
        .build()

    fun dir(context: Context) = File(context.filesDir, "tones").apply { mkdirs() }

    /** Sounds to try in order: the chosen tone, then the phone's defaults, so an alarm is never silent. */
    fun candidates(context: Context, tone: ToneRef): List<Uri> {
        val chosen: Uri? = when (tone) {
            ToneRef.Default -> null
            is ToneRef.BuiltIn -> builtInRes[tone.name]?.let { Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://${context.packageName}/$it") }
            is ToneRef.System -> Uri.parse(tone.uri)
            is ToneRef.UserFile -> File(dir(context), tone.fileName).takeIf { it.isFile }?.let(Uri::fromFile)
        }
        return listOfNotNull(
            chosen,
            RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE),
            RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
        ).distinct()
    }

    /** Alarm and ringtone sounds already on the phone. */
    fun phoneSounds(context: Context): List<ToneRef.System> {
        val out = LinkedHashMap<String, ToneRef.System>()
        for (type in listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_RINGTONE)) {
            runCatching {
                val rm = RingtoneManager(context).apply { setType(type) }
                rm.cursor.use { c ->
                    while (c.moveToNext()) {
                        val uri = rm.getRingtoneUri(c.position).toString()
                        out.putIfAbsent(uri, ToneRef.System(uri, c.getString(RingtoneManager.TITLE_COLUMN_INDEX)))
                    }
                }
            }
        }
        return out.values.toList()
    }

    /**
     * Copies a picked audio file into app storage. The copy keeps working if the user later moves
     * or deletes the original, and needs no lasting permission to it.
     */
    suspend fun import(context: Context, source: Uri): ToneRef.UserFile? = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val name = resolver.query(source, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        } ?: "Tone"
        val ext = name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(5)
        val file = File(dir(context), "tone-${System.currentTimeMillis()}" + if (ext.isNotEmpty()) ".$ext" else "")
        try {
            val input = resolver.openInputStream(source) ?: return@withContext null
            input.use { inp ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var total = 0L
                    while (true) {
                        val n = inp.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > MAX_FILE_BYTES) throw IllegalArgumentException("too large")
                        out.write(buf, 0, n)
                    }
                }
            }
            // Make sure it actually plays before accepting it.
            MediaPlayer().apply { setDataSource(file.path); prepare(); release() }
            ToneRef.UserFile(file.name, name.substringBeforeLast('.'))
        } catch (e: Exception) {
            file.delete()
            null
        }
    }

    /** Plays one tone at a time, for previews in the picker. */
    class Previewer(private val context: Context) {
        private var player: MediaPlayer? = null

        fun play(tone: ToneRef) {
            stop()
            for (uri in candidates(context, tone)) {
                val mp = MediaPlayer()
                try {
                    mp.setAudioAttributes(alarmAttributes)
                    mp.setDataSource(context, uri)
                    mp.prepare()
                    mp.start()
                    player = mp
                    return
                } catch (e: Exception) {
                    mp.release()
                }
            }
        }

        fun stop() {
            player?.let { runCatching { it.stop() }; it.release() }
            player = null
        }
    }
}
