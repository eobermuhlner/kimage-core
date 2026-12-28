package ch.obermuhlner.kimage.astro.annotate

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DeepSkyObjectsTest {

    private fun assertPosition(name: String, ra: Double, dec: Double, tolerance: Double = 0.05) {
        val object_ = DeepSkyObjects.name(name)
        assertNotNull(object_, name)
        assertEquals(ra, object_!!.ra, tolerance, "$name RA")
        assertEquals(dec, object_.dec, tolerance, "$name Dec")
    }

    @Test
    fun `southern objects are at their real declination`() {
        assertPosition("M104", 189.998, -11.623)
        assertPosition("M42", 83.822, -5.391)
        assertPosition("M83", 204.254, -29.866)
        assertPosition("M8", 270.92, -24.38, 0.2)
        assertPosition("M22", 279.100, -23.905)
        assertPosition("NGC0253", 11.888, -25.288)
        assertPosition("NGC0104", 6.024, -72.081)
        assertPosition("NGC5139", 201.697, -47.480)
        assertPosition("NGC5128", 201.365, -43.019)
    }

    @Test
    fun `objects just south of the equator keep their sign`() {
        assertPosition("NGC0584", 22.836, -6.868)
        assertTrue(DeepSkyObjects.all().filter { it.name.startsWith("NGC") }.any { it.dec in -1.0..0.0 })
    }

    @Test
    fun `northern objects are unchanged`() {
        assertPosition("M31", 10.685, 41.269)
        assertPosition("M51", 202.470, 47.195)
        assertPosition("M87", 187.706, 12.391)
        assertPosition("NGC7000", 314.7, 44.3, 0.5)
    }

    @Test
    fun `all Messier objects can be found except the duplicate M102`() {
        for (number in (1..110) - 102) {
            assertNotNull(DeepSkyObjects.messier(number), "M$number")
        }
    }

    @Test
    fun `non NGC objects of the addendum are included`() {
        assertEquals("OCl", DeepSkyObjects.messier(45)!!.type)
        assertNotNull(DeepSkyObjects.name("B033"), "Horsehead Nebula")
    }

    @Test
    fun `the clusters of M31 are kept`() {
        assertEquals(288, DeepSkyObjects.all().count { it.name.startsWith("M31 BOL") })
    }

    @Test
    fun `Sharpless regions are included at the right position`() {
        assertPosition("Sh2-155", 344.182, 62.618, 0.1)
        assertPosition("Sh2-240", 85.251, 28.104, 0.1)
        assertTrue(DeepSkyObjects.all().count { it.name.startsWith("Sh2-") } > 250)
    }

    @Test
    fun `dark and bright nebulae and supernova remnants are included`() {
        assertTrue(DeepSkyObjects.all().count { it.name.startsWith("LDN ") } > 1500)
        assertTrue(DeepSkyObjects.all().count { it.name.startsWith("LBN ") } > 800)
        assertTrue(DeepSkyObjects.all().count { it.name.startsWith("vdB ") } > 100)
        assertTrue(DeepSkyObjects.all().count { it.type == "SNR" } > 250)
    }

    @Test
    fun `objects of several catalogs are one entry with the other names as common names`() {
        val orion = DeepSkyObjects.name("NGC1976")!!
        assertTrue(orion.common.contains("Sh2-281"))
        assertEquals(0, DeepSkyObjects.all().count { it.name == "Sh2-281" })
    }

    @Test
    fun `globular clusters of Harris are included with the sign of the declination`() {
        assertPosition("Pal 5", 229.022, -0.112, 0.01)
    }

    @Test
    fun `the globular cluster Mayall II of M31 can be found`() {
        val g1 = DeepSkyObjects.name("Mayall II")!!
        assertEquals("GCl", g1.type)
        assertEquals(8.194, g1.ra, 0.01)
        assertEquals(39.578, g1.dec, 0.01)
    }

    @Test
    fun `Hickson compact groups and the star cloud NGC206 have a size`() {
        assertNotNull(DeepSkyObjects.name("HCG 90")!!.majAx)
        assertNotNull(DeepSkyObjects.name("NGC0206")!!.majAx)
    }
}
