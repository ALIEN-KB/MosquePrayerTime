package com.mosqueprayertime.core

/** Whether the user prayed a given prayer on a given day. */
enum class PrayerStatus { PRAYED, PRAYED_LATE, MISSED }

/** How a [PrayerStatus] was recorded. Manual edits always win over automatic ones. */
enum class LogSource { ALARM_IM_GOING, CHECK_IN, MANUAL, AUTO_MISSED }
