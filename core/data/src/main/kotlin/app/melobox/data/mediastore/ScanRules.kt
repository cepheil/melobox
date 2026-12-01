package app.melobox.data.mediastore

import java.util.Locale

/**
 * Which MediaStore audio goes into the library. Folders are paths relative to a volume
 * ("Music/", "Download/Telegram/"), matched as case-insensitive prefixes on whole segments,
 * so "Music/" covers "Music/Kino/" but not "MusicVideos/".
 */
data class ScanRules(
    val mode: Mode = Mode.ALL_EXCEPT_EXCLUDED,
    /** Used only in [Mode.ONLY_INCLUDED]. */
    val included: Set<String> = emptySet(),
    /** Always applied, also inside included folders. */
    val excluded: Set<String> = DEFAULT_EXCLUDED,
    /** Shorter tracks are skipped: voice notes, jingles, sound effects. 0 disables. */
    val minDurationMs: Long = DEFAULT_MIN_DURATION_MS,
    val skipRecordings: Boolean = true,
) {
    enum class Mode { ALL_EXCEPT_EXCLUDED, ONLY_INCLUDED }

    enum class Verdict { ACCEPT, EXCLUDED_FOLDER, NOT_INCLUDED, TOO_SHORT, RECORDING }

    fun check(row: MediaStoreRow): Verdict {
        if (skipRecordings && row.isRecording) return Verdict.RECORDING
        val durationMs = row.durationMs ?: 0
        // Unknown duration (0) is not "short": MediaStore sometimes hasn't parsed the file yet.
        if (minDurationMs > 0 && durationMs in 1 until minDurationMs) return Verdict.TOO_SHORT
        val folder = normalize(row.folder ?: "")
        // A blank exclusion would match every folder; it is ignored rather than hiding everything.
        if (excluded.any { normalize(it).let { e -> e.isNotEmpty() && folder.startsWith(e) } }) return Verdict.EXCLUDED_FOLDER
        if (mode == Mode.ONLY_INCLUDED && included.none { folder.startsWith(normalize(it)) }) return Verdict.NOT_INCLUDED
        return Verdict.ACCEPT
    }

    companion object {
        const val DEFAULT_MIN_DURATION_MS = 20_000L

        /** Voice notes, recorder output and system sounds that Android often flags as music. */
        val DEFAULT_EXCLUDED = setOf(
            "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes/",
            "Android/media/com.whatsapp.w4b/WhatsApp Business/Media/WhatsApp Business Voice Notes/",
            "WhatsApp/Media/WhatsApp Voice Notes/",
            "Recordings/",
            "MIUI/sound_recorder/",
            "Ringtones/",
            "Notifications/",
            "Alarms/",
        )

        /** Lowercase with a trailing slash, so prefix checks match whole folder names. */
        fun normalize(folder: String): String {
            val f = folder.trim().trim('/').lowercase(Locale.ROOT)
            return if (f.isEmpty()) "" else "$f/"
        }
    }
}
