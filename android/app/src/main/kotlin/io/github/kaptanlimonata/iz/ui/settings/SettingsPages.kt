package io.github.kaptanlimonata.iz.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.kaptanlimonata.iz.BuildConfig
import io.github.kaptanlimonata.iz.R
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.db.Profile
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.Tr
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.reminders.ReminderPrefs
import io.github.kaptanlimonata.iz.reminders.ReminderSettings
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.HoldConfirmButton
import io.github.kaptanlimonata.iz.ui.design.IconTap
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.IzSheet
import io.github.kaptanlimonata.iz.ui.design.IzSwitch
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.NoteField
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.SectionTitle
import io.github.kaptanlimonata.iz.ui.design.SettingRow
import io.github.kaptanlimonata.iz.ui.design.StarMarker
import io.github.kaptanlimonata.iz.ui.design.UiPrefs
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.style
import io.github.kaptanlimonata.iz.ui.meal.mealColor
import io.github.kaptanlimonata.iz.ui.nav.izViewModel
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** A card that opens a page: a small star, a title, a line and a chevron (also the sync and Claude rows). */
@Composable
internal fun StarNavCard(title: AnnotatedString, line: String, star: Color, glow: Color, onClick: () -> Unit) {
    val feedback = LocalFeedback.current
    IzCard(Modifier.padding(bottom = 8.dp), onClick = { feedback.moment("open"); onClick() }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StarMarker(star, glow)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = style("rowTitle"))
                Text(line, style = style("rowMeta", IzColor.textDim))
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = IzColor.textFaint)
        }
    }
}

@Composable
private fun NavRow(title: String, line: String, star: Color, onClick: () -> Unit) =
    StarNavCard(AnnotatedString(title), line, star, star.copy(alpha = 0.5f), onClick)

/** Settings (settings): data first (import and export in two taps), then sound and vibration, reminders, the app. */
@Composable
fun SettingsPage(onBack: () -> Unit, onImport: () -> Unit, onExport: () -> Unit, onDelete: () -> Unit, onPermissions: () -> Unit, onFields: () -> Unit, onCatalog: () -> Unit = {}, onSync: () -> Unit = {}, sync: SyncShown? = null, onDuet: () -> Unit = {}, duet: DuetShown? = null) {
    val context = LocalContext.current
    val feedback = LocalFeedback.current
    val prefs = remember { UiPrefs(context) }
    var fb by remember { mutableStateOf(prefs.settings) }
    val scope = rememberCoroutineScope()
    val reminders by ReminderPrefs.flow(context).collectAsState(initial = ReminderSettings())
    var licence by remember { mutableStateOf(false) }
    var profileOpen by remember { mutableStateOf(false) }
    var profileTick by remember { mutableIntStateOf(0) }
    val repo = context.appContainer.repository
    val profile by produceState<Profile?>(null, profileTick) { value = repo.profile() }

    Page(title = "Ayarlar", onBack = onBack, overlay = {
        ProfileSheet(profileOpen, profile, onClose = { profileOpen = false; profileTick++ })
        IzSheet(licence, onDismiss = { licence = false }, title = "Barlow yazı tipi") {
            val text = remember { context.resources.openRawResource(R.raw.ofl_barlow).bufferedReader().use { it.readText() } }
            Text(text, style = style("note", IzColor.textDim), modifier = Modifier.height(420.dp).verticalScroll(rememberScrollState()))
        }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            SectionTitle("Veri")
            NavRow("İçe aktar", "Uyku ve konum metni, yedek", IzColor.accent, onImport)
            NavRow("Dışa aktar", "Tam yedek ya da CSV", IzColor.accent, onExport)
            NavRow("Verileri sil", "Bir alanın ya da hepsinin kayıtları", IzColor.danger, onDelete)

            SectionTitle("Ses ve titreşim")
            IzCard {
                Text("Ses", style = style("rowTitle"), modifier = Modifier.padding(top = 6.dp))
                Text("İz'in sesleri telefonun medya ses düzeyiyle birlikte çalar; bu ayar onun üstüne İz'in kendi düzeyidir.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 4.dp))
                LevelSlider(fb.soundLevel, onChange = { fb = fb.copy(soundLevel = it); prefs.settings = fb }, onRelease = { feedback.moment("notify") })
                SettingRow("Dokunuş sesleri", "Kapalıyken yalnız önemli anlar ses verir: oturum, ruh hali, bildirim, kayıt.") {
                    IzSwitch(fb.touchSounds, { fb = fb.copy(touchSounds = it); prefs.settings = fb }, "Dokunuş sesleri")
                }
                SettingRow("Titreşim") { IzSwitch(fb.vibration, { fb = fb.copy(vibration = it); prefs.settings = fb }, "Titreşim") }
            }

            SectionTitle("Hatırlatmalar", Modifier.padding(top = 16.dp))
            IzCard {
                val on = reminders.moodEnabled
                val rh = repo.config.rhythm
                SettingRow("Ruh hali bildirimleri", "Günde ${rh.count}, kalkıştan ${Tr.duration(rh.firstOffsetMinutes.toLong())} sonra başlar, aralarında ${Tr.duration(rh.intervalMinutes.toLong())}; uyku sürerken gelmez.") {
                    IzSwitch(on, { v -> scope.launch { ReminderPrefs.update(context, reminders.copy(morningEnabled = v, eveningEnabled = v)) } }, "Ruh hali bildirimleri")
                }
                Text("Uyku kartı her zaman vardır.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 8.dp))
            }

            SectionTitle("Sen", Modifier.padding(top = 16.dp))
            NavRow("Benim bilgilerim", profileLine(profile), IzColor.accent) { profileOpen = true }

            // the computer sync (design settings_sync*): the tests give a fixed view, the app reads the store
            val syncView = sync ?: rememberSyncShown()
            if (syncView != null) {
                SectionTitle("Bilgisayar", Modifier.padding(top = 16.dp))
                SyncRow(syncView.facts, syncView.now, syncView.staleHours, syncView.zone, onSync)
                // the Claude connection (design settings_duet*), under the sync row
                val duetView = duet ?: rememberDuetShown()
                if (duetView != null) DuetRow(duetView, onDuet)
            }

            SectionTitle("Uygulama", Modifier.padding(top = 16.dp))
            NavRow("İzinler", "Bildirimler, fiziksel aktivite, alarmlar, kullanım verisi, bildirim erişimi", IzColor.accent, onPermissions)
            NavRow("Alanlar", "Kendi alanların: yeni, yeniden adlandır, arşivle", IzColor.accent, onFields)
            NavRow("Yemek kataloğu", "Hazır yemekler, düzenlediklerin ve eklediklerin", mealColor, onCatalog)
            IzCard(onClick = { licence = true }) {
                Text("Hakkında", style = style("rowTitle"))
                Text("İz ${BuildConfig.VERSION_NAME} · veri bu telefonda ve yalnız senin bilgisayarında; İz başka hiçbir yere bağlanmaz. Yazı tipi: Barlow, SIL Open Font License 1.1 (dokun: lisans metni).", style = style("rowMeta", IzColor.textDim))
            }
        }
    }
}

/** İz's own sound level: a line with a glowing knob; on release the trial sound plays. */
@Composable
private fun LevelSlider(value: Float, onChange: (Float) -> Unit, onRelease: () -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    // the gesture loops outlive recompositions: they report to the latest callbacks (a stale one would save old settings)
    val change by rememberUpdatedState(onChange)
    val release by rememberUpdatedState(onRelease)
    val level = rememberUpdatedState { x: Float -> v = x }
    Canvas(
        Modifier.fillMaxWidth().height(48.dp)
            .semantics { contentDescription = "İz'in ses düzeyi"; stateDescription = "yüzde ${(v * 100).toInt()}" }
            .pointerInput(Unit) { detectTapGestures { val x = (it.x / size.width).coerceIn(0f, 1f); level.value(x); change(x); release() } }
            .pointerInput(Unit) { detectDragGestures(onDragEnd = { release() }) { ch, _ -> val x = (ch.position.x / size.width).coerceIn(0f, 1f); level.value(x); change(x) } },
    ) {
        val y = size.height / 2
        drawLine(IzColor.hairline.copy(alpha = 0.4f), Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
        drawLine(IzColor.accent, Offset(0f, y), Offset(size.width * v, y), 2.dp.toPx())
        val c = Offset(size.width * v, y)
        drawCircle(Brush.radialGradient(listOf(IzColor.accent.copy(alpha = 0.6f), Color.Transparent), c, 16.dp.toPx()), 16.dp.toPx(), c)
        drawCircle(Color.White, 7.dp.toPx(), c)
    }
}

// ------------------------------------------------------------------ data pages

/** Import (import): sleep or location text, or a backup; preview, then "Ekle" or hold to "Değiştir"; result. */
@Composable
fun ImportPage(onBack: () -> Unit) {
    val vm = izViewModel { SettingsViewModel(it) }
    val trackers by vm.trackers.collectAsStateWithLifecycle()
    val preview by vm.preview.collectAsStateWithLifecycle()
    val backupPreview by vm.backupPreview.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    val error by vm.error.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val feedback = LocalFeedback.current
    var pending by remember { mutableStateOf<Tracker?>(null) }
    fun readText(uri: Uri): String? = runCatching { context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } }.getOrNull()
    val textPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val t = pending
        if (uri != null && t != null) readText(uri)?.let { vm.prepare(t, it) }
        pending = null
    }
    val backupPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) readText(uri)?.let { vm.prepareRestore(it) } }

    Page(title = "İçe aktar", onBack = onBack) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            val p = preview
            val bp = backupPreview
            val d = done
            when {
                d != null -> {
                    SectionTitle(d.title)
                    IzCard { for (l in d.lines) Text(l, style = style("note"), modifier = Modifier.padding(vertical = 2.dp)) }
                    Spacer(Modifier.height(14.dp))
                    WideButton("Tamam", onClick = { feedback.moment("done"); vm.dismissDone() })
                }
                p != null -> {
                    SectionTitle("${p.tracker.name}: önizleme")
                    IzCard {
                        for (l in p.summary) Text(l, style = style("note"), modifier = Modifier.padding(vertical = 2.dp))
                        for (l in p.repairs) Text("Düzeltildi: $l", style = style("note", IzColor.textDim))
                        for (l in p.anomalies) Text(l, style = style("note", IzColor.warnText))
                        for (l in p.problems.take(5)) Text(l, style = style("note", IzColor.danger))
                        if (p.problems.size > 5) Text("ve ${p.problems.size - 5} sorun daha", style = style("note", IzColor.danger))
                        if (p.existingCount > 0) Text("İz'de bu alanın ${p.existingCount} kaydı var.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 6.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    WideButton("Ekle", onClick = { feedback.moment("save"); vm.confirm(replace = false) })
                    Text("Aynı kayıtlar atlanır.", style = style("rowMeta", IzColor.textDim), modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
                    if (p.existingCount > 0) HoldConfirmButton("Değiştir", onConfirm = { vm.confirm(replace = true) })
                    Spacer(Modifier.height(8.dp))
                    WideButton("Vazgeç", kind = ButtonKind.Ghost, onClick = { vm.dismissPreview() })
                }
                bp != null -> {
                    SectionTitle("Yedekten geri yükleme")
                    IzCard { for (l in bp.lines) Text(l, style = style("note"), modifier = Modifier.padding(vertical = 2.dp)) }
                    Text("Şimdiki bütün verinin yerine geçer. İstersen önce Dışa aktar'dan yedek al.", style = style("note", IzColor.warnText), modifier = Modifier.padding(vertical = 12.dp))
                    HoldConfirmButton("Geri yükle", onConfirm = { vm.confirmRestore() })
                    Spacer(Modifier.height(8.dp))
                    WideButton("Vazgeç", kind = ButtonKind.Ghost, onClick = { vm.dismissBackupPreview() })
                }
                else -> {
                    for (t in trackers.filter { it.type == TrackerType.SLEEP || it.type == TrackerType.LOCATION }) {
                        NavRow("${t.name} metni", if (t.type == TrackerType.SLEEP) "“Kalkma / Yatma” biçiminde .txt" else "“tarih - tarih / şehir” biçiminde .txt", Color(t.color.toInt())) {
                            pending = t; textPicker.launch(arrayOf("text/plain", "text/*", "application/octet-stream"))
                        }
                    }
                    NavRow("Yedekten geri yükle", "İz'in JSON yedeği", IzColor.accent) { backupPicker.launch(arrayOf("application/json", "text/*", "application/octet-stream")) }
                }
            }
            if (error != null) {
                Text(error!!, style = style("note", IzColor.danger), modifier = Modifier.padding(top = 12.dp))
                WideButton("Tamam", kind = ButtonKind.Ghost, onClick = { vm.dismissError() })
            }
        }
    }
}

/** Export (export): the full backup or one field's CSV; ready text goes to Android's share sheet or a file. */
@Composable
fun ExportPage(onBack: () -> Unit) {
    val vm = izViewModel { SettingsViewModel(it) }
    val trackers by vm.trackers.collectAsStateWithLifecycle()
    val export by vm.export.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val feedback = LocalFeedback.current
    val saver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
        val e = export
        if (uri != null && e != null) runCatching { context.contentResolver.openOutputStream(uri, "wt")?.use { it.write(e.text.toByteArray(Charsets.UTF_8)) } }
        vm.dismissExport()
    }
    fun share(e: ExportReady) {
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        val f = File(dir, e.fileName).apply { writeText(e.text, Charsets.UTF_8) }
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = e.mime
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, e.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send, "Paylaş: ${e.fileName}"))
        feedback.moment("done")
        vm.dismissExport()
    }
    Page(title = "Dışa aktar", onBack = onBack, overlay = {
        IzSheet(export != null, onDismiss = { vm.dismissExport() }, title = export?.fileName) {
            WideButton("Paylaş", onClick = { export?.let { share(it) } })
            Spacer(Modifier.height(8.dp))
            WideButton("Dosyaya kaydet", kind = ButtonKind.Ghost, onClick = { export?.let { saver.launch(it.fileName) } })
        }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            SectionTitle("Tam yedek")
            NavRow("Yedek al", "Bütün alanlar ve kayıtlar; telefon değişince geri yüklenir", IzColor.accent) { vm.exportBackup() }
            SectionTitle("Bir alanın CSV'si", Modifier.padding(top = 10.dp))
            for (t in trackers) NavRow(t.name, "Noktalı virgüllü, Türkçe Excel'de açılır", Color(t.color.toInt())) { vm.exportCsv(t) }
        }
    }
}

/** Delete data (data_delete): one field's records or everything; a warning, then hold to delete. */
@Composable
fun DeletePage(onBack: () -> Unit) {
    val vm = izViewModel { SettingsViewModel(it) }
    val trackers by vm.trackers.collectAsStateWithLifecycle()
    val done by vm.done.collectAsStateWithLifecycle()
    var target by remember { mutableStateOf<Tracker?>(null) }
    var all by remember { mutableStateOf(false) }
    Page(title = "Verileri sil", onBack = onBack, overlay = {
        IzSheet(target != null || all, onDismiss = { target = null; all = false }, title = if (all) "Tüm veriler silinsin mi?" else "${target?.name}: kayıtlar silinsin mi?") {
            Text(
                if (all) "Bütün kayıtlar ve kendi tanımladığın alanlar silinir; hazır alanlar boş kalır. Geri alınamaz; istersen önce yedek al."
                else "Bu alanın bütün kayıtları silinir; alan durur. Geri alınamaz; istersen önce yedek al.",
                style = style("note", IzColor.warnText), modifier = Modifier.padding(bottom = 14.dp),
            )
            HoldConfirmButton("Sil", onConfirm = { if (all) vm.wipeAll() else target?.let { vm.clearRecords(it) }; target = null; all = false })
        }
    }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(0.dp)) {
            done?.let { d ->
                IzCard(Modifier.padding(bottom = 12.dp)) { Text(d.title, style = style("rowTitle")); for (l in d.lines) Text(l, style = style("note", IzColor.textDim)) }
            }
            for (t in trackers) NavRow(t.name, "Bu alanın kayıtları", Color(t.color.toInt())) { target = t }
            NavRow("Tüm veriler", "Her şey; hazır alanlar boş kalır", IzColor.danger) { all = true }
        }
    }
}

/** "Doğum tarihi 1 Ocak 2000 · boy 170 cm", or what is missing. */
internal fun profileLine(p: Profile?): String {
    val birth = p?.birthDate?.let { LocalDate.ofEpochDay(it) }?.let { "Doğum tarihi ${it.dayOfMonth} ${Tr.months[it.monthValue - 1]} ${it.year}" } ?: "Doğum tarihi girilmedi"
    val height = p?.heightCm?.let { "boy ${Tr.number(it, if (it % 1.0 == 0.0) 0 else 1)} cm" } ?: "boy girilmedi"
    return "$birth · $height"
}

/**
 * Settings › Benim bilgilerim (profile): one birth date and one height, not records; weight is a record of the
 * Kilo star. Saved through the repository's checks (birth date 1900 to today, height 50-250 cm in 0,5 steps).
 */
@Composable
fun BoxScope.ProfileSheet(visible: Boolean, profile: Profile?, onClose: () -> Unit) {
    val repo = LocalContext.current.appContainer.repository
    val feedback = LocalFeedback.current
    val scope = rememberCoroutineScope()
    val fmt = DateTimeFormatter.ofPattern("dd.MM.yyyy")
    var birth by remember(visible) { mutableStateOf(profile?.birthDate?.let { LocalDate.ofEpochDay(it).format(fmt) }.orEmpty()) }
    var height by remember(visible) { mutableStateOf(profile?.heightCm ?: 170.0) }
    var error by remember(visible) { mutableStateOf<String?>(null) }
    IzSheet(visible, onDismiss = onClose, title = "Benim bilgilerim") {
        Text("Tek değer, kayıt değil", style = style("rowMeta", IzColor.textDim))
        NoteField(birth, { birth = it; error = null }, label = "Doğum tarihi", placeholder = "GG.AA.YYYY")
        Text("Boy (cm)", style = style("dayHeader", IzColor.textDim), modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            IconTap(onClick = { feedback.moment("tick"); height = (height - 1).coerceAtLeast(50.0) }, description = "Boy, azalt") { Text("−", style = style("heroValue")) }
            Text(Tr.number(height, if (height % 1.0 == 0.0) 0 else 1), style = style("heroValue"))
            IconTap(onClick = { feedback.moment("tick"); height = (height + 1).coerceAtMost(250.0) }, description = "Boy, artır") { Text("+", style = style("heroValue")) }
        }
        Text("Kilo bir kayıttır: gökteki Kilo yıldızından girilir.", style = style("note", IzColor.textDim), modifier = Modifier.padding(top = 10.dp))
        if (error != null) Text(error!!, style = style("note", IzColor.danger), modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(16.dp))
        WideButton("Kaydet", onClick = {
            val date = runCatching { LocalDate.parse(birth.trim(), fmt) }.getOrNull()
            if (birth.isNotBlank() && date == null) { feedback.moment("reject"); error = "Tarih GG.AA.YYYY biçiminde olmalı."; return@WideButton }
            scope.launch {
                val why = repo.setProfile(date, height, LocalDate.now())
                if (why != null) { feedback.moment("reject"); error = why } else { feedback.moment("save"); onClose() }
            }
        })
    }
}
