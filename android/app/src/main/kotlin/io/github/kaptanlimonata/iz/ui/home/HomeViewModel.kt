package io.github.kaptanlimonata.iz.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.Aggregation
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.DayValue
import io.github.kaptanlimonata.iz.domain.GenericStats
import io.github.kaptanlimonata.iz.domain.LocDay
import io.github.kaptanlimonata.iz.domain.LocationStats
import io.github.kaptanlimonata.iz.domain.MoodRecord
import io.github.kaptanlimonata.iz.domain.NotificationRule
import io.github.kaptanlimonata.iz.domain.RhythmDay
import io.github.kaptanlimonata.iz.domain.ScreenTime
import io.github.kaptanlimonata.iz.domain.SessionLimits
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepNight
import io.github.kaptanlimonata.iz.domain.SleepRules
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.domain.StartDecision
import io.github.kaptanlimonata.iz.domain.Stay
import io.github.kaptanlimonata.iz.domain.Streaks
import io.github.kaptanlimonata.iz.domain.TimelineDay
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.domain.startOfWeek
import io.github.kaptanlimonata.iz.domain.toLocalDateTimeFromMinutes
import io.github.kaptanlimonata.iz.ui.field.currentStay
import io.github.kaptanlimonata.iz.ui.field.stayName
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

sealed interface CardModel { val tracker: Tracker }

data class SleepCard(
    override val tracker: Tracker,
    val last: Sleep?,
    /** The latest night that is not a nap, with its in-bed time and watch sleep. */
    val lastNight: SleepNight?,
    val openSince: LocalDateTime?,
    /** A never-closed session too old to be in progress: the wake-up still needs to be entered. */
    val stale: Sleep?,
    val spark: List<Float?>,
    val avg30Minutes: Double?,
    val count: Int,
) : CardModel

data class LocationCard(
    override val tracker: Tracker,
    val current: Stay?,
    val timeline: List<TimelineDay>,
    val topPlaces: List<Pair<String, Int>>,
    /** The place stay now (or the latest) by [stayName]: "district, province"; null without stays. */
    val stayNow: String? = null,
) : CardModel

data class GenericCard(
    override val tracker: Tracker,
    val today: DayValue?,
    val latest: DayValue?,
    val spark: List<Float?>,
    val periodValue: Double?,
    val periodLabel: String,
    val delta: Double?,
    val week: List<Boolean?>,
    val streaks: Streaks?,
    val average: Double?,
    val choiceCounts: List<Pair<String, Int>>,
    val count: Int,
) : CardModel

/**
 * A ready or own session field (Kitap, Yemek, Spor, Çalışma, Duş, Ev işi; tracking.md section 2): whether it runs and
 * since when, today's and this week's time in it.
 */
data class SessionCard(
    override val tracker: Tracker,
    val openSince: LocalDateTime?,
    val todayMinutes: Long,
    val weekMinutes: Long,
    /** Minutes per day of the last 14 days, oldest first. */
    val days: List<Long>,
    /** Sessions started today (a meal counts meals). */
    val todayCount: Int = 0,
) : CardModel

/** A field İz collects itself: today's steps (Health Connect), screen minutes or notification count; null without data. */
data class HealthCard(override val tracker: Tracker, val today: Double?) : CardModel

/** Su or Kilo (instant entries): today's sum and the latest value. */
data class InstantCard(override val tracker: Tracker, val todaySum: Double, val todayCount: Int, val last: Double?) : CardModel

data class MoodCard(
    override val tracker: Tracker,
    /** Today's rhythm (tracking.md section 4): one record or none per position, N positions. */
    val todayRhythm: List<MoodRecord?>,
    val count: Int,
) : CardModel {
    val anyToday: Boolean get() = todayRhythm.any { it != null }
}

data class HomeState(val today: LocalDate, val cards: List<CardModel>, val loaded: Boolean = false)

@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel(private val repo: IzRepository) : ViewModel() {
    private val refresh = MutableStateFlow(0)

    // adds the missing ready fields; the trackers flow then brings their cards
    init { viewModelScope.launch { repo.ensureBuiltins() } }

    val state: StateFlow<HomeState> = combine(repo.observeTrackers(), refresh) { t, _ -> t }
        .flatMapLatest { trackers ->
            if (trackers.isEmpty()) flowOf(HomeState(LocalDate.now(), emptyList(), true))
            else combine(trackers.map { cardFlow(it) }) { cards -> HomeState(LocalDate.now(), cards.toList(), true) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeState(LocalDate.now(), emptyList(), false))

    fun refresh() { refresh.value++ }

    private fun cardFlow(t: Tracker): Flow<CardModel> = when (t.type) {
        TrackerType.SLEEP -> repo.observeSleeps(t.id).map { sleepCard(t, it, LocalDate.now(), repo.sessionLimits(t), repo.config.sleepRules, repo.sleepNights(t.id)) }
        TrackerType.LOCATION -> combine(repo.observeLocations(t.id), repo.observePlaceStays()) { days, stays ->
            locationCard(t, days, LocalDate.now()).copy(stayNow = currentStay(stays, System.currentTimeMillis())?.first?.let { stayName(it) })
        }
        TrackerType.MOOD -> repo.observeMoods(t.id).map { recs ->
            val today = LocalDate.now()
            moodCard(t, recs, repo.moodRhythmDays(t.id, today, today).firstOrNull(), repo.config.rhythm.count)
        }
        TrackerType.SESSION -> repo.observeSleeps(t.id).map { sessionCard(t, it, LocalDateTime.now(), repo.sessionLimits(t)) }
        // the watch's values come from Health Connect's store, not a flow: read again on each refresh (the sky resumes)
        TrackerType.PASSIVE -> when (t.builtinKey) {
            BuiltinKey.STEPS -> flow {
                val today = LocalDate.now()
                emit(HealthCard(t, repo.stepsDays(today, today, ZoneId.systemDefault()).firstOrNull()?.value))
            }
            // the collector's rows, not the day entries of a field: today's total with its correction
            BuiltinKey.SCREEN, BuiltinKey.NOTIFICATIONS -> flow {
                val today = LocalDate.now()
                val kind = if (t.builtinKey == BuiltinKey.SCREEN) ScreenTime.SCREEN_ON else NotificationRule.KIND
                emit(HealthCard(t, repo.passiveDays(kind, today, today, ZoneId.systemDefault()).single().value))
            }
            else -> repo.observeValues(t.id).map { genericCard(t, it, LocalDate.now()) }
        }
        TrackerType.INSTANT -> repo.observeInstants(t.id).map { list ->
            val today = LocalDate.now()
            val todays = list.filter { it.at.toLocalDateTimeFromMinutes().toLocalDate() == today }
            InstantCard(t, todays.sumOf { it.value ?: 0.0 }, todays.size, list.maxByOrNull { it.at }?.value)
        }
        else -> repo.observeValues(t.id).map { genericCard(t, it, LocalDate.now()) }
    }

    /** Starts a session field; the exclusivity rule's answer comes back (tracking.md section 2). */
    suspend fun startSession(trackerId: Long): StartDecision = repo.startSession(trackerId, LocalDateTime.now().withSecond(0).withNano(0))
    suspend fun endSession(trackerId: Long) = repo.endSession(trackerId, LocalDateTime.now().withSecond(0).withNano(0))

    fun goToBed(trackerId: Long) = viewModelScope.launch { repo.goToBed(trackerId, LocalDateTime.now().withSecond(0).withNano(0)) }
    fun wakeUp(trackerId: Long) = viewModelScope.launch { repo.wakeUp(trackerId, LocalDateTime.now().withSecond(0).withNano(0)) }

    companion object {
        fun sleepCard(t: Tracker, sleeps: List<Sleep>, today: LocalDate, limits: SessionLimits, rules: SleepRules = SleepRules.DEFAULT,
                       nights: List<SleepNight> = SleepStats.nights(sleeps, rules)): SleepCard {
            val complete = SleepStats.complete(sleeps)
            val now = LocalDateTime.now()
            val open = SleepStats.openSession(sleeps, now, limits)?.bedAt
            val stale = SleepStats.staleOpen(sleeps, now, limits).maxByOrNull { it.bedAt!! }
            val days = (13 downTo 0).map { today.minusDays(it.toLong()) }
            val byDay = SleepStats.byDay(complete, days.first(), days.last())
            val spark = days.map { d -> byDay[d]?.sumOf { it.durationMinutes!! }?.toFloat() }
            val last30 = SleepStats.lastN(complete, 30)
            val lastNight = nights.lastOrNull { it.kind != SleepKind.NAP }
            return SleepCard(t, complete.lastOrNull(), lastNight, open, stale, spark, if (last30.isEmpty()) null else last30.map { it.durationMinutes!!.toDouble() }.average(), complete.size)
        }

        fun sessionCard(t: Tracker, sessions: List<Sleep>, now: LocalDateTime, limits: SessionLimits): SessionCard {
            val today = now.toLocalDate()
            val open = SleepStats.openSession(sessions, now, limits)
            fun on(day: LocalDate) = sessionMinutesOn(sessions, day, now)
            val monday = today.minusDays(today.dayOfWeek.value - 1L)
            return SessionCard(
                t, open?.bedAt, on(today),
                generateSequence(monday) { it.plusDays(1) }.takeWhile { !it.isAfter(today) }.sumOf { on(it) },
                (13 downTo 0).map { on(today.minusDays(it.toLong())) },
                sessions.count { it.bedAt?.toLocalDate() == today },
            )
        }

        fun moodCard(t: Tracker, records: List<MoodRecord>, today: RhythmDay?, positions: Int): MoodCard {
            val byId = records.associateBy { it.id }
            val row = today?.positions?.map { ref -> ref?.let { byId[it.id] } } ?: List(positions) { null }
            return MoodCard(t, row, records.size)
        }

        fun locationCard(t: Tracker, days: List<LocDay>, today: LocalDate): LocationCard {
            val timeline = LocationStats.timeline(days, today)
            return LocationCard(t, LocationStats.currentStay(timeline), timeline, LocationStats.daysPerPlace(timeline).take(3))
        }

        fun genericCard(t: Tracker, values: List<DayValue>, today: LocalDate): GenericCard {
            val sorted = values.sortedBy { it.date }
            val todayV = sorted.firstOrNull { it.date == today }
            val latest = GenericStats.latest(sorted)
            val weekStart = today.startOfWeek()
            val week = (0 until 7).map { i ->
                val d = weekStart.plusDays(i.toLong())
                val v = sorted.firstOrNull { it.date == d }
                if (v == null) null else (v.value ?: 0.0) >= 1.0
            }
            val monthStart = today.withDayOfMonth(1)
            val inMonth = GenericStats.inRange(sorted, monthStart, today)
            val inWeek = GenericStats.inRange(sorted, weekStart, today)
            // the last 7 days' values, oldest first: a missing day is a gap
            val lastWeek by lazy { (6 downTo 0).map { i -> val d = today.minusDays(i.toLong()); sorted.firstOrNull { it.date == d }?.value?.toFloat() } }
            val spark: List<Float?>
            var periodValue: Double? = null
            var periodLabel = ""
            var delta: Double? = null
            var streaks: Streaks? = null
            var average: Double? = null
            var choiceCounts: List<Pair<String, Int>> = emptyList()
            when (t.type) {
                TrackerType.NUMBER -> {
                    spark = sorted.takeLast(30).map { it.value?.toFloat() }
                    delta = GenericStats.delta(sorted, 30)
                    periodValue = GenericStats.aggregate(inMonth, t.aggregation); periodLabel = "bu ay"
                }
                TrackerType.DURATION -> {
                    spark = lastWeek
                    periodValue = GenericStats.aggregate(inWeek, Aggregation.SUM); periodLabel = "bu hafta"
                }
                TrackerType.RATING -> {
                    spark = lastWeek
                    average = GenericStats.average(inWeek)
                }
                TrackerType.BOOLEAN -> {
                    spark = emptyList()
                    streaks = GenericStats.streaks(sorted, today)
                    val (done, total) = GenericStats.completion(sorted, monthStart, today)
                    periodValue = done.toDouble(); periodLabel = "/$total bu ay"
                }
                else -> {
                    spark = emptyList()
                    choiceCounts = GenericStats.choiceCounts(inMonth)
                }
            }
            return GenericCard(t, todayV, latest, spark, periodValue, periodLabel, delta, week, streaks, average, choiceCounts, sorted.size)
        }
    }
}

/**
 * Minutes of [day] inside the sessions: each closed session's overlap with the day, a running one's up to [now];
 * a half session (no start) counts nothing (tracking.md section 2).
 */
fun sessionMinutesOn(sessions: List<Sleep>, day: LocalDate, now: LocalDateTime): Long {
    val from = day.atStartOfDay(); val to = day.plusDays(1).atStartOfDay()
    return sessions.sumOf { s ->
        val a = s.bedAt ?: return@sumOf 0L
        val b = s.wakeAt ?: if (s.flagged) return@sumOf 0L else now
        val x = maxOf(a, from); val y = minOf(b, to)
        if (y.isAfter(x)) Duration.between(x, y).toMinutes() else 0L
    }
}
