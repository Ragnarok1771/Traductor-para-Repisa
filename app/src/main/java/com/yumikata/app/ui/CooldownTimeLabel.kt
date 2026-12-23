package com.yumikata.app.ui

import com.yumikata.app.language.UI_LOCALE
import android.content.Context
import java.text.SimpleDateFormat
import java.time.Instant
import java.time.ZoneId
import java.util.Date

object CooldownTimeLabel {
    private const val DAY_MS = 24L * 60 * 60 * 1000

    /** True when [retryAt] is less than 24h after [nowMs]: the label is a
     *  time, not a date. */
    fun isWithinDay(retryAt: Long, nowMs: Long): Boolean = retryAt - nowMs < DAY_MS

    fun format(context: Context, retryAt: Long, nowMs: Long = System.currentTimeMillis()): String =
        if (isWithinDay(retryAt, nowMs)) {
            android.text.format.DateFormat.getTimeFormat(context).format(Date(retryAt))
        } else {
            SimpleDateFormat("d 'de' MMMM", UI_LOCALE).format(Date(retryAt))
        }

}
