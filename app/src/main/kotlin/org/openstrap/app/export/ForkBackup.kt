package org.openstrap.app.export

import org.json.JSONArray
import org.json.JSONObject
import org.openstrap.app.data.ForkFitnessTest
import org.openstrap.app.data.ForkProgressHistory
import java.io.File

/**
 * What the fork (jptorres-emp/openstrap) keeps in files of its own, carried by a backup's [SettingsBackup.FILE] under
 * "fork", which the original skips: the workouts marked as fitness tests and the progress history's weeks. [dir] is the
 * app's files. A restore only adds: the phone's own marks stay, and its weeks as [ForkProgressHistory.merge] has them.
 */
object ForkBackup {
    private const val KEY = "fork"
    private const val TESTS = "tests"
    private const val PROGRESS = "progress"

    /** The settings file [json] with the fork's part in it. */
    fun add(json: String, dir: File): String {
        val tests = ForkFitnessTest.Marks.read(File(dir, ForkFitnessTest.Marks.FILE))
        val weeks = ForkProgressHistory.read(File(dir, ForkProgressHistory.FILE))
        if (tests.isEmpty() && weeks.isEmpty()) return json
        val fork = JSONObject().put(TESTS, JSONArray(tests.sorted())).put(PROGRESS, JSONObject(ForkProgressHistory.format(weeks)))
        return JSONObject(json).put(KEY, fork).toString(2)
    }

    /** Puts the fork's part of [json] back into [dir]; whether that changed anything. */
    fun restore(json: String, dir: File): Boolean {
        val fork = JSONObject(json).optJSONObject(KEY) ?: return false
        val marks = File(dir, ForkFitnessTest.Marks.FILE)
        val history = File(dir, ForkProgressHistory.FILE)
        val before = ForkFitnessTest.Marks.read(marks) to ForkProgressHistory.read(history)
        fork.optJSONArray(TESTS)?.let { a ->
            ForkFitnessTest.Marks.add(marks, (0 until a.length()).map { a.optLong(it) }.filter { it > 0 })
        }
        fork.optJSONObject(PROGRESS)?.let {
            // The phone's own weeks go over the backup's.
            val merged = ForkProgressHistory.merge(ForkProgressHistory.parse(it.toString()), before.second)
            ForkProgressHistory.update(history, merged)
        }
        return before != ForkFitnessTest.Marks.read(marks) to ForkProgressHistory.read(history)
    }

    /** [restore], where a damaged file costs only the fork's part: it says so through [warn]. */
    fun restored(json: String, dir: File, warn: (String) -> Unit): Boolean =
        runCatching { restore(json, dir) }.onFailure { warn("restore: the fork's files not restored: $it") }.getOrDefault(false)
}
