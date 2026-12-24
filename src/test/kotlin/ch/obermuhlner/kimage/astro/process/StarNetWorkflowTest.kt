package ch.obermuhlner.kimage.astro.process

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

class StarNetWorkflowTest {

    private fun load(name: String): ProcessConfig =
        Yaml().loadAs(WorkflowRegistry.loadFromClasspath(name), ProcessConfig::class.java)

    private val starnet = load("osc-narrowband-ha-oiii-starnet")
    private val plain = load("osc-narrowband-ha-oiii")

    private fun dump(step: EnhanceStepConfig): String = Yaml().dump(step)

    @Test
    fun `the starnet workflow separates the stars once with StarNet and keeps them for the branches`() {
        val extract = starnet.enhance.steps.single { it.extractStars != null }.extractStars!!

        assertEquals(StarImageAlgorithm.StarNet, extract.starImageAlgorithm)
        assertEquals(MergeAlgorithm.None, extract.mergeAlgorithm)
        assertNotNull(extract.starnetStretch, "StarNet++ needs a stretched image, the data is linear here")
        assertNotNull(extract.starsOutputName)
        assertTrue(extract.starsBranch.steps.any { it.saturation != null }, "the stars are desaturated")
        assertTrue(extract.backgroundBranch.steps.any { it.targetStretch != null }, "the stretch is applied to the starless image")
    }

    @Test
    fun `every palette puts the registered stars on top and HOO also writes a starless output`() {
        val starsName = starnet.enhance.steps.single { it.extractStars != null }.extractStars!!.starsOutputName

        assertTrue(starnet.enhance.branches!!.isNotEmpty())
        for (palette in starnet.enhance.branches!!) {
            if (palette.name == "HOO") {
                val outputs = palette.branches!!.associateBy { it.name }
                assertEquals(setOf("stars", "starless"), outputs.keys)
                val merge = outputs.getValue("stars").steps.single().mergeWith!!
                assertEquals(starsName, merge.image)
                assertTrue(outputs.getValue("starless").steps.isEmpty())
                assertEquals("HOO", outputs.getValue("stars").outputName)
                assertEquals("HOO_starless", outputs.getValue("starless").outputName)
            } else {
                assertTrue(palette.branches.isNullOrEmpty(), "${palette.name} has no starless output")
                val merge = palette.steps.last().mergeWith!!
                assertEquals(starsName, merge.image, palette.name)
            }
        }
    }

    @Test
    fun `the starnet workflow has no stretch before the star separation`() {
        val steps = starnet.enhance.steps
        val extractIndex = steps.indexOfFirst { it.extractStars != null }

        assertTrue(steps.take(extractIndex).none { it.targetStretch != null || it.autoStretch != null || it.sigmoid != null })
    }

    @Test
    fun `the linear steps before the star separation are the same as in the plain narrowband workflow`() {
        val extractIndex = starnet.enhance.steps.indexOfFirst { it.extractStars != null }

        val starnetPrefix = starnet.enhance.steps.take(extractIndex).map { dump(it) }
        val plainPrefix = plain.enhance.steps.take(extractIndex).map { dump(it) }

        assertEquals(plainPrefix, starnetPrefix)
    }

    @Test
    fun `the stretch of the starless image is the same as in the plain narrowband workflow`() {
        val background = starnet.enhance.steps.single { it.extractStars != null }.extractStars!!.backgroundBranch.steps.map { dump(it) }
        val extractIndex = starnet.enhance.steps.indexOfFirst { it.extractStars != null }
        val plainTail = plain.enhance.steps.drop(extractIndex).map { dump(it) }

        assertEquals(plainTail, background)
    }

    @Test
    fun `the starnet workflow palettes are the same as the palettes of the plain narrowband workflow`() {
        val plainPalettes = plain.enhance.branches!!.associate { it.name to it.steps.map { s -> dump(s) } }

        for (palette in starnet.enhance.branches!!) {
            assertEquals(plainPalettes.getValue(palette.name), palette.steps.filter { it.mergeWith == null }.map { dump(it) }, palette.name)
        }
    }

    private val shoStarnet = load("osc-narrowband-ha-oiii-sii-starnet")
    private val shoPlain = load("osc-narrowband-ha-oiii-sii")

    @Test
    fun `the three band starnet workflow separates the stars with StarNet on linear data`() {
        val extract = shoStarnet.enhance.steps.single { it.extractStars != null }.extractStars!!

        assertEquals(StarImageAlgorithm.StarNet, extract.starImageAlgorithm)
        assertEquals(MergeAlgorithm.None, extract.mergeAlgorithm)
        assertNotNull(extract.starnetStretch)
        assertNotNull(extract.starsOutputName)
        assertTrue(extract.starsBranch.steps.any { it.saturation != null })
        assertTrue(extract.backgroundBranch.steps.any { it.highDynamicRange != null }, "the HDR chain runs on the starless image")
    }

    @Test
    fun `the three band starnet workflow writes a result with stars and a starless result`() {
        val starsName = shoStarnet.enhance.steps.single { it.extractStars != null }.extractStars!!.starsOutputName
        val outputs = shoStarnet.enhance.branches!!.associateBy { it.name }

        assertEquals(setOf("stars", "starless"), outputs.keys)
        assertEquals(starsName, outputs.getValue("stars").steps.single().mergeWith!!.image)
        assertTrue(outputs.getValue("starless").steps.isEmpty())
        assertNotNull(outputs.getValue("stars").outputName)
        assertNotNull(outputs.getValue("starless").outputName)
        assertTrue("{branchName}" in shoStarnet.output.outputName)
    }

    @Test
    fun `the three band starnet workflow has the same steps as the plain three band workflow around the star separation`() {
        val extractIndex = shoStarnet.enhance.steps.indexOfFirst { it.extractStars != null }
        val extract = shoStarnet.enhance.steps[extractIndex].extractStars!!

        assertEquals(shoPlain.enhance.steps.take(extractIndex).map { dump(it) }, shoStarnet.enhance.steps.take(extractIndex).map { dump(it) })
        assertEquals(shoPlain.enhance.steps.drop(extractIndex).map { dump(it) }, extract.backgroundBranch.steps.map { dump(it) })
        assertTrue(shoStarnet.enhance.steps.take(extractIndex).none { it.autoStretch != null || it.sigmoid != null || it.linearPercentile != null })
    }
}
