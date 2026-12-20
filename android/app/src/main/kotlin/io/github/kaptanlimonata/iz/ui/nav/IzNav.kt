package io.github.kaptanlimonata.iz.ui.nav

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import io.github.kaptanlimonata.iz.appContainer
import io.github.kaptanlimonata.iz.data.repo.IzRepository
import io.github.kaptanlimonata.iz.domain.BuiltinKey
import io.github.kaptanlimonata.iz.domain.Food
import io.github.kaptanlimonata.iz.domain.NotificationRule
import io.github.kaptanlimonata.iz.domain.ScreenTime
import io.github.kaptanlimonata.iz.domain.TrackerType
import io.github.kaptanlimonata.iz.ui.design.IzEasing
import io.github.kaptanlimonata.iz.ui.design.IzMotion
import io.github.kaptanlimonata.iz.ui.design.LocalMotion
import io.github.kaptanlimonata.iz.ui.field.FieldEditorPage
import io.github.kaptanlimonata.iz.ui.field.FieldLinks
import io.github.kaptanlimonata.iz.ui.field.FieldsPage
import io.github.kaptanlimonata.iz.ui.field.InstantPage
import io.github.kaptanlimonata.iz.ui.field.InstantRecordsPage
import io.github.kaptanlimonata.iz.ui.field.LocationPage
import io.github.kaptanlimonata.iz.ui.field.MoodPage
import io.github.kaptanlimonata.iz.ui.field.NotificationsPage
import io.github.kaptanlimonata.iz.ui.field.OwnFieldPage
import io.github.kaptanlimonata.iz.ui.field.PassiveDaysPage
import io.github.kaptanlimonata.iz.ui.field.PlacePage
import io.github.kaptanlimonata.iz.ui.field.PlaceRecordsPage
import io.github.kaptanlimonata.iz.ui.field.ScreenPage
import io.github.kaptanlimonata.iz.ui.field.SessionPage
import io.github.kaptanlimonata.iz.ui.field.SessionRecordsPage
import io.github.kaptanlimonata.iz.ui.field.SleepPage
import io.github.kaptanlimonata.iz.ui.field.SleepRecordsPage
import io.github.kaptanlimonata.iz.ui.field.StepsDaysPage
import io.github.kaptanlimonata.iz.ui.field.StepsPage
import io.github.kaptanlimonata.iz.ui.field.TimelineImportPage
import io.github.kaptanlimonata.iz.ui.meal.CatalogPage
import io.github.kaptanlimonata.iz.ui.meal.FoodEditPage
import io.github.kaptanlimonata.iz.ui.meal.FoodPickPage
import io.github.kaptanlimonata.iz.ui.meal.MealEntryPage
import io.github.kaptanlimonata.iz.ui.meal.MealPage
import io.github.kaptanlimonata.iz.ui.mood.MoodSkyEntry
import io.github.kaptanlimonata.iz.ui.relations.RelationKind
import io.github.kaptanlimonata.iz.ui.relations.RelationScreen
import io.github.kaptanlimonata.iz.ui.settings.DeletePage
import io.github.kaptanlimonata.iz.ui.settings.DuetPage
import io.github.kaptanlimonata.iz.ui.settings.ExportPage
import io.github.kaptanlimonata.iz.ui.settings.HealthRationalePage
import io.github.kaptanlimonata.iz.ui.settings.ImportPage
import io.github.kaptanlimonata.iz.ui.settings.PermissionCatalog
import io.github.kaptanlimonata.iz.ui.settings.PermissionsPage
import io.github.kaptanlimonata.iz.ui.settings.SettingsPage
import io.github.kaptanlimonata.iz.ui.settings.SyncPage
import io.github.kaptanlimonata.iz.ui.sky.SkyScreen
import io.github.kaptanlimonata.iz.ui.status.StatusPage
import kotlinx.serialization.Serializable

@Serializable object SkyRoute
/** A field's page; [entry] opens today's entry sheet on arrival (the sky's hold on location and own fields). */
@Serializable data class FieldRoute(val trackerId: Long, val type: String, val entry: Boolean = false)
@Serializable data class RecordsRoute(val trackerId: Long, val type: String = TrackerType.SLEEP.name)
/** A new mood measurement; a record is edited on the mood page (edit_mood). */
@Serializable data class MoodEntryRoute(val trackerId: Long)
@Serializable object SettingsRoute
@Serializable object ImportRoute
@Serializable object ExportRoute
@Serializable object DeleteRoute
@Serializable data class PermissionsRoute(val firstLaunch: Boolean = false)
/** What İz reads from Health Connect and why; Health Connect links here. */
@Serializable data object HealthRationaleRoute
/** Settings › Yemek kataloğu. */
@Serializable data object CatalogRoute
/** The place stays and trips. */
@Serializable data class PlaceRecordsRoute(val trackerId: Long)
/** Importing a Google Maps Timeline export. */
@Serializable data object TimelineImportRoute
/** The location field's older day records (one place per day). */
@Serializable data class LegacyLocationRoute(val trackerId: Long)
/** Durum (status.md). */
@Serializable data object StatusRoute
/** A relation screen, by [RelationKind] name; opened from a sky line or a field page's "Bağlar". */
@Serializable data class RelationRoute(val kind: String)
/** "Bilgisayarla eşitleme". */
@Serializable data object SyncRoute
/** "Claude bağlantısı". */
@Serializable data object DuetRoute
/** Steps day by day, for corrections (field_steps "Günlere göre"). */
@Serializable data object StepsDaysRoute
/** A collected kind's days page with its corrections (screen_on, notifications). */
@Serializable data class PassiveDaysRoute(val kind: String)
/** A meal's entry: a new meal ([sessionId] 0) or a stored one (meal_new, edit_meal, end_meal). */
@Serializable data class MealEntryRoute2(val trackerId: Long, val sessionId: Long)
/** Choosing a food from the catalog for a meal (food_pick). */
@Serializable data class FoodPickRoute(val sessionId: Long)
/** A food to edit: a ready one by [key], the user's own by [userFoodId]; neither: a new food. */
@Serializable data class FoodEditRoute(val key: String?, val userFoodId: Long)
@Serializable object FieldsRoute
@Serializable data class FieldEditorRoute(val trackerId: Long = 0L)

/** Creates a screen ViewModel with the app repository injected. */
@Composable
inline fun <reified VM : ViewModel> izViewModel(key: String? = null, crossinline create: (IzRepository) -> VM): VM {
    val repo = LocalContext.current.appContainer.repository
    return viewModel(key = key) { create(repo) }
}

/**
 * The Constellation's navigation (handoff/screens.md "Geçişler"): pages appear from 104 % scale and fade in
 * (motion.pageEnter), leave to 98 % and fade out (motion.pageExit). [deepLink] opens a route over the sky (a reminder).
 */
@Composable
fun IzNavHost(nav: NavHostController = rememberNavController(), deepLink: Any? = null, deepLinkKey: Long = 0L) {
    val motion = LocalMotion.current
    val enterOpacity = motion.ms("pageEnter", "opacityMs")
    val enterScale = motion.ms("pageEnter", "transformMs")
    val exitOpacity = motion.ms("pageExit", "opacityMs")
    val exitScale = motion.ms("pageExit", "transformMs")
    val context = LocalContext.current
    val back: () -> Unit = { nav.popBackStack() }
    NavHost(
        navController = nav,
        startDestination = SkyRoute,
        enterTransition = { fadeIn(tween(enterOpacity)) + scaleIn(tween(enterScale, easing = IzEasing.standard), initialScale = IzMotion.pageEnterFromScale) },
        exitTransition = { fadeOut(tween(exitOpacity)) },
        popEnterTransition = { fadeIn(tween(enterOpacity)) },
        popExitTransition = { fadeOut(tween(exitOpacity)) + scaleOut(tween(exitScale), targetScale = IzMotion.pageExitToScale) },
    ) {
        composable<SkyRoute> {
            SkyScreen(
                onOpenTracker = { t -> nav.navigate(FieldRoute(t.id, t.type.name)) },
                onSettings = { nav.navigate(SettingsRoute) },
                onMoodEntry = { t -> nav.navigate(MoodEntryRoute(t.id)) },
                onDayEntry = { t -> nav.navigate(FieldRoute(t.id, t.type.name, entry = true)) },
                onMealEntry = { tid, sid -> nav.navigate(MealEntryRoute2(tid, sid)) },
                onStatus = { nav.navigate(StatusRoute) },
                onLink = { k -> nav.navigate(RelationRoute(k.name)) },
            )
            // all permissions in one flow at the first launch
            LaunchedEffect(Unit) { if (!PermissionCatalog.firstLaunchDone(context)) nav.navigate(PermissionsRoute(firstLaunch = true)) }
        }
        composable<FieldRoute> { entry ->
            val r = entry.toRoute<FieldRoute>()
            // a field page's "Bağlar" (screens.md): the relations of the field, each opening its screen
            val links = { key: String -> @Composable { FieldLinks(key) { k -> nav.navigate(RelationRoute(k.name)) } } }
            when (TrackerType.valueOf(r.type)) {
                TrackerType.SLEEP -> SleepPage(r.trackerId, onBack = back, onRecords = { nav.navigate(RecordsRoute(r.trackerId, r.type)) }, links = links("sleep"))
                // stays by province and district; the older day records stay reachable from the records
                TrackerType.LOCATION -> PlacePage(onBack = back, onRecords = { nav.navigate(PlaceRecordsRoute(r.trackerId)) },
                    onImport = { nav.navigate(TimelineImportRoute) }, openEntry = r.entry, links = links("location"))
                TrackerType.MOOD -> MoodPage(r.trackerId, onBack = back, onNew = { nav.navigate(MoodEntryRoute(r.trackerId)) }, links = links("mood"))
                TrackerType.PASSIVE -> {
                    val t by context.appContainer.repository.observeTracker(r.trackerId).collectAsState(initial = null)
                    when (t?.builtinKey) {
                        null -> Unit
                        BuiltinKey.STEPS -> StepsPage(onBack = back, onDays = { nav.navigate(StepsDaysRoute) }, links = links("steps"))
                        // the collector's values, not a field's day entries (design field_screen, field_notif)
                        BuiltinKey.SCREEN -> ScreenPage(onBack = back, onDays = { nav.navigate(PassiveDaysRoute(ScreenTime.SCREEN_ON)) }, links = links(BuiltinKey.SCREEN))
                        BuiltinKey.NOTIFICATIONS -> NotificationsPage(onBack = back, onDays = { nav.navigate(PassiveDaysRoute(NotificationRule.KIND)) }, links = links(BuiltinKey.NOTIFICATIONS))
                        else -> OwnFieldPage(r.trackerId, onBack = back, onEdit = { nav.navigate(FieldEditorRoute(r.trackerId)) }, openEntry = r.entry, links = links(t?.builtinKey ?: ""))
                    }
                }
                TrackerType.INSTANT -> InstantPage(r.trackerId, onBack = back, onRecords = { nav.navigate(RecordsRoute(r.trackerId, r.type)) }, openEntry = r.entry)
                TrackerType.SESSION -> {
                    // the meal field has its own page (items and kcal); the other session fields share one
                    val t by context.appContainer.repository.observeTracker(r.trackerId).collectAsState(initial = null)
                    when {
                        t == null -> Unit
                        t!!.builtinKey == BuiltinKey.MEAL -> MealPage(r.trackerId, onBack = back,
                            onEntry = { sid -> nav.navigate(MealEntryRoute2(r.trackerId, sid)) }, onRecords = { nav.navigate(RecordsRoute(r.trackerId, r.type)) })
                        else -> SessionPage(r.trackerId, onBack = back, onRecords = { nav.navigate(RecordsRoute(r.trackerId, r.type)) })
                    }
                }
                else -> OwnFieldPage(r.trackerId, onBack = back, onEdit = { nav.navigate(FieldEditorRoute(r.trackerId)) }, openEntry = r.entry)
            }
        }
        composable<RecordsRoute> { entry ->
            val r = entry.toRoute<RecordsRoute>()
            when (r.type) {
                TrackerType.SESSION.name -> SessionRecordsPage(r.trackerId, onBack = back)
                TrackerType.INSTANT.name -> InstantRecordsPage(r.trackerId, onBack = back)
                else -> SleepRecordsPage(r.trackerId, onBack = back)
            }
        }
        composable<MoodEntryRoute> { entry ->
            val r = entry.toRoute<MoodEntryRoute>()
            MoodSkyEntry(r.trackerId, onBack = back)
        }
        composable<SettingsRoute> {
            SettingsPage(
                onBack = back,
                onImport = { nav.navigate(ImportRoute) }, onExport = { nav.navigate(ExportRoute) }, onDelete = { nav.navigate(DeleteRoute) },
                onPermissions = { nav.navigate(PermissionsRoute()) }, onFields = { nav.navigate(FieldsRoute) },
                onCatalog = { nav.navigate(CatalogRoute) }, onSync = { nav.navigate(SyncRoute) }, onDuet = { nav.navigate(DuetRoute) },
            )
        }
        composable<SyncRoute> { SyncPage(onBack = back) }
        composable<DuetRoute> { DuetPage(onBack = back, onSync = { nav.navigate(SyncRoute) }) }
        composable<MealEntryRoute2> { entry ->
            val r = entry.toRoute<MealEntryRoute2>()
            MealEntryPage(r.trackerId, r.sessionId, onBack = back, onPick = { sid -> nav.navigate(FoodPickRoute(sid)) })
        }
        composable<FoodPickRoute> { entry -> FoodPickPage(entry.toRoute<FoodPickRoute>().sessionId, onBack = back) }
        composable<StepsDaysRoute> { StepsDaysPage(onBack = back) }
        composable<PassiveDaysRoute> { entry -> PassiveDaysPage(entry.toRoute<PassiveDaysRoute>().kind, onBack = back) }
        composable<RelationRoute> { entry ->
            RelationScreen(
                kind = RelationKind.valueOf(entry.toRoute<RelationRoute>().kind),
                onBack = back,
                onOpen = { k -> nav.navigate(RelationRoute(k.name)) },
                onPermissions = { nav.navigate(PermissionsRoute()) },
                onImport = { nav.navigate(TimelineImportRoute) },
            )
        }
        composable<StatusRoute> { StatusPage(onBack = back, onPermissions = { nav.navigate(PermissionsRoute()) }) }
        composable<PlaceRecordsRoute> { entry ->
            val id = entry.toRoute<PlaceRecordsRoute>().trackerId
            PlaceRecordsPage(onBack = back, onLegacy = { nav.navigate(LegacyLocationRoute(id)) })
        }
        composable<TimelineImportRoute> { TimelineImportPage(onBack = back) }
        composable<LegacyLocationRoute> { entry -> LocationPage(entry.toRoute<LegacyLocationRoute>().trackerId, onBack = back) }
        composable<CatalogRoute> {
            CatalogPage(
                onBack = back,
                onFood = { f -> nav.navigate(FoodEditRoute(f.key, f.userFoodId ?: 0L)) },
                onNew = { nav.navigate(FoodEditRoute(null, 0L)) },
            )
        }
        composable<FoodEditRoute> { entry ->
            val r = entry.toRoute<FoodEditRoute>()
            val repo = context.appContainer.repository
            // a new food has neither key; a ready food is found by its key, the user's own by its row id
            val food by produceState<Food?>(null, r) {
                value = repo.foods(includeHidden = true).firstOrNull { f -> (r.key != null && f.key == r.key) || (r.key == null && r.userFoodId != 0L && f.userFoodId == r.userFoodId) }
            }
            if (r.key == null && r.userFoodId == 0L) FoodEditPage(null, onBack = back)
            else food?.let { FoodEditPage(it, onBack = back) }
        }
        composable<ImportRoute> { ImportPage(onBack = back) }
        composable<ExportRoute> { ExportPage(onBack = back) }
        composable<DeleteRoute> { DeletePage(onBack = back) }
        composable<HealthRationaleRoute> { HealthRationalePage(onBack = { if (!nav.popBackStack()) nav.navigate(SkyRoute) }) }
        composable<PermissionsRoute> { entry -> PermissionsPage(onBack = back, firstLaunch = entry.toRoute<PermissionsRoute>().firstLaunch) }
        composable<FieldsRoute> { FieldsPage(onBack = back, onEdit = { nav.navigate(FieldEditorRoute(it)) }, onNew = { nav.navigate(FieldEditorRoute()) }) }
        composable<FieldEditorRoute> { entry ->
            val id = entry.toRoute<FieldEditorRoute>().trackerId
            FieldEditorPage(if (id == 0L) null else id, onBack = back)
        }
    }
    LaunchedEffect(deepLinkKey) {
        if (deepLink != null && deepLinkKey != 0L) nav.navigate(deepLink)
    }
}
