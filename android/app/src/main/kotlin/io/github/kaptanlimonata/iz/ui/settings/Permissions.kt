package io.github.kaptanlimonata.iz.ui.settings

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.VisibleForTesting
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.kaptanlimonata.iz.tracking.AndroidHealthSource
import io.github.kaptanlimonata.iz.tracking.PassiveAccess
import io.github.kaptanlimonata.iz.tracking.SleepTrackingService
import io.github.kaptanlimonata.iz.ui.design.ButtonKind
import io.github.kaptanlimonata.iz.ui.design.IzCard
import io.github.kaptanlimonata.iz.ui.design.IzColor
import io.github.kaptanlimonata.iz.ui.design.LocalFeedback
import io.github.kaptanlimonata.iz.ui.design.Page
import io.github.kaptanlimonata.iz.ui.design.SettingRow
import io.github.kaptanlimonata.iz.ui.design.WideButton
import io.github.kaptanlimonata.iz.ui.design.style

/** How a permission is given: a runtime dialog, or a special-access screen of Android's settings. */
sealed interface Grant {
    data class Runtime(val permission: String, val minSdk: Int) : Grant
    /** Special access: its own check, and Android's settings screen that gives it (null where the system has none). */
    class Special(val granted: (Context) -> Boolean, val screen: (Context) -> Intent?) : Grant
    /** Health Connect: its own dialog for the read [permissions]; the state is read from Health Connect (suspending). */
    data class Health(val permissions: Set<String>) : Grant
}

/** One permission İz uses: what it is for, how it is granted, whether it is granted now. */
data class PermissionItem(val key: String, val title: String, val why: String, val grant: Grant)

/** The single list of permissions: the first-launch flow and Settings › İzinler both read it. */
object PermissionCatalog {
    val items = listOf(
        PermissionItem("notifications", "Bildirimler", "Uyku kartı ve ruh hali hatırlatmaları için.", Grant.Runtime(Manifest.permission.POST_NOTIFICATIONS, 33)),
        PermissionItem("activity", "Fiziksel aktivite", "Gece kalktığında adımlarını görmek için; reddedilirse uyku yalnız büyük hareketlerle kaydedilir.", Grant.Runtime(Manifest.permission.ACTIVITY_RECOGNITION, 29)),
        PermissionItem("exactAlarm", "Tam zamanlı alarmlar", "Hatırlatmaların ve uyku kartının kalp atışının zamanında gelmesi için.", Grant.Special(
            granted = { Build.VERSION.SDK_INT < 31 || it.getSystemService(AlarmManager::class.java).canScheduleExactAlarms() },
            screen = { if (Build.VERSION.SDK_INT >= 31) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:${it.packageName}")) else null },
        )),
        // screen time and unlocks, and the day's notification count
        PermissionItem("usage", "Kullanım verisi erişimi", "Ekran süresi ve telefonu açma sayısı için.", Grant.Special(
            granted = { PassiveAccess.usageGranted(it) },
            screen = { PassiveAccess.usageSettingsIntent(it) },
        )),
        PermissionItem("notificationAccess", "Bildirim erişimi", "Günde kaç bildirim geldiğini saymak için; bildirimlerin içeriği okunmaz.", Grant.Special(
            granted = { PassiveAccess.notificationsGranted(it) },
            screen = { PassiveAccess.notificationSettingsIntent(it) },
        )),
        // the watch's steps and sleep through Health Connect, read only (no heart rate)
        PermissionItem("health", "Health Connect", "Saatin adım ve uyku verisini okumak için; veri yalnız senin bilgisayarına gider.",
            Grant.Health(AndroidHealthSource.PERMISSIONS)),
    )

    /** "Fiziksel aktivite": a grant during a running night attaches the step detector to it. */
    private const val ACTIVITY_KEY = "activity"

    /** The UI preferences file (shared with [io.github.kaptanlimonata.iz.ui.design.UiPrefs]) and the flow's flag in it. */
    private const val PREFS = "ui"
    private const val FLOW_DONE = "permissionsFlowDone"

    internal val activity: PermissionItem get() = items.single { it.key == ACTIVITY_KEY }

    fun granted(context: Context, item: PermissionItem): Boolean = when (val g = item.grant) {
        is Grant.Runtime -> Build.VERSION.SDK_INT < g.minSdk || context.checkSelfPermission(g.permission) == PackageManager.PERMISSION_GRANTED
        is Grant.Special -> g.granted(context)
        is Grant.Health -> false   // read with [state]: Health Connect answers suspending
    }

    /** Whether [item] can be given on this phone (Health Connect may be missing) and whether it is given now. */
    data class State(val available: Boolean, val granted: Boolean) { val missing: Boolean get() = available && !granted }

    suspend fun state(context: Context, item: PermissionItem): State = when (val g = item.grant) {
        is Grant.Health -> {
            if (!AndroidHealthSource(context).available()) State(available = false, granted = false)
            else State(true, HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions().containsAll(g.permissions))
        }
        else -> State(true, granted(context, item))
    }

    /** The first-launch flow is shown once; afterwards the permissions page stays in Settings. */
    fun firstLaunchDone(context: Context) = prefs(context).getBoolean(FLOW_DONE, false)
    fun markFirstLaunchDone(context: Context) = prefs(context).edit().putBoolean(FLOW_DONE, true).apply()

    @VisibleForTesting
    internal fun forgetFirstLaunch(context: Context) = prefs(context).edit().remove(FLOW_DONE).commit()

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * The permissions page (permissions): one row per permission with its state and why; "Hepsini aç" walks the
 * missing ones in turn: runtime permissions with the system dialog, special access by opening Android's screen and
 * going on when the user comes back. Shown once at the first launch ([firstLaunch]) and from Settings.
 */
@Composable
fun PermissionsPage(onBack: () -> Unit, firstLaunch: Boolean = false) {
    val context = LocalContext.current
    val feedback = LocalFeedback.current
    var tick by remember { mutableIntStateOf(0) }           // re-read states when we come back
    var walking by remember { mutableStateOf(false) }
    val skipped = remember { mutableSetOf<String>() }   // asked once in this walk; a refusal stays on this page
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose { } }

    val states by produceState(emptyMap<String, PermissionCatalog.State>(), tick) {
        value = PermissionCatalog.items.associate { it.key to PermissionCatalog.state(context, it) }
    }
    val health = rememberLauncherForActivityResult(PermissionController.createRequestPermissionResultContract()) { tick++ }
    val runtime = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) feedback.moment("save")
        if (ok && PermissionCatalog.granted(context, PermissionCatalog.activity) && SleepTrackingService.running) {
            // a grant during a running night adds the step detector to it
            context.startService(Intent(context, SleepTrackingService::class.java).setAction(SleepTrackingService.ACTION_ATTACH_STEPS))
        }
        tick++
    }
    fun request(item: PermissionItem) {
        when (val g = item.grant) {
            is Grant.Runtime -> runtime.launch(g.permission)
            is Grant.Special -> g.screen(context)?.let { context.startActivity(it) }
            is Grant.Health -> health.launch(g.permissions)
        }
        skipped += item.key
    }
    // walking: after each answer (or return from Android's screen) ask the next missing one
    LaunchedEffect(tick, walking) {
        if (!walking) return@LaunchedEffect
        // read fresh, not from [states], which may still hold the answer before the last one
        val n = PermissionCatalog.items.firstOrNull { it.key !in skipped && PermissionCatalog.state(context, it).missing }
        if (n == null) walking = false else request(n)
    }

    Page(title = "İzinler", subtitle = if (firstLaunch) "İz'in çalışması için" else null, onBack = { if (firstLaunch) PermissionCatalog.markFirstLaunchDone(context); onBack() }) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 40.dp)) {
            Text(
                "İz veriyi telefonda ve yalnız senin bilgisayarında tutar; başka bir yere göndermez. Aşağıdaki izinler kayıtların kendiliğinden ve zamanında olması içindir.",
                style = style("note", IzColor.textDim), modifier = Modifier.padding(bottom = 14.dp),
            )
            IzCard {
                for (item in PermissionCatalog.items) {
                    val st = states[item.key] ?: continue
                    val ok = st.granted
                    val state = when { !st.available -> "bu telefonda yok · "; ok -> "açık · "; else -> "kapalı · " }
                    SettingRow(item.title, state + item.why, onClick = if (st.missing) ({ skipped.remove(item.key); request(item) }) else null) {
                        Text(if (!st.available) "yok" else if (ok) "açık" else "aç", style = style("rowMeta", if (st.missing) IzColor.accent else IzColor.textDim))
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            val missing = states.values.count { it.missing }
            if (missing > 0) WideButton("Hepsini aç", onClick = { skipped.clear(); walking = true; tick++ })
            if (firstLaunch) {
                Spacer(Modifier.height(8.dp))
                WideButton(if (missing > 0) "Şimdi değil" else "Devam", kind = ButtonKind.Ghost, onClick = { PermissionCatalog.markFirstLaunchDone(context); onBack() })
            }
        }
    }
}
