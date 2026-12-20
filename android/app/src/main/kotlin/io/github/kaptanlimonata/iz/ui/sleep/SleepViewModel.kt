package io.github.kaptanlimonata.iz.ui.sleep

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.SessionLimits
import io.github.kaptanlimonata.iz.domain.Sleep
import io.github.kaptanlimonata.iz.domain.SleepKind
import io.github.kaptanlimonata.iz.domain.SleepNight
import io.github.kaptanlimonata.iz.domain.SleepRules
import io.github.kaptanlimonata.iz.domain.SleepStats
import io.github.kaptanlimonata.iz.domain.WatchSleep
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/** What the sleep page and its records show; [loaded] is false until the sessions first arrive. */
data class SleepUiState(
    val tracker: Tracker? = null,
    val today: LocalDate = LocalDate.now(),
    /** All sessions, newest first. */
    val sessions: List<Sleep> = emptyList(),
    val open: Sleep? = null,
    /** Each complete session as a night: its kind and its two measures, in-bed time and watch sleep. */
    val nights: Map<Long, SleepNight> = emptyMap(),
    /** The latest night that is not a nap. */
    val lastNight: SleepNight? = null,
    val rules: SleepRules = SleepRules.DEFAULT,
    /** The watch's sleep records (Health Connect, with the user's corrections): the bright rays. */
    val watch: List<WatchSleep> = emptyList(),
    /** Sleep latency per complete session id, where the watch measured one (tracking.md section 1). */
    val latency: Map<Long, Long> = emptyMap(),
    val loaded: Boolean = false,
)

/** The sleep page's state for one sleep field, and its "Yattım" / "Kalktım" actions. */
class SleepViewModel(private val repo: IzRepository, private val trackerId: Long) : ViewModel() {
    val state: StateFlow<SleepUiState> = combine(repo.observeTracker(trackerId), repo.observeSleeps(trackerId)) { t, s ->
        // the watch's measure fills each night's "uyku"; without watch data it stays null ("saat verisi yok")
        val nights = repo.sleepNights(trackerId)
        val latency = s.filter { it.isComplete }.mapNotNull { sl -> repo.sleepLatency(sl)?.let { sl.id to it } }.toMap()
        build(t, s, LocalDate.now(), t?.let { repo.sessionLimits(it) } ?: repo.config.sessionLimits(BuiltinKey.SLEEP), repo.config.sleepRules, nights)
            .copy(watch = repo.watchSleeps(), latency = latency)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SleepUiState())

    fun goToBed() = viewModelScope.launch { repo.goToBed(trackerId, LocalDateTime.now().withSecond(0).withNano(0)) }
    fun wakeUp() = viewModelScope.launch { repo.wakeUp(trackerId, LocalDateTime.now().withSecond(0).withNano(0)) }

    companion object {
        fun build(t: Tracker?, all: List<Sleep>, today: LocalDate, limits: SessionLimits, rules: SleepRules, nights: List<SleepNight> = SleepStats.nights(all, rules)): SleepUiState {
            return SleepUiState(
                tracker = t, today = today, sessions = all.sortedByDescending { it.sortKey },
                open = SleepStats.openSession(all, LocalDateTime.now(), limits),
                // a split night is one night whose parts are separate sessions: every part's id finds the night
                nights = nights.flatMap { n -> n.sleep.parts.ifEmpty { listOf(n.sleep) }.map { it.id to n } }.toMap(),
                lastNight = nights.lastOrNull { it.kind != SleepKind.NAP },
                rules = rules, loaded = true,
            )
        }
    }
}
