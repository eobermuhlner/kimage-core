package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.cosmetic.CosmeticCorrectionConfig
import ch.obermuhlner.kimage.astro.cosmetic.CosmeticCorrectionMode
import ch.obermuhlner.kimage.core.image.bayer.DebayerInterpolation
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.yaml.snakeyaml.Yaml

class AstroProcessConfigTest {

    @Test
    fun `BranchConfig has correct defaults`() {
        val config = BranchConfig()
        assertEquals("", config.name)
        assertEquals(mutableListOf<EnhanceStepConfig>(), config.steps)
    }

    @Test
    fun `BranchConfig has outputName defaulting to null`() {
        val config = BranchConfig()
        assertNull(config.outputName)
    }

    @Test
    fun `BranchConfig has branches defaulting to null`() {
        val config = BranchConfig()
        assertNull(config.branches)
    }

    @Test
    fun `BranchConfig two-level nested branch YAML deserializes correctly`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            """
            branches:
              - name: HOO
                branches:
                  - name: Soft
                  - name: Hard
            """.trimIndent(),
            EnhanceConfig::class.java
        )
        val hooBranch = config.branches!![0]
        assertEquals("HOO", hooBranch.name)
        assertNotNull(hooBranch.branches)
        assertEquals(2, hooBranch.branches!!.size)
        assertEquals("Soft", hooBranch.branches!![0].name)
        assertEquals("Hard", hooBranch.branches!![1].name)
    }

    @Test
    fun `BranchConfig flat YAML without branches field deserializes without error`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            """
            branches:
              - name: HOO
                steps: []
            """.trimIndent(),
            EnhanceConfig::class.java
        )
        val hooBranch = config.branches!![0]
        assertEquals("HOO", hooBranch.name)
        assertNull(hooBranch.branches)
    }

    @Test
    fun `EnhanceConfig has branches and input fields`() {
        val config = EnhanceConfig()
        assertNull(config.branches)
        assertNull(config.input)
    }

    @Test
    fun `StackConfig has perFrame field defaulting to false`() {
        val config = StackConfig()
        assertFalse(config.perFrame)
    }

    @Test
    fun `FormatConfig has exposure filter fields`() {
        val config = FormatConfig()
        assertNull(config.minExposureSeconds)
        assertNull(config.maxExposureSeconds)
    }

    @Test
    fun `ProcessConfig has sources field`() {
        val config = ProcessConfig()
        assertNull(config.sources)
    }

    @Test
    fun `InfoTokens includes branchName and frameIndex`() {
        assertNotNull(InfoTokens.branchName)
        assertNotNull(InfoTokens.frameIndex)
    }

    @Test
    fun `EnhanceStepConfig mapping to EnhanceStepType`() {
        assertEquals(EnhanceStepType.Debayer, EnhanceStepConfig(debayer = DebayerConfig()).type)
        assertEquals(EnhanceStepType.Crop, EnhanceStepConfig(crop = RectangleConfig()).type)
        assertEquals(EnhanceStepType.Rotate, EnhanceStepConfig(rotate = RotateConfig()).type)
        assertEquals(EnhanceStepType.ReduceNoise, EnhanceStepConfig(reduceNoise = ReduceNoiseConfig()).type)
        assertEquals(EnhanceStepType.TGVDenoise, EnhanceStepConfig(tgvDenoise = TGVDenoiseConfig()).type)
        assertEquals(EnhanceStepType.Whitebalance, EnhanceStepConfig(whitebalance = WhitebalanceConfig()).type)
        assertEquals(EnhanceStepType.RemoveBackground, EnhanceStepConfig(removeBackground = RemoveBackgroundConfig()).type)
        assertEquals(EnhanceStepType.AutoStretch, EnhanceStepConfig(autoStretch = AutoStretchConfig()).type)
        assertEquals(EnhanceStepType.Sigmoid, EnhanceStepConfig(sigmoid = SigmoidConfig()).type)
        assertEquals(EnhanceStepType.ArcSinh, EnhanceStepConfig(arcsinh = AsinhConfig()).type)
        assertEquals(EnhanceStepType.GHS, EnhanceStepConfig(generalizedHyperbolicStretch = GHSConfig()).type)
        assertEquals(EnhanceStepType.LinearPercentile, EnhanceStepConfig(linearPercentile = LinearPercentileConfig()).type)
        assertEquals(EnhanceStepType.Blur, EnhanceStepConfig(blur = BlurConfig()).type)
        assertEquals(EnhanceStepType.Sharpen, EnhanceStepConfig(sharpen = SharpenConfig()).type)
        assertEquals(EnhanceStepType.UnsharpMask, EnhanceStepConfig(unsharpMask = UnsharpMaskConfig()).type)
        assertEquals(EnhanceStepType.HighDynamicRange, EnhanceStepConfig(highDynamicRange = HighDynamicRangeConfig()).type)
        assertEquals(EnhanceStepType.CosmeticCorrection, EnhanceStepConfig(cosmeticCorrection = CosmeticCorrectionConfig()).type)
        assertEquals(EnhanceStepType.Deconvolve, EnhanceStepConfig(deconvolve = DeconvolutionConfig()).type)
        assertEquals(EnhanceStepType.ExtractStars, EnhanceStepConfig(extractStars = ExtractStarsConfig()).type)
        assertEquals(EnhanceStepType.RemoveStars, EnhanceStepConfig(removeStars = RemoveStarsConfig()).type)
        assertEquals(EnhanceStepType.Decompose, EnhanceStepConfig(decompose = DecomposeConfig()).type)
        assertEquals(EnhanceStepType.CompositeChannels, EnhanceStepConfig(compositeChannels = CompositeChannelsConfig()).type)
        assertEquals(EnhanceStepType.MergeWith, EnhanceStepConfig(mergeWith = MergeWithConfig()).type)
        assertEquals(EnhanceStepType.StackSources, EnhanceStepConfig(stackSources = StackSourcesConfig()).type)
        assertEquals(EnhanceStepType.MaskedProcess, EnhanceStepConfig(maskedProcess = MaskedProcessConfig()).type)
        assertEquals(EnhanceStepType.Quantize, EnhanceStepConfig(quantize = QuantizeConfig()).type)
        assertEquals(EnhanceStepType.Edge, EnhanceStepConfig(edge = EdgeConfig()).type)
        assertEquals(EnhanceStepType.RemapChannels, EnhanceStepConfig(remapChannels = RemapChannelsConfig()).type)
    }

    @Test
    fun `StarImageAlgorithm has expected values`() {
        assertEquals(4, StarImageAlgorithm.values().size)
        assertEquals(StarImageAlgorithm.Copy, StarImageAlgorithm.valueOf("Copy"))
        assertEquals(StarImageAlgorithm.Subtract, StarImageAlgorithm.valueOf("Subtract"))
        assertEquals(StarImageAlgorithm.SoftMaskedMultiply, StarImageAlgorithm.valueOf("SoftMaskedMultiply"))
    }

    @Test
    fun `MergeAlgorithm has expected values`() {
        assertEquals(3, MergeAlgorithm.values().size)
        assertEquals(MergeAlgorithm.LinearSoftBlend, MergeAlgorithm.valueOf("LinearSoftBlend"))
        assertEquals(MergeAlgorithm.AdditiveMerge, MergeAlgorithm.valueOf("AdditiveMerge"))
    }

    @Test
    fun `ExtractStarsConfig has correct defaults`() {
        val config = ExtractStarsConfig()
        assertEquals(2.0, config.factor)
        assertEquals(5, config.softMaskBlurRadius)
        assertEquals(InpaintAlgorithm.Erosion, config.inpaint)
        assertEquals(StarImageAlgorithm.Subtract, config.starImageAlgorithm)
        assertEquals(MergeAlgorithm.AdditiveMerge, config.mergeAlgorithm)
    }

    @Test
    fun `ExtractStarsConfig starnet settings are optional`() {
        val config = ExtractStarsConfig()
        org.junit.jupiter.api.Assertions.assertNull(config.starnetExecutable)
        assertEquals(256, config.starnetStride)
        org.junit.jupiter.api.Assertions.assertNull(config.starnetStretch)
        org.junit.jupiter.api.Assertions.assertNull(config.starsOutputName)
        assertEquals(MergeAlgorithm.None, MergeAlgorithm.valueOf("None"))
        assertEquals(MergeMethod.Screen, MergeMethod.valueOf("Screen"))
        assertEquals(MergeMethod.Add, MergeMethod.valueOf("Add"))
        assertEquals(StarImageAlgorithm.StarNet, StarImageAlgorithm.valueOf("StarNet"))
    }

    @Test
    fun `TGVDenoiseConfig has correct defaults`() {
        val cfg = TGVDenoiseConfig()
        assertEquals(100.0, cfg.lambda)
        assertEquals(1.0, cfg.alpha0)
        assertEquals(2.0, cfg.alpha1)
        assertEquals(100, cfg.iterations)
    }

    @Test
    fun `HighDynamicRangeConfig has correct defaults`() {
        val cfg = HighDynamicRangeConfig()
        assertEquals(3, cfg.saturationBlurRadius)
        assertEquals(0.2, cfg.contrastWeight)
        assertEquals(0.1, cfg.saturationWeight)
        assertEquals(1.0, cfg.exposureWeight)
    }

    @Test
    fun `CosmeticCorrectionConfig has correct defaults`() {
        val cfg = CosmeticCorrectionConfig()
        assertTrue(cfg.enabled)
        assertEquals(CosmeticCorrectionMode.Both, cfg.mode)
        assertEquals(5.0, cfg.sigmaThreshold)
        assertEquals(2, cfg.checkRadius)
        assertEquals(1, cfg.fixRadius)
        assertEquals(0.01, cfg.minNetNoise)
    }

    @Test
    fun `HighlightProtectionConfig has correct defaults`() {
        val cfg = HighlightProtectionConfig()
        assertEquals(0.5, cfg.threshold)
    }

    @Test
    fun `EnhanceStepConfig highlightProtection defaults to null`() {
        assertNull(EnhanceStepConfig(sigmoid = SigmoidConfig()).highlightProtection)
    }

    @Test
    fun `QuantizeConfig defaults and validation`() {
        assertEquals(16, QuantizeConfig().levels)
        assertThrows<IllegalArgumentException> { QuantizeConfig(levels = 1) }
    }

    @Test
    fun `EdgeConfig defaults`() {
        assertEquals(EdgeAlgorithm.Sobel, EdgeConfig().algorithm)
        assertEquals(1.0, EdgeConfig().strength)
    }

    @Test
    fun `DeconvolutionConfig has correct defaults`() {
        val cfg = DeconvolutionConfig()
        assertEquals(DeconvolutionAlgorithm.RichardsonLucy, cfg.algorithm)
        assertEquals(1.5, cfg.psfSigma)
        assertEquals(20, cfg.iterations)
        assertEquals(0.01, cfg.noiseLevel)
    }

    @Test
    fun `RemoveBackgroundConfig has correct defaults`() {
        val cfg = RemoveBackgroundConfig()
        assertEquals(50, cfg.medianRadius)
        assertEquals(1.5, cfg.power)
        assertEquals(0.01, cfg.offset)
        assertEquals(FixPointType.FourCorners, cfg.fixPoints.type)
    }

    @Test
    fun `RemapChannelsConfig has identity matrix defaults`() {
        val cfg = RemapChannelsConfig()
        assertEquals(mapOf("red" to 1.0), cfg.red)
        assertEquals(mapOf("green" to 1.0), cfg.green)
        assertEquals(mapOf("blue" to 1.0), cfg.blue)
        assertEquals(emptyMap<String, SignalConfig>(), cfg.signals)
    }

    @Test
    fun `RemapChannelsConfig deserializes legacy per-channel weight YAML`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            """
            red:
              red: 1.0
            green:
              blue: 1.0
            blue:
              blue: 1.0
            """.trimIndent(),
            RemapChannelsConfig::class.java
        )
        assertEquals(mapOf("red" to 1.0), config.red)
        assertEquals(mapOf("blue" to 1.0), config.green)
        assertEquals(mapOf("blue" to 1.0), config.blue)
        assertEquals(emptyMap<String, SignalConfig>(), config.signals)
    }

    @Test
    fun `RemapChannelsConfig deserializes signals block from YAML`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            """
            signals:
              ha:
                from:
                  red: 1.0
              oiii:
                from:
                  green: 0.7
                  blue: 0.3
            red:
              ha: 0.0
            green:
              oiii: 1.0
            blue:
              oiii: 0.0
            """.trimIndent(),
            RemapChannelsConfig::class.java
        )
        assertEquals(mapOf("red" to 1.0), config.signals["ha"]!!.from)
        assertNull(config.signals["ha"]!!.transform)
        assertEquals(mapOf("green" to 0.7, "blue" to 0.3), config.signals["oiii"]!!.from)
        assertEquals(mapOf("ha" to 0.0), config.red)
        assertEquals(mapOf("oiii" to 1.0), config.green)
        assertEquals(mapOf("oiii" to 0.0), config.blue)
    }

    @Test
    fun `SignalConfig with expression field deserializes correctly from YAML`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            """
            signals:
              ha:
                from:
                  red: 1.0
              s-synthetic:
                expression: "ha * 2.0"
            red:
              ha: 1.0
            green:
              s-synthetic: 1.0
            blue:
              blue: 1.0
            """.trimIndent(),
            RemapChannelsConfig::class.java
        )
        assertEquals(mapOf("red" to 1.0), config.signals["ha"]!!.from)
        assertEquals("ha * 2.0", config.signals["s-synthetic"]!!.expression)
        assertEquals(emptyMap<String, Double>(), config.signals["s-synthetic"]!!.from)
    }

    @Test
    fun `SignalConfig with both expression and from deserializes without error (validation deferred to core)`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            """
            signals:
              sig:
                from:
                  red: 1.0
                expression: "red * 2.0"
            red:
              red: 1.0
            green:
              green: 1.0
            blue:
              blue: 1.0
            """.trimIndent(),
            RemapChannelsConfig::class.java
        )
        assertEquals(mapOf("red" to 1.0), config.signals["sig"]!!.from)
        assertEquals("red * 2.0", config.signals["sig"]!!.expression)
    }

    @Test
    fun `DebayerConfig default interpolation is RCD`() {
        assertEquals(DebayerInterpolation.RCD, DebayerConfig().interpolation)
    }

    @Test
    fun `DebayerConfig without interpolation key deserializes to RCD`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            "enabled: true\nbayerPattern: RGGB",
            DebayerConfig::class.java
        )
        assertEquals(DebayerInterpolation.RCD, config.interpolation)
    }

    @Test
    fun `DebayerConfig with explicit AMaZE deserializes to AMaZE`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            "enabled: true\nbayerPattern: RGGB\ninterpolation: AMaZE",
            DebayerConfig::class.java
        )
        assertEquals(DebayerInterpolation.AMaZE, config.interpolation)
    }

    @Test
    fun `DebayerInterpolation RCD deserializes from YAML`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            "enabled: true\nbayerPattern: RGGB\ninterpolation: RCD",
            DebayerConfig::class.java
        )
        assertEquals(DebayerInterpolation.RCD, config.interpolation)
    }

    @Test
    fun `ProcessConfig deserializes description and version from YAML`() {
        val yaml = Yaml()
        val config = yaml.loadAs(
            "description: \"My workflow\"\nversion: 2.10.0",
            ProcessConfig::class.java
        )
        assertEquals("My workflow", config.description)
        assertEquals("2.10.0", config.version)
    }

    @Test
    fun `ProcessConfig description and version default to null`() {
        val config = ProcessConfig()
        assertNull(config.description)
        assertNull(config.version)
    }

    @Test
    fun `AlignConfig reference options deserialize from YAML`() {
        val config = Yaml().loadAs(
            """
            reference: Best
            referenceFile: light_0005
            """.trimIndent(),
            AlignConfig::class.java
        )
        assertEquals(AlignReference.Best, config.reference)
        assertEquals("light_0005", config.referenceFile)
        assertEquals(AlignReference.First, AlignConfig().reference)
        assertNull(AlignConfig().referenceFile)
    }

    @Test
    fun `FrameRejectConfig deserializes from YAML`() {
        val config = Yaml().loadAs(
            """
            reject:
              enabled: false
              maxFwhmRatio: 1.5
              minRoundnessRatio: 0.7
              minStarCountRatio: 0.3
              minSnrRatio: 0.2
            """.trimIndent(),
            AlignConfig::class.java
        )
        assertEquals(FrameRejectConfig(enabled = false, maxFwhmRatio = 1.5, minRoundnessRatio = 0.7, minStarCountRatio = 0.3, minSnrRatio = 0.2), config.reject)
    }
}
