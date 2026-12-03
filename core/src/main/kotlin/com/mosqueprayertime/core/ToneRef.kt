package com.mosqueprayertime.core

/**
 * Which sound an alarm plays. Stored as a string in the prayer rule (per-prayer tone) and in
 * settings (default tone). Unknown or broken values fall back to [Default].
 */
sealed interface ToneRef {
    /** The phone's default alarm sound. */
    data object Default : ToneRef
    /** A sound shipped with the app (res/raw/tone_<name>.ogg). */
    data class BuiltIn(val name: String) : ToneRef
    /** A sound already on the phone (RingtoneManager URI). */
    data class System(val uri: String, val title: String) : ToneRef
    /** A file the user picked, copied into the app's storage so it survives the original being moved. */
    data class UserFile(val fileName: String, val title: String) : ToneRef

    fun serialize(): String? = when (this) {
        Default -> null
        is BuiltIn -> "builtin:$name"
        is System -> "system:$uri\n$title"
        is UserFile -> "file:$fileName\n$title"
    }

    companion object {
        val builtIns = listOf(
            BuiltIn("chime") to "Soft chime",
            BuiltIn("morning_bells") to "Morning bells",
            BuiltIn("gentle_rise") to "Gentle rise",
            BuiltIn("classic") to "Classic alarm",
        )

        fun parse(value: String?): ToneRef {
            if (value.isNullOrBlank()) return Default
            val kind = value.substringBefore(':')
            val rest = value.substringAfter(':', "")
            val main = rest.substringBefore('\n')
            val title = rest.substringAfter('\n', main)
            return when {
                main.isEmpty() -> Default
                kind == "builtin" -> BuiltIn(main)
                kind == "system" -> System(main, title)
                kind == "file" && !main.contains('/') && !main.startsWith(".") -> UserFile(main, title)
                else -> Default
            }
        }
    }
}

fun ToneRef.label(): String = when (this) {
    ToneRef.Default -> "Phone's alarm sound"
    is ToneRef.BuiltIn -> ToneRef.builtIns.firstOrNull { it.first == this }?.second ?: name
    is ToneRef.System -> title
    is ToneRef.UserFile -> title
}
