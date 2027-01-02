package org.openstrap.app.data

import org.json.JSONArray
import org.json.JSONObject
import org.openstrap.app.data.db.AppWorkout
import org.openstrap.app.data.db.AppWorkoutHeartRate
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The fork's monthly fitness test (jptorres-emp/openstrap): the same submaximal effort, recorded as a workout in the
 * app, once a month. Where nightly signals suggest, this measures (Buchheit 2014; Lamberts 2011):
 * - the heart rate the effort costs ([Result.effortHr], the mean of its last 3 minutes): lower for the same effort is
 *   fitter;
 * - how far it falls in the first minute of rest ([Result.recovery], HRR60): more is fitter.
 *
 * The workout is the protocol: warm up, hold the test's pace for 5 minutes or more, then stand still for 2 minutes and
 * end it. So the effort ends [REST_SECONDS] before the workout does, whatever the warm-up. Tests compare with the last
 * one of the same sport, at the same pace, which only you can keep the same.
 */
object ForkFitnessTest {
    /** The rest that closes the workout, the effort's end before it. */
    const val REST_SECONDS = 120L
    /** The effort's heart rate: its last 3 minutes, past the climb to a steady state. */
    const val EFFORT_SECONDS = 180L
    /** The heart rate at the effort's end and a minute into the rest: 10 s around each. */
    const val POINT_SECONDS = 10L
    const val RECOVERY_AFTER = 60L
    /** The shortest workout a test can be: some warm-up, 5 minutes of effort and the rest. */
    const val MIN_SECONDS = 9 * 60L
    /** Longer is a training session, not a test. */
    const val MAX_SECONDS = 30 * 60L
    /** Heart rate seconds each window needs, of what it spans. */
    const val COVER = 0.6f
    /** Changes past these count (day-to-day noise of each: about 2 bpm and 4 to 5 bpm). */
    const val EFFORT_SAME_BPM = 3
    const val RECOVERY_SAME_BPM = 6
    /** A test a month. */
    const val EVERY_DAYS = 28L
    /** Workouts this recent are offered to be marked as a test. */
    const val CANDIDATE_DAYS = 21L

    /** A test: when, the sport, the effort's heart rate and the fall in the first minute of rest, bpm. */
    data class Result(val start: Long, val date: LocalDate, val sport: Int, val effortHr: Int, val recovery: Int?)

    /** A workout that could be a test, by its start. */
    data class Candidate(val start: Long, val date: LocalDate, val sport: Int, val minutes: Int)

    enum class Verdict { Fitter, Same, LessFit }

    /** The last test against the one before of the same sport. */
    data class Comparison(val now: Result, val before: Result, val verdict: Verdict) {
        val effortDelta: Int get() = now.effortHr - before.effortHr
        val recoveryDelta: Int? get() = now.recovery?.let { n -> before.recovery?.let { n - it } }
    }

    /** The tests, oldest first, the workouts that could be marked, and when the next is due. */
    data class Tests(val results: List<Result>, val candidates: List<Candidate>, val marked: Set<Long>, val due: LocalDate?) {
        /** The last test against the one before of its sport; null with fewer than two. */
        val comparison: Comparison?
            get() = results.lastOrNull()?.let { now ->
                results.dropLast(1).lastOrNull { it.sport == now.sport }?.let { compare(now, it) }
            }

        /** A workout marked since the last test read can't be read as one: its heart rate has gaps, or came by the minute. */
        val unread: Boolean get() = candidates.any { c -> c.start in marked && results.none { it.start >= c.start } }

        /** The tests of the last test's sport, for the line. */
        val sameSport: List<Result>
            get() = results.lastOrNull()?.let { last -> results.filter { it.sport == last.sport } }.orEmpty()
    }

    /** Whether [w] can be a test: ended, unpaused, 9 to 30 minutes. */
    fun fits(w: AppWorkout): Boolean {
        val end = restEnd(w) ?: return false
        return w.pauseRanges.isEmpty() && w.pausedAt == null && (end - w.from) in MIN_SECONDS..MAX_SECONDS
    }

    /**
     * When the test's rest is over: the workout's end, or, for one the app ended at your last movement, [REST_SECONDS]
     * after that, when it went on recording through the minute of recovery. Null when it didn't.
     */
    private fun restEnd(w: AppWorkout): Long? {
        val end = w.end ?: return null
        val recorded = w.recordedEnd ?: end
        return when {
            w.endReason != AppWorkout.END_AUTO && w.endReason != AppWorkout.END_CAR -> end
            recorded >= end + RECOVERY_AFTER + POINT_SECONDS / 2 -> end + REST_SECONDS
            else -> null
        }
    }

    /** [w] read as a test from its heart rate [hr]; null when it doesn't fit or its heart rate is too thin. */
    fun analyse(w: AppWorkout, hr: List<AppWorkoutHeartRate>, zone: ZoneId): Result? {
        val end = restEnd(w)?.takeIf { fits(w) } ?: return null
        val live = hr.filter { !it.fromHistory && HeartRate.isValid(it.bpm) }
        val effortEnd = end - REST_SECONDS
        val effort = mean(live, effortEnd - EFFORT_SECONDS, effortEnd)
        val atEnd = mean(live, effortEnd - POINT_SECONDS, effortEnd)
        val minute = effortEnd + RECOVERY_AFTER
        val minuteOn = mean(live, minute - POINT_SECONDS / 2, minute + POINT_SECONDS / 2)
        val date = Instant.ofEpochSecond(w.from).atZone(zone).toLocalDate()
        return effort?.let { e ->
            Result(w.start, date, w.sportType, Math.round(e), atEnd?.let { a -> minuteOn?.let { Math.round(a - it) } })
        }
    }

    /** [now] against [before]: the effort's heart rate decides, the recovery when the effort's is the same. */
    fun compare(now: Result, before: Result): Comparison {
        val effort = now.effortHr - before.effortHr
        val recovery = now.recovery?.let { n -> before.recovery?.let { n - it } }
        val verdict = when {
            effort <= -EFFORT_SAME_BPM -> Verdict.Fitter
            effort >= EFFORT_SAME_BPM -> Verdict.LessFit
            recovery != null && recovery >= RECOVERY_SAME_BPM -> Verdict.Fitter
            recovery != null && recovery <= -RECOVERY_SAME_BPM -> Verdict.LessFit
            else -> Verdict.Same
        }
        return Comparison(now, before, verdict)
    }

    /** When the next test is due after the last of [results]; null before the first. */
    fun due(results: List<Result>): LocalDate? = results.lastOrNull()?.date?.plusDays(EVERY_DAYS)

    /** The mean of [hr] from [from] up to [to], when it covers [COVER] of the seconds. */
    private fun mean(hr: List<AppWorkoutHeartRate>, from: Long, to: Long): Float? {
        val inside = hr.filter { it.timestamp in from until to }
        return if (inside.size >= COVER * (to - from) && inside.isNotEmpty()) inside.map { it.bpm }.average().toFloat() else null
    }

    /** The workouts marked as tests, by start, kept in a file of the app's. */
    object Marks {
        const val FILE = "fork_tests.json"
        private val lock = Any()

        fun read(file: File): Set<Long> = synchronized(lock) {
            runCatching {
                val a = JSONObject(file.readText()).getJSONArray("tests")
                (0 until a.length()).map { a.getLong(it) }.toSet()
            }.getOrDefault(emptySet())
        }

        /** Marks [start] as a test, or unmarks it; the marks after. */
        fun toggle(file: File, start: Long): Set<Long> = synchronized(lock) {
            write(file, read(file).let { if (start in it) it - start else it + start })
        }

        /** Marks every one of [starts] as well, as a restore does; the marks after. */
        fun add(file: File, starts: Collection<Long>): Set<Long> = synchronized(lock) { write(file, read(file) + starts) }

        private fun write(file: File, now: Set<Long>): Set<Long> {
            runCatching {
                val tmp = File(file.path + ".tmp")
                tmp.writeText(JSONObject().put("tests", JSONArray(now.sorted())).toString())
                if (!tmp.renameTo(file)) {
                    file.writeText(tmp.readText())
                    tmp.delete()
                }
            }
            return now
        }
    }
}
