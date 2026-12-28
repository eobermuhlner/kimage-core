package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.remap.SignalSpec
import ch.obermuhlner.kimage.core.image.remap.SignalTransform
import ch.obermuhlner.kimage.core.image.remap.remapChannels
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.yaml.snakeyaml.Yaml

/** The colour branches of the osc-broadband workflow work on the stretched image, whose sky is nearly black. */
class BroadbandBranchesTest {

    private fun branches(): List<BranchConfig> =
        Yaml().loadAs(WorkflowRegistry.loadFromClasspath("osc-broadband"), ProcessConfig::class.java).enhance.branches!!

    private fun apply(branch: BranchConfig, r: Double, g: Double, b: Double): Triple<Double, Double, Double> {
        val cfg = branch.steps.single().remapChannels!!
        val signals = cfg.signals.mapValues { (_, sc) ->
            SignalSpec(
                from = sc.from,
                transform = sc.transform?.let { t -> SignalTransform(type = t.type, gamma = t.gamma, scale = t.scale, offset = t.offset, midpoint = t.midpoint, strength = t.strength) },
                expression = sc.expression,
            )
        }
        val image = MatrixImage(DoubleMatrix.matrixOf(1, 1, r), DoubleMatrix.matrixOf(1, 1, g), DoubleMatrix.matrixOf(1, 1, b))
        val result = image.remapChannels(signals, mapOf(Channel.Red to cfg.red, Channel.Green to cfg.green, Channel.Blue to cfg.blue))
        return Triple(result.getPixel(0, 0, Channel.Red), result.getPixel(0, 0, Channel.Green), result.getPixel(0, 0, Channel.Blue))
    }

    @Test
    fun `broadband workflow keeps only the branches with a visibly different result`() {
        assertEquals(
            listOf("RGB", "Luminance Driven", "OpponentColor", "PopulationSplit", "CinematicNebula", "DustEnhancement", "SynLRGB_Full"),
            branches().map { it.name }
        )
    }

    @Test
    fun `no branch tints the dark sky`() {
        for (branch in branches()) {
            val (r, g, b) = apply(branch, 0.02, 0.02, 0.02)
            assertTrue(maxOf(r, g, b) < 0.06, "${branch.name} sky is too bright: $r $g $b")
            assertTrue(maxOf(r, g, b) - minOf(r, g, b) < 0.03, "${branch.name} sky is tinted: $r $g $b")
        }
    }

    @Test
    fun `cinematic branch makes the halpha nebula warmer than the shadows`() {
        val branch = branches().single { it.name == "CinematicNebula" }
        val (nr, _, nb) = apply(branch, 0.5, 0.3, 0.2)
        assertTrue(nr > nb + 0.15, "nebula is not orange: $nr $nb")
        val (sr, _, sb) = apply(branch, 0.12, 0.12, 0.12)
        assertTrue(sb > sr, "shadows are not teal: $sr $sb")
    }
}
