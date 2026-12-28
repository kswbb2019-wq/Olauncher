package app.olauncher.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class TaskRolloverTest {

    private fun task(id: String, date: String, done: Boolean = false, deleted: Boolean = false) =
        Task(id, date, null, id, null, null, done, deleted, "2026-12-01T00:00:00.000Z")

    @Test
    fun `a to-do day ends at midnight`() {
        val seoul = TimeZone.getTimeZone("Asia/Seoul")
        // 2026-12-21 23:59 and 2026-12-22 00:00 in Seoul
        assertEquals("2026-12-21", TaskRollover.today(1_797_865_140_000, seoul))
        assertEquals("2026-12-22", TaskRollover.today(1_797_865_200_000, seoul))
    }

    @Test
    fun `next Saturday after the day`() {
        assertEquals("2026-12-26", TaskRollover.saturdayAfter("2026-12-21", "2026-12-22")) // Monday
        assertEquals("2026-12-26", TaskRollover.saturdayAfter("2026-12-25", "2026-12-26")) // Friday, on Saturday itself
        assertEquals("2027-01-02", TaskRollover.saturdayAfter("2026-12-26", "2026-12-27")) // Saturday: a week on
        assertEquals("2027-01-02", TaskRollover.saturdayAfter("2026-12-27", "2026-12-28")) // Sunday
        assertEquals("2027-01-02", TaskRollover.saturdayAfter("2026-12-31", "2027-01-01")) // over the new year
    }

    @Test
    fun `a Saturday already past gives the coming one`() {
        assertEquals("2026-12-26", TaskRollover.saturdayAfter("2026-12-01", "2026-12-21"))
        assertEquals("2026-12-26", TaskRollover.saturdayAfter("2026-12-01", "2026-12-26"))
        assertEquals(null, TaskRollover.saturdayAfter("someday", "2026-12-21"))
    }

    @Test
    fun `only unfinished tasks of past days from since move`() {
        val tasks = listOf(
            task("open", "2026-12-21"),
            task("done", "2026-12-21", done = true),
            task("deleted", "2026-12-21", deleted = true),
            task("old", "2026-12-04"),
            task("today", "2026-12-22"),
            task("later", "2026-12-26"),
        )
        val moved = TaskRollover.apply(tasks, "2026-12-22", "2026-12-21", "2026-12-21T19:00:00.000Z")
        assertEquals(task("open", "2026-12-26").copy(updatedAt = "2026-12-21T19:00:00.000Z"), moved[0])
        assertEquals(tasks.drop(1), moved.drop(1))
        // Moving again changes nothing
        assertEquals(moved, TaskRollover.apply(moved, "2026-12-22", "2026-12-21", "2026-12-22T09:00:00.000Z"))
    }

    @Test
    fun `adds days over months and years`() {
        assertEquals("2026-12-31", TaskRollover.addDays("2027-01-01", -1))
        assertEquals("2028-02-29", TaskRollover.addDays("2028-02-28", 1))
    }
}
