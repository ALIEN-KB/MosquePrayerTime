package com.mosqueprayertime.core

/**
 * One scheduled alarm and, once it rang, when it actually rang. The app writes a row when it
 * schedules an alarm and fills [firedAtMillis] when the alarm fires.
 */
data class FireRecord(
    val key: String,
    val scheduledAtMillis: Long,
    val firedAtMillis: Long?,
)

enum class FireOutcome { ON_TIME, LATE, MISSED, UNKNOWN_PHONE_RESTARTED, PENDING }

data class ReliabilityReport(
    val late: List<FireRecord>,
    val missed: List<FireRecord>,
    val checked: Int,
) {
    val healthy get() = late.isEmpty() && missed.isEmpty()
}

/**
 * Detects phones that delay or kill alarms (common with aggressive battery savers on
 * Xiaomi, Oppo, Vivo, Realme, Infinix, Tecno...).
 */
object FireLogAnalyzer {
    const val LATE_THRESHOLD_MILLIS = 2 * 60_000L
    /** Grace period before an unfired alarm counts as missed. */
    const val MISSED_GRACE_MILLIS = 5 * 60_000L

    /**
     * @param bootTimeMillis when the phone last started. An alarm due before a restart may have
     * been missed because the phone was off, which is not the app's fault, so it is not counted.
     */
    fun outcome(r: FireRecord, nowMillis: Long, bootTimeMillis: Long): FireOutcome {
        val fired = r.firedAtMillis
        return when {
            fired != null && fired - r.scheduledAtMillis > LATE_THRESHOLD_MILLIS -> FireOutcome.LATE
            fired != null -> FireOutcome.ON_TIME
            nowMillis - r.scheduledAtMillis < MISSED_GRACE_MILLIS -> FireOutcome.PENDING
            bootTimeMillis > r.scheduledAtMillis -> FireOutcome.UNKNOWN_PHONE_RESTARTED
            else -> FireOutcome.MISSED
        }
    }

    fun report(records: List<FireRecord>, nowMillis: Long, bootTimeMillis: Long): ReliabilityReport {
        val outcomes = records.map { it to outcome(it, nowMillis, bootTimeMillis) }
        return ReliabilityReport(
            late = outcomes.filter { it.second == FireOutcome.LATE }.map { it.first },
            missed = outcomes.filter { it.second == FireOutcome.MISSED }.map { it.first },
            checked = outcomes.count { it.second != FireOutcome.PENDING },
        )
    }
}
