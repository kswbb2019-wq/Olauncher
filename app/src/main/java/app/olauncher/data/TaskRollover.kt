package app.olauncher.data

import java.text.ParseException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

/**
 * Unfinished to-dos of a past day move to the next Saturday (or to the coming Saturday when that
 * is already past). A to-do day ends at 4 in the morning, so late work still counts for the day.
 * Only days from [apply]'s since on move, so old leftovers from before the rule stay where they are.
 * Plain Kotlin so it can be unit tested.
 */
object TaskRollover {

    const val DAY_START_HOUR = 4

    // yyyy-MM-dd of the to-do day at nowMillis: until 4 in the morning still the day before
    fun today(nowMillis: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val calendar = Calendar.getInstance(zone, Locale.US)
        calendar.timeInMillis = nowMillis
        calendar.add(Calendar.HOUR_OF_DAY, -DAY_START_HOUR)
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }.format(calendar.time)
    }

    fun addDays(date: String, days: Int): String? {
        val calendar = parse(date) ?: return null
        calendar.add(Calendar.DAY_OF_MONTH, days)
        return format(calendar)
    }

    // The first Saturday after date, but not before today
    fun saturdayAfter(date: String, today: String): String? {
        val day = parse(date) ?: return null
        do {
            day.add(Calendar.DAY_OF_MONTH, 1)
        } while (day.get(Calendar.DAY_OF_WEEK) != Calendar.SATURDAY)
        if (format(day) >= today) return format(day)
        val from = parse(today) ?: return null
        while (from.get(Calendar.DAY_OF_WEEK) != Calendar.SATURDAY) from.add(Calendar.DAY_OF_MONTH, 1)
        return format(from)
    }

    // Moves unfinished tasks dated from since up to before today; moved ones get updatedAt now
    fun apply(tasks: List<Task>, today: String, since: String, now: String): List<Task> = tasks.map { task ->
        if (task.done || task.deleted || task.date < since || task.date >= today) return@map task
        val saturday = saturdayAfter(task.date, today) ?: return@map task
        task.copy(date = saturday, updatedAt = now)
    }

    private fun parse(date: String): Calendar? = try {
        val parsed = utcFormat().apply { isLenient = false }.parse(date) ?: return null
        Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.US).apply { time = parsed }
    } catch (_: ParseException) {
        null
    }

    private fun format(calendar: Calendar) = utcFormat().format(calendar.time)

    private fun utcFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
}
