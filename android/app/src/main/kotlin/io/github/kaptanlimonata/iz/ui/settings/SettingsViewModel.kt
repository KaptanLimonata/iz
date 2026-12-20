package io.github.kaptanlimonata.iz.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.kaptanlimonata.iz.data.backup.Backup
import io.github.kaptanlimonata.iz.data.backup.BackupFile
import io.github.kaptanlimonata.iz.data.backup.Csv
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.data.importer.LocationTextParser
import io.github.kaptanlimonata.iz.data.importer.SleepTextParser
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.TrackerType
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime

/** A parsed file waiting for the user's confirmation. */
data class ImportPreview(
    val kind: TrackerType,
    val tracker: Tracker,
    val text: String,
    val summary: List<String>,
    val problems: List<String>,
    val anomalies: List<String>,
    val repairs: List<String>,
    val existingCount: Int,
)

data class BackupPreview(val backup: BackupFile, val lines: List<String>)

data class ImportDone(val title: String, val lines: List<String>)

/** Text ready to be written to a file the user picks, or shared. */
data class ExportReady(val fileName: String, val mime: String, val text: String)

class SettingsViewModel(private val repo: IzRepository) : ViewModel() {
    val trackers: StateFlow<List<Tracker>> = repo.observeTrackers().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _preview = MutableStateFlow<ImportPreview?>(null)
    val preview = _preview.asStateFlow()
    private val _backupPreview = MutableStateFlow<BackupPreview?>(null)
    val backupPreview = _backupPreview.asStateFlow()
    private val _done = MutableStateFlow<ImportDone?>(null)
    val done = _done.asStateFlow()
    private val _busy = MutableStateFlow(false)
    val busy = _busy.asStateFlow()
    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()
    private val _export = MutableStateFlow<ExportReady?>(null)
    val export = _export.asStateFlow()

    fun dismissPreview() { _preview.value = null }
    fun dismissBackupPreview() { _backupPreview.value = null }
    fun dismissDone() { _done.value = null }
    fun dismissError() { _error.value = null }
    fun dismissExport() { _export.value = null }

    private fun run(block: suspend () -> Unit) {
        viewModelScope.launch {
            _busy.value = true
            try { block() } catch (e: Exception) { _error.value = "İşlem başarısız: ${e.message ?: e.javaClass.simpleName}" } finally { _busy.value = false }
        }
    }

    // ---------- text import ----------
    fun prepare(tracker: Tracker, text: String) = run {
        when (tracker.type) {
            TrackerType.SLEEP -> {
                val r = SleepTextParser.parse(text)
                _preview.value = ImportPreview(
                    TrackerType.SLEEP, tracker, text,
                    summary = listOf(
                        "${r.blocks.size} gün bloğu okundu" + (if (r.blocks.isNotEmpty()) " (${Tr.dayMonth(r.blocks.first().date)} → ${Tr.dayMonth(r.blocks.last().date)})" else ""),
                        "${r.completeCount} tam oturum, ${r.flaggedCount} yarım oturum",
                    ) + r.notes,
                    problems = r.problems.map { "Satır ${it.line}: “${it.text}” · ${it.reason}" },
                    anomalies = r.anomalies, repairs = r.repairs, existingCount = repo.recordCount(tracker),
                )
            }
            TrackerType.LOCATION -> {
                val r = LocationTextParser.parse(text, LocalDate.now())
                _preview.value = ImportPreview(
                    TrackerType.LOCATION, tracker, text,
                    summary = listOf("${r.blocks.size} blok, ${r.days.size} kayıt günü" + (if (r.days.isNotEmpty()) " (${Tr.dayMonth(r.days.keys.min())} → ${Tr.dayMonth(r.days.keys.max())})" else "")),
                    problems = r.problems.map { "Satır ${it.line}: “${it.text}” · ${it.reason}" },
                    anomalies = emptyList(), repairs = emptyList(), existingCount = repo.recordCount(tracker),
                )
            }
            else -> _error.value = "Bu istatistik türü için metin içe aktarma yok."
        }
    }

    fun confirm(replace: Boolean) {
        val p = _preview.value ?: return
        run {
            val report = when (p.kind) {
                TrackerType.SLEEP -> repo.importSleepText(p.tracker.id, p.text, LocalDateTime.now(), replace)
                else -> repo.importLocationText(p.tracker.id, p.text, LocalDate.now(), replace)
            }
            _done.value = ImportDone(
                "${p.tracker.name}: içe aktarıldı",
                listOf("${report.imported} kayıt eklendi") +
                    (if (report.flagged > 0) listOf("${report.flagged} yarım oturum (kalkışı/yatışı boş; listeden tamamlanabilir)") else emptyList()) +
                    (if (report.skipped > 0) listOf("${report.skipped} kayıt zaten vardı, atlandı") else emptyList()) +
                    report.problems.map { "Sorun: $it" },
            )
            _preview.value = null
        }
    }

    // ---------- export ----------
    fun exportCsv(t: Tracker) = run {
        _export.value = ExportReady(Csv.fileName(t, LocalDate.now()), "text/csv", repo.exportCsv(t))
    }

    fun exportBackup() = run {
        _export.value = ExportReady("iz-yedek-${LocalDate.now()}.json", "application/json", repo.exportBackup())
    }

    // ---------- restore ----------
    fun prepareRestore(text: String) = run {
        val b = Backup.parse(text)
        if (b.app != "iz") { _error.value = "Bu dosya bir İz yedeği değil."; return@run }
        _backupPreview.value = BackupPreview(b, listOf("Yedek tarihi: ${b.exportedAt.take(16).replace('T', ' ')}") + Backup.summary(b))
    }

    fun confirmRestore() {
        val b = _backupPreview.value ?: return
        run {
            repo.restoreBackup(b.backup)
            _backupPreview.value = null
            _done.value = ImportDone("Yedek geri yüklendi", Backup.summary(b.backup))
        }
    }

    // ---------- delete ----------
    fun clearRecords(t: Tracker) = run {
        val n = repo.recordCount(t)
        repo.clearRecords(t)
        _done.value = ImportDone("${t.name}: kayıtlar silindi", listOf("$n kayıt silindi; istatistik duruyor."))
    }

    fun wipeAll() = run {
        repo.wipeAll()
        _done.value = ImportDone("Tüm veriler silindi", listOf("Uyku ve Konum boş olarak yeniden oluşturuldu."))
    }
}
