package io.github.kaptanlimonata.iz

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.kaptanlimonata.iz.data.backup.Csv
import io.github.kaptanlimonata.iz.data.db.InstantEntry
import io.github.kaptanlimonata.iz.data.db.IzDatabase
import io.github.kaptanlimonata.iz.data.db.MealItem
import io.github.kaptanlimonata.iz.data.db.Session
import io.github.kaptanlimonata.iz.data.db.Tracker
import io.github.kaptanlimonata.iz.domain.TrackerType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** CSV of schema 4 (tracking.md section 7): an `ekleyen` column on every row; the meal tracker has one row per item. */
@RunWith(AndroidJUnit4::class)
class CsvTest {
    private lateinit var db: IzDatabase

    @Before fun open() {
        db = Room.inMemoryDatabaseBuilder(InstrumentationRegistry.getInstrumentation().targetContext, IzDatabase::class.java).build()
    }

    @After fun close() = db.close()

    private fun lines(csv: String) = csv.removePrefix("﻿").trimEnd().split("\r\n")

    @Test fun mealHasOneRowPerItemWithWhoAddedIt(): Unit = runBlocking {
        val meal = Tracker(name = "Yemek", type = TrackerType.SESSION, color = 0, icon = "coffee", builtinKey = "meal")
        val id = db.trackerDao().insert(meal)
        // 2026-12-17 12:00 and 12:20 as naive epoch minutes
        val start = 29957760L + 720
        val s = db.sessionDao().insert(Session(trackerId = id, startAt = start, endAt = start + 20, addedBy = "claude"))
        db.mealItemDao().insertAll(
            listOf(
                MealItem(sessionId = s, position = 0, foodKey = "makarna", name = "Makarna", unit = "tabak", quantity = 3.0, grams = 471.0, kcal = 744.2, kcalPer100g = 158.0),
                MealItem(sessionId = s, position = 1, name = "Annemin çorbası", unit = "kase", quantity = 1.0, kcal = 180.0, addedBy = "claude"),
            )
        )
        val out = lines(Csv.export(db, meal.copy(id = id)))
        assertEquals("baslangic_tarih;baslangic_saat;bitis_tarih;bitis_saat;yemek;birim;miktar;gram;kcal;ekleyen", out[0])
        assertEquals("2026-12-17;12:00;2026-12-17;12:20;Makarna;tabak;3;471;744,2;user", out[1])
        assertEquals("2026-12-17;12:00;2026-12-17;12:20;Annemin çorbası;kase;1;;180;claude", out[2])
        assertEquals(3, out.size)
    }

    @Test fun otherTrackersEndWithWhoAddedIt(): Unit = runBlocking {
        val water = Tracker(name = "Su", type = TrackerType.INSTANT, color = 0, icon = "water", unit = "ml", decimals = 0, builtinKey = "water")
        val id = db.trackerDao().insert(water)
        db.instantDao().insertAll(listOf(InstantEntry(trackerId = id, at = 29957760L + 600, value = 330.0, addedBy = "claude")))
        val out = lines(Csv.export(db, water.copy(id = id)))
        assertEquals("tarih;saat;deger;not;ekleyen", out[0])
        assertEquals("2026-12-17;10:00;330;;claude", out[1])
    }
}
