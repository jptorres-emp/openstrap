package org.openstrap.app.data

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.openstrap.app.data.db.HealthDao
import org.openstrap.app.data.db.WeighIn
import org.openstrap.app.data.settings.UserProfile
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.exp
import kotlin.math.roundToInt

/**
 * Reads the fork's reports (jptorres-emp/openstrap) for today: every morning of the last [ForkReports.DAYS] from one
 * read of the engine ([RecoveryEngine.mornings]), each day's steps, workouts and journal, and works out the week, the
 * month, today's plan, the days of the week and the habits' effects from them ([ForkReports], [ForkTarget],
 * [ForkPlan], [ForkTally], [ForkHabits]), and the physical progress ([ForkProgress]), whose weeks go into [history].
 */
class ForkReportsSource(
    private val dao: HealthDao,
    private val workouts: WorkoutRepository,
    /** The progress history's file ([ForkProgressHistory]); null keeps none. */
    private val history: File? = null,
    /** The file of workouts marked as fitness tests ([ForkFitnessTest.Marks]); null has none. */
    private val testMarks: File? = null,
) {
    suspend fun load(
        profile: UserProfile,
        clock: () -> LocalDate = { LocalDate.now() },
        zone: ZoneId = ZoneId.systemDefault(),
        dispatcher: CoroutineDispatcher = Dispatchers.Default,
    ): ForkReports.Report = withContext(dispatcher) {
        val today = clock()
        val from = today.minusDays(ForkReports.DAYS - 1L)
        val read = RecoveryEngine(dao).mornings(today, profile, zone)
        val mornings = read.mornings.associateBy { it.date }
        val steps = dao.dailyStepsOnce(DayWindow.of(from, zone).from, DayWindow.of(today, zone).to)
            .associate { LocalDate.parse(it.day) to it.value.roundToInt() }
        val tags = dao.dayTagsOnce(from, today).groupBy({ it.day }, { it.tag })
        val all = workouts.workouts().first().filter { it.workout.sportType != Workouts.GENERIC_ACTIVITY }
        val sessions = all.groupBy({ Instant.ofEpochSecond(it.shownStart).atZone(zone).toLocalDate() }) { w ->
            val late = Instant.ofEpochSecond(w.shownStart).atZone(zone).hour >= LATE_WORKOUT_HOUR
            ForkReports.Session(w.workout.sportType, w.activeSeconds.coerceAtLeast(0), late, w.startedByYou)
        }
        val kcal = dao.dailyCaloriesOnce(from, today).filter { !it.partial }.associate { it.day to it.totalKcal }
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { it <= today }.map { date ->
            day(date, mornings[date], zone).copy(
                load = if (date == today) read.todayLoad else read.loads[date], steps = steps[date],
                sessions = sessions[date].orEmpty(), partial = date == today, journal = tags[date]?.let { JournalHabit.ofDay(it) },
                kcal = kcal[date],
            )
        }.toList()
        val training = sessions.filterValues { list -> list.any { it.seconds >= TRAINING_SECONDS } }.keys
        val marked = ForkTarget.mark(days, read.loads, training, read.usual)
        val target = ForkTarget.target(marked.last(), read.loads, training, read.usualLoad)
        ForkReports.Report(
            today, ForkReports.week(marked, today, read.usual), ForkReports.month(marked, today, read.usual),
            ForkReports.normal(marked), ForkTally.weekdays(marked), ForkPlan.plan(marked, read.sleepNeed, target, read.todayLoad),
            ForkHabits.effects(marked, read.usualLoad), marked.firstOrNull { it.date == today.minusDays(1) }?.journal,
            ForkTraining.training(marked, today.minusDays(1), read.fatigue, read.usualLoad),
            progress(read, today, profile, zone),
            tests(today, zone),
        )
    }

    /**
     * Marks the workout from [start] as a monthly fitness test, or unmarks it ([ForkFitnessTest.Marks]); the tests after,
     * without working the whole report out again.
     */
    suspend fun toggleTest(
        start: Long, today: LocalDate, zone: ZoneId = ZoneId.systemDefault(), dispatcher: CoroutineDispatcher = Dispatchers.IO,
    ): ForkFitnessTest.Tests = withContext(dispatcher) {
        testMarks?.let { ForkFitnessTest.Marks.toggle(it, start) }
        tests(today, zone)
    }

    /**
     * The monthly fitness tests ([ForkFitnessTest]): the workouts marked as tests read as such, and the recent ones that
     * could be one, marked or not, to mark or unmark.
     */
    private suspend fun tests(today: LocalDate, zone: ZoneId): ForkFitnessTest.Tests {
        val marks = testMarks?.let { ForkFitnessTest.Marks.read(it) }.orEmpty()
        val all = dao.appWorkoutsAll()
        val results = all.filter { it.start in marks }
            .mapNotNull { w -> ForkFitnessTest.analyse(w, dao.appWorkoutHeartRateOnce(w.start), zone) }.sortedBy { it.start }
        val since = DayWindow.of(today.minusDays(ForkFitnessTest.CANDIDATE_DAYS), zone).from
        // The marked ones stay listed however old, so any can be unmarked.
        val recent = all.filter { it.from >= since && ForkFitnessTest.fits(it) }.sortedByDescending { it.start }.take(MAX_CANDIDATES)
        val candidates = (recent + all.filter { it.start in marks }).distinctBy { it.start }.sortedByDescending { it.start }
            .map { w ->
                val minutes = ((w.end ?: w.from) - w.from) / SECONDS_A_MINUTE
                ForkFitnessTest.Candidate(w.start, Instant.ofEpochSecond(w.from).atZone(zone).toLocalDate(), w.sportType, minutes.toInt())
            }
        return ForkFitnessTest.Tests(results, candidates, marks, ForkFitnessTest.due(results))
    }

    /**
     * The progress on [today] ([ForkProgress]): the valid nights of the engine's [mornings] over the older ones the
     * nightly log kept (night_metrics, its validity rule), their weeks merged into the history kept, and the app's own
     * VO2 max estimate ([Vo2max]) at the end of each window and week, with the weight in force then and your age and
     * activity answer as they are now.
     */
    private suspend fun progress(read: ForkReports.Mornings, today: LocalDate, profile: UserProfile, zone: ZoneId): ForkProgress.Progress {
        val mornings = read.mornings
        val logged = dao.nightMetricsAll().filter { it.hrvSamples >= Recovery.MIN_HRV_SAMPLES && it.hrMinutes >= Recovery.MIN_HR_MINUTES }
            .map { ForkProgress.Night(it.day, it.rhrLowest30, it.hrvLn?.let(::exp)) }
        val fresh = mornings.filter { it.valid }.map { ForkProgress.Night(it.date, it.restingHr, it.hrv) }
        // The engine's word on a night it read stands, valid or not; the log fills in the nights before.
        val engine = mornings.mapTo(HashSet()) { it.date }
        val nights = (logged.filter { it.date !in engine } + fresh).sortedBy { it.date }
        val weighIns = dao.weighInsOnce()
        val rhr = nights.mapNotNull { n -> n.restingHr?.let { DayWindow.of(n.date, zone).from to it } }.toMap()
        // Your age as it is now throughout, so a birthday never reads as a change.
        val age = profile.age(today)
        val vo2 = { at: LocalDate -> vo2max(profile, age, weighIns, rhr, at, zone) }
        val weeks = ForkProgress.weeks(nights, ForkProgress.FIRST_DAY, { vo2(it)?.value }) { day -> Weights.on(weighIns, day, zone)?.kg }
        val kept = history?.let { f -> catching { ForkProgressHistory.update(f, weeks) }.getOrNull() } ?: weeks
        val recentFrom = today.minusDays(ForkProgress.WINDOW_DAYS - 1L)
        return ForkProgress.progress(nights, today, vo2(today.plusDays(1)), vo2(recentFrom), highLoad(read, today), kept)
    }

    /** Whether the Load is high: the last week's over your usual by a tenth, or your usual up a tenth on 4 weeks ago. */
    private fun highLoad(read: ForkReports.Mornings, today: LocalDate): Boolean {
        val usual = read.usualLoad?.takeIf { it > 0 } ?: return false
        val then = read.usual[today.minusDays(ForkProgress.WINDOW_DAYS.toLong())]?.takeIf { it > 0 }
        return (read.fatigue ?: 0f) >= ForkProgress.HIGH_LOAD * usual || (then != null && usual >= ForkProgress.HIGH_LOAD * then)
    }

    /**
     * The app's VO2 max estimate at midnight on [at] by its own rules ([Vo2max.estimate]), unrounded so a change shows
     * before the whole number moves, with the weight in force the day before; null where the app withholds it.
     */
    private fun vo2max(
        profile: UserProfile, age: Int?, weighIns: List<WeighIn>, rhr: Map<Long, Float>, at: LocalDate, zone: ZoneId,
    ): ForkProgress.Vo2? {
        val then = Weights.on(weighIns, at.minusDays(1), zone)?.let { profile.copy(weightKg = it.kg) } ?: profile
        val estimate = Vo2max.estimate(then, age, rhr, DayWindow.of(at, zone).from).first ?: return null
        val bmi = then.weightKg?.let { kg -> then.heightCm?.let { cm -> kg / ((cm / CM_PER_M) * (cm / CM_PER_M)) } }
        val level = then.activityLevel
        return if (age != null && bmi != null && level != null) {
            val mets = Vo2max.jurcaMets(then.sex == UserProfile.Sex.Male, age, bmi, estimate.restingHr, level)
            ForkProgress.Vo2(mets * Vo2max.ML_PER_MET, estimate.restingHr)
        } else {
            null
        }
    }

    /** [date]'s morning as a report's day: its scores and its night, the bedtime read from the noon before. */
    private fun day(date: LocalDate, m: ForkReports.Morning?, zone: ZoneId): ForkReports.Day {
        fun minuteOf(t: Long) = Instant.ofEpochSecond(t).atZone(zone).let { it.hour * MINUTES_PER_HOUR + it.minute }
        val inBed = m?.bed?.let { bed -> m.wake?.let { ((it - bed) / SECONDS_PER_MINUTE).toInt() } }
        return ForkReports.Day(
            date, m?.score, m?.strapScore, m?.alert == true, m?.hrv, m?.restingHr, m?.asleepMinutes,
            bedtime = m?.bed?.let { Math.floorMod(minuteOf(it) - NOON, DAY_MINUTES) }, wakeTime = m?.wake?.let(::minuteOf),
            inBedMinutes = inBed, deepRem = m?.deepRem,
        )
    }

    private companion object {
        /** A workout from this hour on is a late one. */
        const val LATE_WORKOUT_HOUR = 20
        /** A workout this long or longer makes a training day for the Load target. */
        const val TRAINING_SECONDS = 10 * 60
        const val MINUTES_PER_HOUR = 60
        const val SECONDS_PER_MINUTE = 60
        const val NOON = 12 * 60
        const val DAY_MINUTES = 24 * 60
        const val CM_PER_M = 100f
        const val MAX_CANDIDATES = 6
        const val SECONDS_A_MINUTE = 60L
    }
}
