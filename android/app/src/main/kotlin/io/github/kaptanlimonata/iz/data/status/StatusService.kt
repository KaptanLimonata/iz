package io.github.kaptanlimonata.iz.data.status

import android.content.Context
import android.util.Log
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.Measures
import io.github.kaptanlimonata.iz.domain.StatusConfig
import io.github.kaptanlimonata.iz.domain.StatusResult
import io.github.kaptanlimonata.iz.domain.StatusTexts
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The Durum state as the screen and the bridge ask for it (status.md section 7): computed from the records on every
 * call, never stored. [json] is the bridge's `status` read and the `status` part of its full backup export
 * (claude-bridge.md, `get_status`): the overall state, each dimension, each measure's s, r, M, S, the reason key and
 * its sentence, the computation instant.
 */
class StatusService(
    private val repo: IzRepository,
    val config: StatusConfig,
    val texts: StatusTexts,
    private val access: suspend () -> StatusAccess,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    suspend fun status(day: LocalDate): StatusResult = StatusData(repo, zone()).status(day, config, access())

    /** The sentence of a reason key (status.md section 5). */
    fun sentence(key: String, amount: Double?, window: Int?): String = texts.reason(key, amount, window ?: 0, config)

    suspend fun json(day: LocalDate, nowMs: Long): JsonObject = encode(status(day), nowMs)

    fun encode(r: StatusResult, nowMs: Long): JsonObject = buildJsonObject {
        put("day", r.day.toString())
        put("computedAt", Instant.ofEpochMilli(nowMs).atZone(zone()).toOffsetDateTime().toString())
        put("level", r.level.name.lowercase()); put("label", r.level.label)
        put("s", r.s)
        put("reason", r.reasonKey); put("sentence", sentence(r.reasonKey, r.amount, r.window))
        put("dimensions", JsonArray(r.dimensions.map { d ->
            buildJsonObject {
                put("key", d.dimension.name.lowercase()); put("title", d.dimension.title)
                put("level", d.level.name.lowercase()); put("label", d.level.label)
                put("s", d.s); put("arrow", d.arrow)
                put("reason", d.reasonKey); put("sentence", sentence(d.reasonKey, d.amount, d.window))
            }
        }))
        put("measures", JsonArray(r.measures.map { m ->
            buildJsonObject {
                put("key", m.key); put("dimension", Measures.get(m.key).dimension.name.lowercase())
                put("state", m.state.name.lowercase()); put("evalDay", m.evalDay.toString())
                put("s", m.s); put("r", m.r); put("M", m.m); put("S", m.spread)
                put("noData", m.noDataReason)
            }
        }))
    }

    companion object {
        private const val TAG = "IzStatus"

        /** The service with tracking.json's `status` section and the sentences of status_texts.json. */
        fun fromAssets(context: Context, repo: IzRepository): StatusService {
            val a = context.applicationContext
            val tracking = runCatching { a.assets.open("tracking.json").bufferedReader().use { it.readText() } }.getOrNull()
            val cfg = StatusConfig.parse(tracking) { Log.w(TAG, it) }
            val texts = StatusTexts.parse(a.assets.open("status_texts.json").bufferedReader().use { it.readText() })
            return StatusService(repo, cfg, texts, { StatusAccess.current(a) })
        }
    }
}
