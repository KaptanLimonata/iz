package io.github.kaptanlimonata.iz

import io.github.kaptanlimonata.iz.domain.Districts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * From a coordinate to province and district on the embedded districts.bin (architecture/tracking.md section 1,
 * "Koordinattan il ve ilçe"): point in polygon, else the nearest district within maxSnapMeters, else abroad. The
 * expected answers and the distances below were computed separately on COD-AB's full-resolution admin-2 GeoJSON.
 */
class DistrictsTest {
    private val d = Districts.read(File("src/main/assets/districts.bin").readBytes())
    private val snap = 1500

    private fun at(lat: Double, lng: Double) = d.locate(lat, lng, snap)

    @Test fun `the file carries its source, licence and the 973 districts of 81 provinces`() {
        assertEquals(973, d.places.size)
        assertEquals(81, d.places.map { it.provinceCode }.toSet().size)
        assertEquals("CC BY-IGO", d.license)
        assertTrue(d.source.startsWith("COD-AB Türkiye"))
        assertEquals("2022-01-01", d.validFrom)
        assertTrue("no doubled dot on i", d.places.none { "i̇" in it.province || "i̇" in it.district })
    }

    @Test fun `known district centres`() {
        // Van's city centre, 1.2 km inside İpekyolu
        assertEquals("TUR.065.009", at(38.4950, 43.3800)!!.districtCode)
        assertEquals("Van", at(38.4950, 43.3800)!!.province)
        // Erzurum's city centre, 525 m inside Yakutiye
        assertEquals("Yakutiye" to "Erzurum", at(39.9050, 41.2650)!!.let { it.district to it.province })
        // Samsun's city centre, 1.1 km inside İlkadım (the data spells it "İlkadim": the code is asserted)
        assertEquals("TUR.055.010" to "Samsun", at(41.2867, 36.3300)!!.let { it.districtCode to it.province })
        // Trabzon's centre, 457 m inside Ortahisar
        assertEquals("Ortahisar" to "Trabzon", at(41.0050, 39.7300)!!.let { it.district to it.province })
    }

    @Test fun `near the coast within maxSnapMeters the nearest district, farther out abroad`() {
        // 437 m off Ortahisar's shore (Trabzon) in the sea; the next district, Akçaabat, is 8.4 km away
        assertEquals("TUR.061.013", at(41.0140, 39.7300)!!.districtCode)
        assertNull("437 m, but snapping off", d.locate(41.0140, 39.7300, 0))
        // 3901 m off Ortahisar's shore: more than 1500 m
        assertNull(at(41.0470, 39.7300))
    }

    @Test fun `the open sea and other countries are abroad`() {
        assertNull("Black Sea, 89 km from Terme (Samsun)", at(42.0, 37.5))
        assertNull("Bucharest", at(44.4268, 26.1025))
        assertNull("Gyumri, 10 km from the border", at(40.7894, 43.8475))
    }
}
