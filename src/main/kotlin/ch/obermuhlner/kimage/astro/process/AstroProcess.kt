package ch.obermuhlner.kimage.astro.process

import ch.obermuhlner.kimage.astro.align.*
import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom
import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.*
import ch.obermuhlner.kimage.astro.annotate.AnnotateZoom.ColorTheme.Green
import ch.obermuhlner.kimage.astro.annotate.DeepSkyObjects
import ch.obermuhlner.kimage.astro.annotate.WCSConverter
import ch.obermuhlner.kimage.astro.annotate.WCSParser
import ch.obermuhlner.kimage.astro.background.*
import ch.obermuhlner.kimage.astro.background.removePolynomialBackground
import ch.obermuhlner.kimage.astro.color.CatalogColorSettings
import ch.obermuhlner.kimage.astro.color.ColorStarCatalog
import ch.obermuhlner.kimage.astro.color.StarColorSettings
import ch.obermuhlner.kimage.astro.color.calibrateCatalogColors
import ch.obermuhlner.kimage.astro.color.calibrateStarColors
import ch.obermuhlner.kimage.astro.color.adjustSaturation
import ch.obermuhlner.kimage.astro.color.removeGreenNoise
import ch.obermuhlner.kimage.astro.color.StretchLook
import ch.obermuhlner.kimage.astro.color.levels
import ch.obermuhlner.kimage.astro.color.stretchToTarget
import ch.obermuhlner.kimage.astro.color.*
import ch.obermuhlner.kimage.astro.cosmetic.CosmeticCorrectionConfig
import ch.obermuhlner.kimage.astro.cosmetic.CosmeticCorrectionMode
import ch.obermuhlner.kimage.astro.cosmetic.cosmeticCorrect
import ch.obermuhlner.kimage.astro.platesolve.AstapPlateSolver
import ch.obermuhlner.kimage.astro.platesolve.PlateSolver
import ch.obermuhlner.kimage.astro.platesolve.VizieRColorStarCatalog
import ch.obermuhlner.kimage.astro.starremoval.CommandRunner
import ch.obermuhlner.kimage.astro.starremoval.ProcessCommandRunner
import ch.obermuhlner.kimage.astro.starremoval.StarNetStarRemover
import ch.obermuhlner.kimage.astro.annotate.PixelTransform
import ch.obermuhlner.kimage.astro.quality.FrameQuality
import ch.obermuhlner.kimage.astro.quality.FrameWeighting
import ch.obermuhlner.kimage.astro.quality.frameWeights
import ch.obermuhlner.kimage.astro.quality.analyzeFrameQuality
import ch.obermuhlner.kimage.astro.quality.selectBestFrame
import ch.obermuhlner.kimage.astro.quality.rejectFrames
import ch.obermuhlner.kimage.astro.quality.FrameReviewEntry
import ch.obermuhlner.kimage.astro.quality.formatFrameRanking
import ch.obermuhlner.kimage.astro.quality.markRejectedPreviews
import ch.obermuhlner.kimage.astro.quality.previewExists
import ch.obermuhlner.kimage.astro.quality.RejectionCriteria
import ch.obermuhlner.kimage.astro.annotate.transformPixels
import ch.obermuhlner.kimage.core.image.*
import ch.obermuhlner.kimage.core.image.awt.graphics
import ch.obermuhlner.kimage.core.image.bayer.BayerPattern
import ch.obermuhlner.kimage.core.image.bayer.DebayerInterpolation
import ch.obermuhlner.kimage.core.image.bayer.debayer
import ch.obermuhlner.kimage.core.image.bayer.findBayerBadPixels
import ch.obermuhlner.kimage.core.image.crop.crop
import ch.obermuhlner.kimage.core.image.filter.*
import ch.obermuhlner.kimage.core.image.hdr.highDynamicRange
import ch.obermuhlner.kimage.core.image.histogram.histogramImage
import ch.obermuhlner.kimage.core.image.io.ImageReader
import ch.obermuhlner.kimage.core.image.io.ImageWriter
import ch.obermuhlner.kimage.core.image.io.deleteTemporaryFiles
import ch.obermuhlner.kimage.core.image.io.writeAtomically
import ch.obermuhlner.kimage.core.image.io.writeImageAtomically
import ch.obermuhlner.kimage.core.image.io.imageExtension
import ch.obermuhlner.kimage.core.image.io.imageNameWithoutExtension
import ch.obermuhlner.kimage.core.image.lrgb.replaceBrightness
import ch.obermuhlner.kimage.core.image.noise.*
import ch.obermuhlner.kimage.core.image.remap.SignalSpec
import ch.obermuhlner.kimage.core.image.remap.SignalTransform
import ch.obermuhlner.kimage.core.image.remap.remapChannels
import ch.obermuhlner.kimage.core.image.stack.*
import ch.obermuhlner.kimage.core.image.scaling.scaleBy
import ch.obermuhlner.kimage.core.image.transform.rotateLeft
import ch.obermuhlner.kimage.core.image.transform.rotateRight
import ch.obermuhlner.kimage.core.image.values.applyEach
import ch.obermuhlner.kimage.core.image.values.onEach
import ch.obermuhlner.kimage.core.image.values.values
import ch.obermuhlner.kimage.core.image.whitebalance.applyWhitebalanceCustom
import ch.obermuhlner.kimage.core.image.whitebalance.applyWhitebalanceGlobal
import ch.obermuhlner.kimage.core.image.whitebalance.applyWhitebalanceLocal
import ch.obermuhlner.kimage.core.math.*
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import ch.obermuhlner.kimage.core.matrix.values.values
import ch.obermuhlner.kimage.util.Log
import ch.obermuhlner.kimage.util.elapsed
import ch.obermuhlner.kimage.util.frameBytes
import ch.obermuhlner.kimage.util.frameThreadLimit
import ch.obermuhlner.kimage.util.parallelMapOrdered
import ch.obermuhlner.kimage.util.ThreadLimitReason
import org.yaml.snakeyaml.Yaml
import java.io.File
import java.nio.file.Paths
import java.util.*
import kotlin.math.*
import ch.obermuhlner.kimage.core.image.stack.StackConfig as CoreStackConfig

/** Safety margin of the heap not available for frames in flight. */
private const val MEMORY_MARGIN_BYTES = 256L * 1024 * 1024

/** Copies of a frame in memory while its star quality is analyzed (measured, see requirements.md). */
private const val COPIES_ANALYZE = 16
private const val COPIES_CALIBRATE = 6
private const val COPIES_NORMALIZE = 4
private const val COPIES_ALIGN = 24

/** Channels of a frame while it is processed: a single channel mosaic that is debayered becomes a colour image with three channels. */
internal fun channelsInFlight(readChannels: Int, debayerEnabled: Boolean): Int =
    if (debayerEnabled && readChannels == 1) 3 else readChannels

/** Result of calibrating one light frame: the calibrated [file] and whether it was (re)created in this run. */
private data class CalibratedFrame(val file: File, val wasProcessed: Boolean)
private data class NormalizedFrame(val file: File, val wasProcessed: Boolean)

/**
 * Result of aligning one frame, computed by a worker and merged in frame order by the calling thread.
 *
 * @param outputFile the aligned file to stack, or null if the frame is not stacked
 * @param reportRow the row for the alignment report, or null if the frame was already aligned in an earlier run
 * @param failed the frame could not be aligned (or was skipped because of an earlier failure)
 * @param aligned the frame was aligned and written in this run
 */
private data class AlignFrameResult(val outputFile: File?, val reportRow: AlignReportRow?, val failed: Boolean, val aligned: Boolean)

data class ProcessConfig(
    var description: String? = null,
    /** The version of kimage-astro-process this configuration was written for, see [checkConfigVersion]. */
    var version: String? = null,
    var quick: Boolean = false,
    var quickCount: Int = 3,
    var target: TargetConfig = TargetConfig(),
    var format: FormatConfig = FormatConfig(),
    var calibrate: CalibrateConfig = CalibrateConfig(),
    var normalizeBackground: NormalizeBackgroundConfig = NormalizeBackgroundConfig(),
    var platesolve: PlatesolveConfig = PlatesolveConfig(),
    var align: AlignConfig = AlignConfig(),
    var stack: StackConfig = StackConfig(),
    var enhance: EnhanceConfig = EnhanceConfig(),
    var annotate: AnnotateConfig = AnnotateConfig(),
    var output: OutputFormatConfig = OutputFormatConfig(),
    var sources: MutableList<SourceConfig>? = null,
    var performance: PerformanceConfig = PerformanceConfig(),
)

data class PerformanceConfig(
    /** Number of frames processed at the same time: 0 = automatic from cores and memory, 1 = one frame at a time. */
    var threads: Int = 0,
)

data class TargetConfig(
    var name: String? = null,
    var ra: Double? = null,
    var dec: Double? = null,
    var angle: Double? = null,
    var fov: Double? = null,
)

data class PlatesolveConfig(
    var enabled: Boolean = false,
    var platesolveType: PlatesolveType = PlatesolveType.Astap,
    var executable: String? = null,
)

enum class PlatesolveType {
    Astap,
    Internal,
    Custom
}

data class AnnotateConfig(
    var enabled: Boolean = false,
    var decorate: DecorationConfig = DecorationConfig(),
    var draw: DrawConfig = DrawConfig(),
    var annotatedOutputDirectory: String = "astro-process/annotated",
)

data class DecorationConfig(
    var enabled: Boolean = false,
    var title: String = "",
    var subtitle: String = "",
    var text: String = "",
    var colorTheme: ColorTheme = Green,
    var platesolveMarkers: PlatesolveMarkersConfig = PlatesolveMarkersConfig(),
    var grid: Boolean = false,
    var coordinates: CoordinatesConfig = CoordinatesConfig(),
    var markerStyle: MarkerStyle = MarkerStyle.Rectangle,
    var markerLabelStyle: MarkerLabelStyle = MarkerLabelStyle.Index,
    var markers: MutableList<MarkerConfig> = mutableListOf()
)

data class CoordinatesConfig(
    var grid: Boolean = false,
    var spacing: Double = 0.0,
    var ticks: Boolean = false,
    var labels: Boolean = false,
    var scaleBar: Boolean = false,
    var scaleBarLength: Double = 0.0,
    var scaleBarPosition: AnnotateZoom.ScaleBarPosition = AnnotateZoom.ScaleBarPosition.BottomLeft,
)

data class PlatesolveMarkersConfig(
    var enabled: Boolean = true,
    var magnitude: Double = Double.MAX_VALUE,
    var minObjectSize: Int = 50,
    var whiteList: List<String>? = null,
    var blackList: List<String>? = null,
)

data class MarkerConfig(
    var name: String = "",
    var x: Int = 0,
    var y: Int = 0,
    var size: Int = 100,
    var info1: String = "",
    var info2: String = "",
)

data class DrawConfig(
    var enabled: Boolean = false,
    var margin: MarginConfig = MarginConfig(),
    var steps: MutableList<DrawStepConfig> = mutableListOf(),
)

data class DrawStepConfig(
    var color: DrawStepColorConfig? = null,
    var stroke: DrawStepStrokeConfig? = null,
    var fontSize: DrawStepFontSizeConfig? = null,
    var line: DrawStepLineConfig? = null,
    var rectangle: DrawStepRectangleConfig? = null,
    var text: DrawStepTextConfig? = null,
) {
    val type: DrawStepType
        get() = when {
            color != null -> DrawStepType.Color
            stroke != null -> DrawStepType.Stroke
            fontSize != null -> DrawStepType.FontSize
            line != null -> DrawStepType.Line
            rectangle != null -> DrawStepType.Rectangle
            text != null -> DrawStepType.Text
            else -> throw IllegalArgumentException("No annotate step configuration found")
        }
}

enum class DrawStepType {
    Color,
    Stroke,
    FontSize,
    Line,
    Rectangle,
    Text,
}

data class DrawStepColorConfig(
    var color: String = "ffffff",
)

data class DrawStepStrokeConfig(
    var width: Float = 1.0f,
)

data class DrawStepFontSizeConfig(
    var size: Float = 1.0f,
)

data class DrawStepLineConfig(
    var x1: Int = 0,
    var y1: Int = 0,
    var x2: Int = 0,
    var y2: Int = 0,
)

data class DrawStepRectangleConfig(
    var x: Int = 0,
    var y: Int = 0,
    var width: Int = 0,
    var height: Int = 0,
)

data class DrawStepTextConfig(
    var x: Int = 0,
    var y: Int = 0,
    var text: String = ""
)

data class MarginConfig(
    var top: Int = 0,
    var left: Int = 0,
    var bottom: Int = 0,
    var right: Int = 0,
)
data class FormatConfig(
    var inputImageExtension: String = "fit",
    var inputDirectory: String = ".",
    var filenameTokens: FilenameTokensConfig = FilenameTokensConfig(),
    var debayer: DebayerConfig = DebayerConfig(),
    var outputImageExtension: String = "tif",
    var minExposureSeconds: Double? = null,
    var maxExposureSeconds: Double? = null,
    /** Observation date (`yyyy-MM-dd`) for the `{date}` token if neither the FITS header nor the file name has one. */
    var date: String? = null,
    /** Pattern of the observation date in the input file names, such as `yyyyMMdd-HHmmss`; tried before the built-in patterns. */
    var dateFilenamePattern: String? = null,
)

data class FilenameTokensConfig(
    var enabled: Boolean = false,
    var separator: String = "_",
    var names: MutableList<String> = mutableListOf()
)

data class DebayerConfig(
    var enabled: Boolean = true,
    var cleanupBadPixels: Boolean = true,
    var bayerPattern: BayerPattern = BayerPattern.RGGB,
    var interpolation: DebayerInterpolation = DebayerInterpolation.RCD,
    var badPixelMinSigma: Double = 0.001,
    var badPixelGradientThresholdFactor: Double = 10.0,
    var badPixelSteepCountThresholdFactor: Double = 0.75,
)

data class CalibrateConfig(
    var enabled: Boolean = true,
    var inputImageExtension: String = "fit",
    var debayer: DebayerConfig = DebayerConfig(enabled = false),
    var biasDirectory: String = "bias",
    var flatDirectory: String = "flat",
    var darkflatDirectory: String = "darkflat",
    var darkDirectory: String = "dark",
    var searchParentDirectories: Boolean = true,
    var darkskip: Boolean = false,
    var darkScalingFactor: Double = 1.0,
    var pedestal: Double = 0.01,
    /** Constant offset of the camera (0..1), used if there are no bias frames. */
    var blackLevel: Double? = null,
    var vignette: VignetteConfig = VignetteConfig(),
    var calibratedOutputDirectory: String = "astro-process/calibrated",
    var autoStretchPreview: AutoStretchPreviewConfig = AutoStretchPreviewConfig(),
)

/** Radial vignette that is corrected if there is no flat, see [RadialVignette]. The `vignette` command measures the values. */
data class VignetteConfig(
    var enabled: Boolean = false,
    var centerX: Double = 0.5,
    var centerY: Double = 0.5,
    var quadratic: Double = 0.0,
    var quartic: Double = 0.0,
) {
    fun toRadialVignette() = RadialVignette(centerX, centerY, quadratic, quartic)
}

data class NormalizeBackgroundConfig(
    var enabled: Boolean = true,
    var normalize: BackgroundNormalizeConfig = BackgroundNormalizeConfig(),
    var neutralize: BackgroundNeutralizeConfig = BackgroundNeutralizeConfig(),
    var outputDirectory: String = "astro-process/normalized",
)

data class BackgroundNormalizeConfig(
    var enabled: Boolean = true,
    var offset: Double = 0.01,
)

data class BackgroundNeutralizeConfig(
    var enabled: Boolean = false,
    var offset: Double = 0.01,
)

enum class AlignReference {
    First,
    Best,
}

/**
 * Rejects frames with much worse star quality than the median of all frames, see [rejectFrames].
 */
data class FrameRejectConfig(
    var enabled: Boolean = true,
    var maxFwhmRatio: Double = 1.8,
    var minRoundnessRatio: Double = 0.8,
    var minStarCountRatio: Double = 0.5,
    var minSnrRatio: Double = 0.5,
) {
    fun criteria() = RejectionCriteria(maxFwhmRatio, minRoundnessRatio, minStarCountRatio, minSnrRatio = minSnrRatio)
}

data class AlignConfig(
    var reference: AlignReference = AlignReference.First,
    var referenceFile: String? = null,
    var reject: FrameRejectConfig = FrameRejectConfig(),
    var starThreshold: Double = 0.2,
    var maxStars: Int = 100,
    var positionTolerance: Double = 2.0,
    var resampling: Resampling = Resampling.Lanczos3,
    /** Detections of stars closer than this many pixels are one star (a saturated star is detected several times). */
    var starSeparation: Double = 10.0,
    /** The scale of a transformation may differ at most this much from 1.0 (the same telescope has the same scale in all frames). */
    var maxScaleDeviation: Double = 0.01,
    /** Frames where less than this fraction of the stars in the overlap match the reference stars are not stacked. */
    var minMatchFraction: Double = 0.3,
    var alignedOutputDirectory: String = "astro-process/aligned",
    var autoStretchPreview: AutoStretchPreviewConfig = AutoStretchPreviewConfig(),
)

data class AutoStretchPreviewConfig(
    var enabled: Boolean = false,
    var shadowClipping: Double = 2.8,
    var targetBackground: Double = 0.1,
    var perChannel: Boolean = false,
)

data class StackConfig(
    var stackedOutputDirectory: String = "astro-process/stacked",
    var algorithm: StackAlgorithm = StackAlgorithm.Median,
    var weighting: FrameWeighting = FrameWeighting.None,
    var perFrame: Boolean = false,
    var kappa: Double = 2.0,
    var iterations: Int = 10,
    var precision: StackPrecision = StackPrecision.Float,
    var tempDir: String? = null,
    var maxDiskSpaceBytes: String = "max",
    var drizzle: DrizzleConfig = DrizzleConfig(),
    var autoCrop: AutoCropConfig = AutoCropConfig(),
    var autoStretchPreview: AutoStretchPreviewConfig = AutoStretchPreviewConfig(),
)

data class AutoCropConfig(
    var enabled: Boolean = false,
    var minCoverage: Double = 1.0,
)

data class EnhanceConfig(
    var measure: RectangleConfig = RectangleConfig(),
    var regionOfInterest: RectangleConfig = RectangleConfig(),
    var steps: MutableList<EnhanceStepConfig> = mutableListOf(),
    var branches: MutableList<BranchConfig>? = null,
    var input: String? = null,
    var histogram: HistogramConfig = HistogramConfig(),
    var enhancedOutputDirectory: String = "astro-process/enhanced",
)

data class EnhanceStepConfig(
    var enabled: Boolean = true,
    var debayer: DebayerConfig? = null,
    var crop: RectangleConfig? = null,
    var rotate: RotateConfig? = null,
    var scale: ScaleConfig? = null,
    var reduceNoise: ReduceNoiseConfig? = null,
    var tgvDenoise: TGVDenoiseConfig? = null,
    var whitebalance: WhitebalanceConfig? = null,
    var removeBackground: RemoveBackgroundConfig? = null,
    var autoStretch: AutoStretchConfig? = null,
    var sigmoid: SigmoidConfig? = null,
    var arcsinh: AsinhConfig? = null,
    var generalizedHyperbolicStretch: GHSConfig? = null,
    var highlightProtection: HighlightProtectionConfig? = null,
    var linearPercentile: LinearPercentileConfig? = null,
    var blur: BlurConfig? = null,
    var sharpen: SharpenConfig? = null,
    var unsharpMask: UnsharpMaskConfig? = null,
    var highDynamicRange: HighDynamicRangeConfig? = null,
    var cosmeticCorrection: CosmeticCorrectionConfig? = null,
    var deconvolve: DeconvolutionConfig? = null,
    var extractStars: ExtractStarsConfig? = null,
    var removeStars: RemoveStarsConfig? = null,
    var decompose: DecomposeConfig? = null,
    var compositeChannels: CompositeChannelsConfig? = null,
    var mergeWith: MergeWithConfig? = null,
    var stackSources: StackSourcesConfig? = null,
    var maskedProcess: MaskedProcessConfig? = null,
    var quantize: QuantizeConfig? = null,
    var edge: EdgeConfig? = null,
    var remapChannels: RemapChannelsConfig? = null,
    var removeGreenNoise: RemoveGreenNoiseConfig? = null,
    var saturation: SaturationConfig? = null,
    var targetStretch: TargetStretchConfig? = null,
    var addToHighDynamicRange: Boolean = false,
) {
    val type: EnhanceStepType
        get() = when {
            debayer != null -> EnhanceStepType.Debayer
            crop != null -> EnhanceStepType.Crop
            rotate != null -> EnhanceStepType.Rotate
            scale != null -> EnhanceStepType.Scale
            reduceNoise != null -> EnhanceStepType.ReduceNoise
            tgvDenoise != null -> EnhanceStepType.TGVDenoise
            whitebalance != null -> EnhanceStepType.Whitebalance
            removeBackground != null -> EnhanceStepType.RemoveBackground
            autoStretch != null -> EnhanceStepType.AutoStretch
            sigmoid != null -> EnhanceStepType.Sigmoid
            arcsinh != null -> EnhanceStepType.ArcSinh
            generalizedHyperbolicStretch != null -> EnhanceStepType.GHS
            linearPercentile != null -> EnhanceStepType.LinearPercentile
            blur != null -> EnhanceStepType.Blur
            sharpen != null -> EnhanceStepType.Sharpen
            unsharpMask != null -> EnhanceStepType.UnsharpMask
            highDynamicRange != null -> EnhanceStepType.HighDynamicRange
            cosmeticCorrection != null -> EnhanceStepType.CosmeticCorrection
            deconvolve != null -> EnhanceStepType.Deconvolve
            extractStars != null -> EnhanceStepType.ExtractStars
            removeStars != null -> EnhanceStepType.RemoveStars
            decompose != null -> EnhanceStepType.Decompose
            compositeChannels != null -> EnhanceStepType.CompositeChannels
            mergeWith != null -> EnhanceStepType.MergeWith
            stackSources != null -> EnhanceStepType.StackSources
            maskedProcess != null -> EnhanceStepType.MaskedProcess
            quantize != null -> EnhanceStepType.Quantize
            edge != null -> EnhanceStepType.Edge
            remapChannels != null -> EnhanceStepType.RemapChannels
            removeGreenNoise != null -> EnhanceStepType.RemoveGreenNoise
            saturation != null -> EnhanceStepType.Saturation
            targetStretch != null -> EnhanceStepType.TargetStretch
            else -> throw IllegalArgumentException("No enhancement step configuration found")
        }
}

enum class EnhanceStepType {
    Debayer,
    Crop,
    Rotate,
    Scale,
    Whitebalance,
    RemoveBackground,
    AutoStretch,
    LinearPercentile,
    Sigmoid,
    ArcSinh,
    GHS,
    Blur,
    Sharpen,
    UnsharpMask,
    ReduceNoise,
    TGVDenoise,
    HighDynamicRange,
    CosmeticCorrection,
    Deconvolve,
    ExtractStars,
    RemoveStars,
    Decompose,
    CompositeChannels,
    MergeWith,
    StackSources,
    MaskedProcess,
    Quantize,
    Edge,
    RemapChannels,
    RemoveGreenNoise,
    Saturation,
    TargetStretch,
}

data class RemoveGreenNoiseConfig(
    var amount: Double = 1.0,
)

data class SaturationConfig(
    var factor: Double = 1.0,
)

/** Stretches to a target background and highlight level, see [stretchToTarget]. Unset values come from [look]. */
data class TargetStretchConfig(
    var look: StretchLook = StretchLook.Natural,
    var targetBackground: Double? = null,
    var targetHighlight: Double? = null,
    var shadowClipping: Double = 2.8,
    var highlightPercentile: Double = 0.999,
)

data class HighDynamicRangeConfig(
    var saturationBlurRadius: Int = 3,
    var contrastWeight: Double = 0.2,
    var saturationWeight: Double = 0.1,
    var exposureWeight: Double = 1.0,
    /** If set, the midpoint of the sigmoids is calculated so that the sky of the result ends up at this brightness. */
    var skyTarget: Double? = null,
    /** If set together with [skyTarget], the autoStretch is calculated so that the object of the first (darkest) exposure has this brightness. */
    var darkObjectTarget: Double? = null,
    /** If set together with [finalObject], the combined result is spread so that its sky ends up at this brightness. */
    var finalSky: Double? = null,
    /** If set together with [finalSky], the combined result is spread so that its object ends up at this brightness. */
    var finalObject: Double? = null,
    /** Darkens (above 1) or brightens (below 1) the mid-tones between [finalSky] and [finalObject]. */
    var finalGamma: Double = 1.0,
    /**
     * If set, the highlights are rolled off smoothly towards white instead of clipping. The roll-off starts below
     * [finalObject] by this fraction of the range between [finalSky] and [finalObject] (0 = starts at [finalObject]).
     */
    var finalShoulder: Double? = null,
)

data class SharpenConfig(
    var strength: Double = 0.5,
)

data class RotateConfig(
    var angle: Double = 0.0,
)

data class ScaleConfig(
    var factor: Double = 1.0,
    var scaling: ch.obermuhlner.kimage.core.matrix.scaling.Scaling = ch.obermuhlner.kimage.core.matrix.scaling.Scaling.Bicubic,
)

data class RectangleConfig(
    var enabled: Boolean = false,
    var x: Int = 0,
    var y: Int = 0,
    var width: Int = 0,
    var height: Int = 0,
)

enum class Thresholding {
    Hard,
    Soft,
    Sigmoid,
    SigmoidLike
}

enum class NoiseReductionAlgorithm {
    MultiScaleMedianOverAllChannels,
    MultiScaleMedianOverGrayChannel,
}

data class ReduceNoiseConfig(
    var algorithm: NoiseReductionAlgorithm = NoiseReductionAlgorithm.MultiScaleMedianOverAllChannels,
    var thresholding: Thresholding = Thresholding.Soft,
    var thresholds: MutableList<Double> = mutableListOf(0.0001)
)

data class TGVDenoiseConfig(
    var lambda: Double = 100.0,
    var alpha0: Double = 1.0,
    var alpha1: Double = 2.0,
    var iterations: Int = 100,
)

data class CosmeticCorrectionConfig(
    var enabled: Boolean = true,
    var mode: CosmeticCorrectionMode = CosmeticCorrectionMode.Both,
    var sigmaThreshold: Double = 5.0,
    var checkRadius: Int = 2,
    var fixRadius: Int = 1,
    var minNetNoise: Double = 0.01
)

data class DeconvolutionConfig(
    var algorithm: DeconvolutionAlgorithm = DeconvolutionAlgorithm.RichardsonLucy,
    var psfSigma: Double = 1.5,
    var iterations: Int = 20,
    var noiseLevel: Double = 0.01,
)

enum class DeconvolutionAlgorithm {
    RichardsonLucy,
    Wiener
}

enum class BackgroundMethod { Interpolate, Polynomial }

data class RemoveBackgroundConfig(
    var method: BackgroundMethod = BackgroundMethod.Interpolate,
    var degree: Int = 2,
    var sampleGrid: Int = 16,
    var kappa: Double = 2.0,
    var fixPoints: FixPointsConfig = FixPointsConfig(),
    var medianRadius: Int = 50,
    var power: Double = 1.5,
    var offset: Double = 0.01,
)

data class FixPointsConfig(
    var type: FixPointType = FixPointType.FourCorners,
    var borderDistance: Int = 100,
    var gridSize: Int = 2,
    var customPoints: MutableList<PointXYConfig> = mutableListOf()
)

data class PointXYConfig(
    var x: Int = 0,
    var y: Int = 0,
)

enum class FixPointType {
    Grid,
    FourCorners,
    EightCorners,
    Custom
}

data class WhitebalanceConfig(
    var enabled: Boolean = true,
    var type: WhitebalanceType = WhitebalanceType.Global,
    var fixPoints: FixPointsConfig = FixPointsConfig(),
    var localMedianRadius: Int = 50,
    var valueRangeMin: Double = 0.0,
    var valueRangeMax: Double = 0.9,
    var customRed: Double = 1.0,
    var customGreen: Double = 1.0,
    var customBlue: Double = 1.0,
    /** Only for type Stars, see [StarColorSettings]. */
    var minStars: Int = 20,
    var starSigma: Double = 10.0,
    var starApertureRadius: Int = 3,
    /** Only for type Catalog, see [CatalogColorSettings]. Also uses minStars, starSigma, starApertureRadius and valueRangeMax. */
    var catalogMinMagnitude: Double = 8.0,
    var catalogMaxMagnitude: Double = 17.0,
    var catalogMatchRadius: Double = 3.0,
    var catalogClippingSigma: Double = 2.5,
)

enum class WhitebalanceType {
    Global,
    Local,
    Custom,
    Stars,
    Catalog
}

data class AutoStretchConfig(
    var shadowClipping: Double = 2.8,
    var targetBackground: Double = 0.1,
    var perChannel: Boolean = false,
)

data class SigmoidConfig(
    var midpoint: Double = 0.5,
    var strength: Double = 1.0,
)

data class AsinhConfig(
    var beta: Double = 5.0,
)

data class HighlightProtectionConfig(
    var threshold: Double = 0.5,
)

data class GHSConfig(
    // a field, because the YAML parser derives the key `d` from the accessors getD/setD
    @JvmField var D: Double = 5.0,
    var b: Double = 5.0,
    var SP: Double = 0.1,
    var LP: Double = 0.0,
    var HP: Double = 1.0,
) {
    /** The same as [D], the only spelling that was accepted before version 5.4.1. */
    var d: Double
        get() = D
        set(value) { D = value }
}

data class LinearPercentileConfig(
    var minPercentile: Double = 0.0001,
    var maxPercentile: Double = 0.9999,
)

data class BlurConfig(
    var strength: Double = 0.1,
)

data class QuantizeConfig(
    var levels: Int = 16,
) {
    init {
        require(levels >= 2) { "levels must be >= 2, got $levels" }
    }
}

enum class EdgeAlgorithm {
    Sobel, Sobel3, Sobel5, Laplacian, EdgeStrong, EdgeCross, EdgeDiagonal, EdgeEnhancement
}

data class EdgeConfig(
    var algorithm: EdgeAlgorithm = EdgeAlgorithm.Sobel,
    var strength: Double = 1.0,
)

data class SignalTransformConfig(
    var type: String = "",
    var gamma: Double = 1.0,
    var scale: Double = 1.0,
    var offset: Double = 0.0,
    var midpoint: Double = 0.5,
    var strength: Double = 5.0,
)

data class SignalConfig(
    var from: Map<String, Double> = emptyMap(),
    var transform: SignalTransformConfig? = null,
    var expression: String? = null,
)

data class RemapChannelsConfig(
    var signals: Map<String, SignalConfig> = emptyMap(),
    var red: Map<String, Double> = mapOf("red" to 1.0),
    var green: Map<String, Double> = mapOf("green" to 1.0),
    var blue: Map<String, Double> = mapOf("blue" to 1.0),
)

data class UnsharpMaskConfig(
    var radius: Int = 1,
    var strength: Double = 1.0,
)

data class HistogramConfig(
    var enabled: Boolean = true,
    var histogramWidth: Int = 1000,
    var histogramHeight: Int = 400,
    var printPercentiles: Boolean = false,
)

data class OutputFormatConfig(
    var outputName: String = "{${InfoTokens.firstInput.name}}_{${InfoTokens.calibration.name}}_{${InfoTokens.stackedCount.name}}x",
    var outputImageExtensions: MutableList<String> = mutableListOf("tif", "jpg", "png"),
    var outputDirectory: String = "astro-process/output",
    /** The branches (`{branchName}`) to copy to the gallery, replaces `gallery.branches` of the global config; empty to use that. */
    var galleryBranches: List<String> = emptyList(),
)

enum class InfoTokens {
    parentDir,
    firstInput,
    inputCount,
    stackedCount,
    calibration,
    branchName,
    frameIndex,
    /** Observation date (`yyyy-MM-dd`) of the first input frame. */
    date,
    /** Date (`yyyy-MM-dd`) of the processing run. */
    processDate,
}

data class BranchConfig(
    var name: String = "",
    var steps: MutableList<EnhanceStepConfig> = mutableListOf(),
    var outputName: String? = null,
    var branches: MutableList<BranchConfig>? = null,
)

data class SourceConfig(
    var name: String = "",
    var format: FormatConfig = FormatConfig(),
    var calibrate: CalibrateConfig = CalibrateConfig(),
    var align: AlignConfig = AlignConfig(),
    var stack: StackConfig = StackConfig(),
)

enum class StarImageAlgorithm {
    Copy,
    Subtract,
    SoftMaskedMultiply,
    /** Separate stars and background with the external StarNet++ program (see `starnetExecutable`). */
    StarNet,
}

enum class MergeAlgorithm {
    LinearSoftBlend,
    AdditiveMerge,
    /** Do not merge: the step returns the processed background only, the stars are available via `starsOutputName`. */
    None,
}

data class ExtractStarsConfig(
    var factor: Double = 2.0,
    var softMaskBlurRadius: Int = 5,
    var inpaint: InpaintAlgorithm = InpaintAlgorithm.Erosion,
    var starImageAlgorithm: StarImageAlgorithm = StarImageAlgorithm.Subtract,
    var mergeAlgorithm: MergeAlgorithm = MergeAlgorithm.AdditiveMerge,
    var starsBranch: BranchConfig = BranchConfig(name = "stars"),
    var backgroundBranch: BranchConfig = BranchConfig(name = "background"),
    var starThreshold: Double = 0.1,
    var channel: Channel = Channel.Gray,
    // Star mask algorithm selection (default preserves original behaviour)
    var starMaskAlgorithm: StarMaskAlgorithm = StarMaskAlgorithm.FwhmEllipse,
    // WhiteTopHat: morphological disk radius
    var diskRadius: Int = 10,
    // GaussianBlurDiff: blur radius for background estimation
    var blurRadius: Int = 20,
    // DifferenceOfGaussians: small and large blur radii
    var dogRadius1: Int = 2,
    var dogRadius2: Int = 10,
    // Threshold applied to the pixel difference for image-based algorithms
    var maskThreshold: Double = 0.05,
    // AdaptiveLocalThreshold: local window radius and ratio multiplier
    var windowRadius: Int = 10,
    var kappa: Double = 1.5,
    // LuminancePercentile: percentile cutoff (0..1)
    var percentile: Double = 0.98,
    // RegionGrowing: fraction of (peak - background) used as growth stop threshold
    var growthFactor: Double = 0.5,
    // StarNet: path of the StarNet++ executable, null to find `starnet++` on the PATH
    var starnetExecutable: String? = null,
    // StarNet: tile stride passed to StarNet++
    var starnetStride: Int = 256,
    // StarNet: stretch a linear image so that its median becomes this value before StarNet++ sees it (undone on the result), null = no stretch
    var starnetStretch: Double? = null,
    // name under which the processed stars image is stored, to be merged into other branches with `mergeWith`
    var starsOutputName: String? = null,
)

data class RemoveStarsConfig(
    var factor: Double = 1.0,
    var inpaint: InpaintAlgorithm = InpaintAlgorithm.Erosion,
)

enum class DecomposeMode { LRGB, RGB, HSB }

data class DecomposeConfig(
    var mode: DecomposeMode = DecomposeMode.LRGB,
    var luminance: BranchConfig? = null,
    var color: BranchConfig? = null,
    var red: BranchConfig? = null,
    var green: BranchConfig? = null,
    var blue: BranchConfig? = null,
    var hue: BranchConfig? = null,
    var saturation: BranchConfig? = null,
    var brightness: BranchConfig? = null,
)

data class CompositeChannelsConfig(
    var red: String = "",
    var green: String = "",
    var blue: String = "",
)

enum class MergeMethod {
    Hdr,
    /** Screen blend `1-(1-a)(1-b)`, adds the image without clipping, for stars on a background. */
    Screen,
    /** Adds the image and clips at 1. */
    Add,
}

data class MergeWithConfig(
    var image: String = "",
    var method: MergeMethod = MergeMethod.Hdr,
)

data class StackSourcesConfig(
    var images: MutableList<String> = mutableListOf(),
    var algorithm: StackAlgorithm = StackAlgorithm.Median,
    var weights: MutableList<Double>? = null,
    var outputName: String? = null,
)

data class MaskedProcessConfig(
    var mask: MaskConfig = MaskConfig(),
    var insideMask: BranchConfig = BranchConfig(name = "inside"),
    var outsideMask: BranchConfig = BranchConfig(name = "outside"),
)

enum class MaskSource { Stars, Luminance, File, Platesolve }

data class MaskConfig(
    var source: MaskSource = MaskSource.Luminance,
    var threshold: Double = 0.3,
    var blur: Int = 10,
    var factor: Double = 2.0,
    var maskFile: String? = null,
    var objectName: String? = null,
)

/**
 * Calibration masters are debayered only if the light frames are debayered before calibration.
 * Mono data (`format.debayer.enabled: false`) never gets debayered masters.
 */
internal fun shouldDebayerCalibrationMasters(config: ProcessConfig): Boolean =
    config.format.debayer.enabled && config.calibrate.debayer.enabled

internal fun handleInitListCommand(registry: WorkflowRegistry, log: (String) -> Unit = ::println) {
    val workflows = registry.list()
    log("Available workflows:")
    for (entry in workflows) {
        log("  %-28s %s".format(entry.name, entry.description))
    }
    log("")
    log("Workflow templates directory: ${registry.workflowsDir}")
    log("")
    log("Usage: kimage-astro-process init <workflow-name> [--force]")
    log("  Creates kimage-astro-process.yaml from the chosen workflow.")
    log("  --force overwrites an existing kimage-astro-process.yaml.")
}

internal fun handleInitCommand(
    args: List<String>,
    configFile: File,
    registry: WorkflowRegistry,
    detection: SmartInitDetection? = null,
    log: (String) -> Unit = ::println
): Int {
    val force = "--force" in args
    val workflowName = args.filter { !it.startsWith("--") }.firstOrNull()

    // Without a workflow name `init` behaves like `init --list`: nothing is written.
    if (workflowName == null) {
        handleInitListCommand(registry, log)
        return 0
    }

    if (configFile.exists() && !force) {
        log("Config file already exists. Use --force to overwrite.")
        return 1
    }

    val templateText = try {
        registry.load(workflowName)
    } catch (e: WorkflowNotFoundException) {
        log(e.message ?: "Workflow not found. Use 'init --list' to see available workflows.")
        return 1
    }

    try {
        checkConfigVersion(templateText, registry.workflowsDir.resolve("$workflowName.yaml").toString())
    } catch (e: IncompatibleConfigException) {
        log(e.message!!)
        return 1
    }

    val effectiveDetection = detection ?: detectSmartInitConfig()
    printDetectionSummary(effectiveDetection)
    configFile.writeText(generateSmartConfigText(effectiveDetection, templateText))
    log("Created ${configFile.name}")
    if (effectiveDetection.dualBandLikely && !workflowName.contains("narrowband")) {
        log("Hint: the star colours of the first light frame look like a dual-band filter (Ha/OIII). If that is the case, use 'init osc-narrowband-ha-oiii --force' instead of '$workflowName'.")
    }
    return 0
}

private fun loadConfigOrExit(configFile: File): ProcessConfig =
    if (configFile.exists()) {
        try {
            loadProcessConfig(configFile)
        } catch (e: IncompatibleConfigException) {
            System.err.println(e.message)
            kotlin.system.exitProcess(1)
        }
    } else {
        Yaml().loadAs(WorkflowRegistry.loadFromClasspath("osc-broadband"), ProcessConfig::class.java)
    }

fun main(args: Array<String>) {
    val configFile = File("kimage-astro-process.yaml")
    val command = if (args.isNotEmpty()) args[0] else "process"

    when(command) {
        "process" -> {
            val options = try {
                parseProcessArgs(args.drop(1))
            } catch (e: IllegalArgumentException) {
                System.err.println(e.message)
                kotlin.system.exitProcess(2)
            }
            val config = loadConfigOrExit(configFile)
            val astroProcess = AstroProcess(config)
            if (options.fromStacked) {
                try {
                    astroProcess.processAstroFromStacked(options.stackedFile)
                } catch (e: IllegalStateException) {
                    System.err.println(e.message)
                    kotlin.system.exitProcess(1)
                }
            } else {
                try {
                    astroProcess.processAstro()
                } catch (e: IllegalStateException) {
                    System.err.println(e.message)
                    kotlin.system.exitProcess(1)
                }
            }
            copyResultsToGallery(config, options.gallery, astroProcess.writtenOutputs)
        }
        "config" -> {
            println(Yaml().dumpAsMap(loadConfigOrExit(configFile)))
        }
        "init" -> {
            val initArgs = args.drop(1)
            if ("--list" in initArgs) {
                handleInitListCommand(WorkflowRegistry())
                return
            }
            val exitCode = handleInitCommand(initArgs, configFile, WorkflowRegistry())
            if (exitCode != 0) kotlin.system.exitProcess(exitCode)
        }
        "stars" -> {
            AstroProcess(loadConfigOrExit(configFile)).imageAnalysis()
        }
        "version" -> {
            println("kimage-astro-process ${currentVersion()}")
        }
        "vignette" -> {
            if (args.size > 2) {
                System.err.println("Usage: vignette [<flat directory>]")
                kotlin.system.exitProcess(2)
            }
            try {
                println(AstroProcess(loadConfigOrExit(configFile)).measureVignette(args.getOrNull(1)))
            } catch (e: IllegalStateException) {
                System.err.println(e.message)
                kotlin.system.exitProcess(1)
            }
        }
        "archive" -> {
            val exitCode = runArchiveCommand(args.drop(1), configFile, File("."))
            if (exitCode != 0) kotlin.system.exitProcess(exitCode)
        }
        else -> {
            println("""
                Commands:
                - init
                - process
                - config
                - stars
                - vignette
                - archive
                - version
            """.trimIndent())
        }
    }
}

/**
 * Returns how the enhance [step] moves pixel positions from the input image to the output image,
 * so that a plate solve (WCS) can follow the image geometry.
 *
 * Returns [PixelTransform.IDENTITY] for steps that do not move pixels and `null` if the step changed the image size
 * in a way that is not known (the WCS can no longer be used).
 */
internal fun enhanceStepPixelTransform(step: EnhanceStepConfig, inputWidth: Int, inputHeight: Int, outputWidth: Int, outputHeight: Int): PixelTransform? {
    return when (step.type) {
        EnhanceStepType.Crop -> PixelTransform.translate(-step.crop!!.x.toDouble(), -step.crop!!.y.toDouble())
        EnhanceStepType.Rotate -> when (step.rotate!!.angle) {
            90.0, -270.0 -> PixelTransform.rotateRight(inputHeight)
            180.0, -180.0 -> PixelTransform.rotate180(inputWidth, inputHeight)
            -90.0, 270.0 -> PixelTransform.rotateLeft(inputWidth)
            else -> PixelTransform.rotateAroundCenter(step.rotate!!.angle, inputWidth, inputHeight)
        }
        EnhanceStepType.Scale -> PixelTransform.scale(
            outputWidth.toDouble() / inputWidth,
            outputHeight.toDouble() / inputHeight,
        )
        else -> if (inputWidth == outputWidth && inputHeight == outputHeight) PixelTransform.IDENTITY else null
    }
}

/** Returns the solved (RA, DEC) in degrees of a plate solve result, or `null` if it contains no position. */
/** Creates the catalog of the white balance type `Catalog`, replaceable for tests. */
internal var colorStarCatalogProvider: () -> ColorStarCatalog = { VizieRColorStarCatalog() }

internal fun solvedCenter(wcs: Map<String, String>): Pair<Double, Double>? {
    val ra = wcs["RA"]?.toDoubleOrNull()
    val dec = wcs["DEC"]?.toDoubleOrNull()
    if (ra != null && dec != null) return Pair(ra, dec)
    // ASTAP writes only the reference point (at the image center)
    val crval1 = wcs["CRVAL1"]?.toDoubleOrNull()
    val crval2 = wcs["CRVAL2"]?.toDoubleOrNull()
    return if (crval1 != null && crval2 != null) Pair(crval1, crval2) else null
}

/** Returns how drizzle moves pixel positions from the reference frame to the drizzled image. */
internal fun drizzlePixelTransform(config: DrizzleConfig): PixelTransform {
    val cropX = if (config.crop.enabled) config.crop.x.toDouble() else 0.0
    val cropY = if (config.crop.enabled) config.crop.y.toDouble() else 0.0
    val offset = (config.scale - 1.0) / 2.0
    return PixelTransform.translate(-cropX, -cropY)
        .then(PixelTransform.scale(config.scale, config.scale))
        .then(PixelTransform.translate(offset, offset))
}

class AstroProcess(val config: ProcessConfig) {
    var workingDirectory: File = File(".")

    /** The output and annotated files written by this run with their branch, for the gallery. */
    val writtenOutputs = WrittenOutputs()

    internal var plateSolverFactory: (PlatesolveConfig) -> PlateSolver = { platesolveConfig ->
        when (platesolveConfig.platesolveType) {
            PlatesolveType.Astap -> AstapPlateSolver(
                platesolveConfig.executable ?: "astap_cli",
                workingDirectory.resolve("astro-process"),
                config.target.fov,
            )
            PlatesolveType.Internal -> ch.obermuhlner.kimage.astro.platesolve.InternalPlateSolver(fov = config.target.fov)
            PlatesolveType.Custom -> throw UnsupportedOperationException("Custom plate solver not yet implemented")
        }
    }

    data class ImageAnalysis(val frames: List<Pair<File, FrameQuality>>, val best: File?, val rejected: Map<File, String>)

    private fun inputDirectory(): File = workingDirectory.resolve(config.format.inputDirectory)

    /** The light frames in `format.inputDirectory`, sorted by name. */
    private fun findInputFiles(): List<File> =
        inputDirectory().listFiles().orEmpty()
            .filter { it.isFile && it.imageExtension == config.format.inputImageExtension.lowercase() }
            .sorted()

    /** Analyzes the star quality of all input frames (the `stars` command). */
    fun imageAnalysis(): ImageAnalysis {
        val files = findInputFiles()
        val cfaPattern = if (config.format.debayer.enabled) config.format.debayer.bayerPattern else null
        val qualities = analyzeFrames(files, cfaPattern)
        val selection = selectFrames(files, qualities)

        Log.info("Frames sorted by score:")
        formatFrameRanking(files.zip(qualities).map { (file, quality) ->
            FrameReviewEntry(file.nameWithoutExtension, quality, selection.rejected[file])
        }).forEach { Log.info(it) }
        if (selection.rejected.isNotEmpty()) Log.info("Rejected frames: ${selection.rejected.size} of ${files.size}")
        selection.best?.let { Log.info("Best reference frame: ${it.name}") }
        return ImageAnalysis(files.zip(qualities), selection.best, selection.rejected)
    }

    /**
     * Measures the vignette of the flat frames in [flatDirectory] (default: `calibrate.flatDirectory`)
     * and returns the configuration to use it for sessions without flats (the `vignette` command).
     */
    fun measureVignette(flatDirectory: String? = null): String {
        requireCalibrateConfig()
        val directory = flatDirectory ?: config.calibrate.flatDirectory
        fun master(name: String, path: String): Image? = processCalibrationImages(
            name,
            workingDirectory,
            false,
            path,
            config.calibrate.searchParentDirectories,
            shouldDebayerCalibrationMasters(config),
            config.format.debayer.bayerPattern,
            config.calibrate.inputImageExtension,
            config.format.outputImageExtension,
            debayerImage = { debayerImageIfConfigured(it, config.format.debayer) },
        ).first

        val flat = checkNotNull(master("flat", directory)) { "No flat frames found in '$directory'" }
        val bias = master("bias", config.calibrate.biasDirectory)
        val darkflat = master("darkflat", config.calibrate.darkflatDirectory)
        val blackLevel = bias?.let { it[it.channels[0]].values().median() } ?: config.calibrate.blackLevel
        if (blackLevel == null) {
            Log.warn("No bias frames found and calibrate.blackLevel is not set: the vignette is measured too weak if the camera adds a constant offset")
        }

        val bayerMosaic = config.format.debayer.enabled && !config.calibrate.debayer.enabled
        val fit = fitRadialVignette(flat, darkflat ?: bias, blackLevel, bayerMosaic)
        Log.info("Deviation of the flat from the radial curve: %.2f%%".format(Locale.ROOT, fit.residual * 100))
        Log.info("Largest difference between the colors: %.2f%%".format(Locale.ROOT, fit.colorDifference * 100))
        if (fit.residual > 0.015) Log.warn("The flat is not radial, the correction will be poor: prefer the flat itself")
        if (fit.colorDifference > 0.02) Log.warn("The colors of the flat darken differently, the correction uses the same curve for all of them")

        fun number(value: Double) = "%.4f".format(Locale.ROOT, value)
        return listOfNotNull(
            "calibrate:",
            blackLevel?.let { "  blackLevel: ${number(it)}" },
            "  vignette:",
            "    enabled: true",
            "    centerX: ${number(fit.vignette.centerX)}",
            "    centerY: ${number(fit.vignette.centerY)}",
            "    quadratic: ${number(fit.vignette.quadratic)}",
            "    quartic: ${number(fit.vignette.quartic)}",
        ).joinToString("\n")
    }

    private fun requireCalibrateConfig() {
        val calibrate = config.calibrate
        calibrate.blackLevel?.let {
            require(it >= 0.0 && it < 1.0) { "calibrate.blackLevel must be at least 0 and less than 1, but is $it" }
        }
        val vignette = calibrate.vignette
        if (!vignette.enabled) return
        for ((name, value) in listOf("centerX" to vignette.centerX, "centerY" to vignette.centerY)) {
            require(value in 0.0..1.0) { "calibrate.vignette.$name must be between 0 and 1 (relative to the image size), but is $value" }
        }
        require(vignette.quadratic != 0.0 || vignette.quartic != 0.0) {
            "calibrate.vignette is enabled, but quadratic and quartic are 0: measure them with the vignette command"
        }
        require(vignette.toRadialVignette().minimumFactor() > 0.1) {
            "calibrate.vignette.quadratic ${vignette.quadratic} and quartic ${vignette.quartic} darken a corner of the image by more than 90%"
        }
    }

    /** Provides the memory available to the program, replaced in tests. */
    internal var maxMemoryProvider: () -> Long = { Runtime.getRuntime().maxMemory() }

    /** Runs the external StarNet++ program, replaced in tests. */
    internal var starNetRunner: CommandRunner = ProcessCommandRunner

    /** Fails at the start of a run, not hours later in the enhance stage, if a step needs StarNet++ and it is not installed. */
    private fun requireStarNetAvailable() {
        val extractSteps = mutableListOf<ExtractStarsConfig>()
        collectExtractStars(config.enhance.steps, config.enhance.branches, extractSteps)
        for (cfg in extractSteps.filter { it.starImageAlgorithm == StarImageAlgorithm.StarNet }) {
            StarNetStarRemover(cfg.starnetExecutable ?: StarNetStarRemover.DEFAULT_EXECUTABLE, cfg.starnetStride, starNetRunner).requireAvailable()
        }
    }

    private fun collectExtractStars(steps: List<EnhanceStepConfig>, branches: List<BranchConfig>?, found: MutableList<ExtractStarsConfig>) {
        fun branch(b: BranchConfig?) {
            if (b != null) collectExtractStars(b.steps, b.branches, found)
        }
        for (step in steps.filter { it.enabled }) {
            step.extractStars?.let {
                found += it
                branch(it.starsBranch)
                branch(it.backgroundBranch)
            }
            step.decompose?.let {
                listOf(it.luminance, it.color, it.red, it.green, it.blue, it.hue, it.saturation, it.brightness).forEach(::branch)
            }
            step.maskedProcess?.let {
                branch(it.insideMask)
                branch(it.outsideMask)
            }
        }
        branches?.forEach { branch(it) }
    }

    private fun requirePerformanceConfig() {
        require(config.performance.threads >= 0) {
            "performance.threads must be 0 (automatic) or greater, but is ${config.performance.threads}"
        }
    }

    /**
     * Calculates the number of frames to process at the same time for a stage and logs it.
     *
     * @param copies estimated number of copies of the frame in memory, see the constants `COPIES_*`
     */
    private fun logFrameThreads(firstFrame: File, copies: Int, reservedBytes: Long = 0, debayerEnabled: Boolean = false): Int {
        val image = ImageReader.read(firstFrame)
        val bytes = frameBytes(image.width, image.height, channelsInFlight(image.channels.size, debayerEnabled), copies)
        val limit = frameThreadLimit(config.performance.threads, Runtime.getRuntime().availableProcessors(), maxMemoryProvider(), reservedBytes + MEMORY_MARGIN_BYTES, bytes)
        val unit = if (limit.threads == 1) "thread" else "threads"
        when (limit.reason) {
            ThreadLimitReason.Requested -> Log.info("Processing frames with ${limit.threads} $unit (requested)")
            ThreadLimitReason.Cores -> Log.info("Processing frames with ${limit.threads} $unit (limited by cores)")
            ThreadLimitReason.Memory -> Log.warn("Processing frames with ${limit.threads} $unit (limited by memory, ${limit.wanted} wanted); give the program more memory with JAVA_OPTS=-Xmx...")
        }
        return limit.threads
    }

    /** Memory of the shared master frames, which stay in memory during the frame stages. */
    private fun masterFramesBytes(vararg masters: Image?): Long =
        masters.filterNotNull().sumOf { frameBytes(it.width, it.height, it.channels.size, 1) }

    /** Aligns one frame. Touches only the files of its own frame and returns an immutable result. */
    private fun alignFrame(
        calibratedFile: File,
        referenceCalibratedFile: File,
        usedReferenceStars: List<Star>,
        referenceImageWidth: Int,
        referenceImageHeight: Int,
        failedMarkerFile: File,
        previousFailures: Set<String>,
        previousReport: Map<String, AlignReportRow>,
        alignedOutputDir: File,
        unchanged: Boolean,
    ): AlignFrameResult {
        val frameName = calibratedFile.nameWithoutExtension
        val outputFile = alignedOutputDir.resolve("$frameName.${config.format.outputImageExtension}")
        if (outputFile.exists() && unchanged) {
            return AlignFrameResult(outputFile, null, failed = false, aligned = false)
        }
        if (frameName in previousFailures && unchanged) {
            Log.info("Skipping $calibratedFile: alignment failed in an earlier run (delete ${failedMarkerFile.name} to try again)")
            val earlier = previousReport[frameName]
            val row = (earlier ?: AlignReportRow(frameName, "skipped"))
                .copy(status = "skipped", reason = earlier?.reason?.takeIf { it.isNotBlank() } ?: "alignment failed in an earlier run")
            return AlignFrameResult(null, row, failed = true, aligned = false)
        }

        Log.info()
        Log.info("Loading $calibratedFile")
        val light = ImageReader.read(calibratedFile)

        var failureStatus = "failed"
        var failureReason = "no transformation found"
        var row: AlignReportRow? = null
        val alignedImage = if (calibratedFile == referenceCalibratedFile) {
            saveTransformMatrix(DoubleMatrix.identity(3), transformFileFor(outputFile))
            row = AlignReportRow(frameName, "reference", rotation = 0.0, scaleX = 1.0, scaleY = 1.0, translationX = 0.0, translationY = 0.0)
            ImageReader.read(referenceCalibratedFile)
        } else {
            val imageStars = elapsed("Finding image stars") {
                deduplicateStars(findStars(prepareImageForStarFinding(light), config.align.starThreshold), config.align.starSeparation).take(config.align.maxStars)
            }
            val transform = elapsed("Calculating transformation matrix") {
                calculateTransformationMatrix(
                    usedReferenceStars,
                    imageStars,
                    referenceImageWidth,
                    referenceImageHeight,
                    positionTolerance = config.align.positionTolerance,
                    minScale = 1.0 - config.align.maxScaleDeviation,
                    maxScale = 1.0 + config.align.maxScaleDeviation,
                )
            }
            if (transform != null) {
                val components = decomposeTransformationMatrix(transform)
                val quality = alignmentMatchQuality(transform, usedReferenceStars, imageStars, referenceImageWidth, referenceImageHeight, config.align.positionTolerance)
                val matchRow = AlignReportRow(
                    frameName, "aligned", quality.matched, quality.candidates, quality.fraction,
                    Math.toDegrees(components.rotation), components.scaleX, components.scaleY, components.translationX, components.translationY,
                )
                Log.info(message = formatTransformation(components))
                Log.info("Matched ${quality.matched} of ${quality.candidates} stars (fraction %.2f)".format(quality.fraction))
                if (quality.fraction < config.align.minMatchFraction) {
                    failureStatus = "rejected"
                    failureReason = "match fraction %.2f < %.2f (%d of %d stars)".format(Locale.ROOT, quality.fraction, config.align.minMatchFraction, quality.matched, quality.candidates)
                    row = matchRow.copy(status = "rejected", reason = failureReason)
                    null
                } else {
                    row = matchRow
                    saveTransformMatrix(transform, transformFileFor(outputFile))

                    elapsed("Applying transformation to image") {
                        applyTransformationToImage(light, transform, config.align.resampling)
                    }
                }
            } else {
                null
            }
        }

        if (alignedImage != null) {
            Log.info("Saving $outputFile")
            writeImageAtomically(alignedImage, outputFile)

            if (config.align.autoStretchPreview.enabled) {
                val previewFile = outputFile.parentFile.resolve("${outputFile.nameWithoutExtension}_preview.jpg")
                if (previewFile.exists()) {
                    Log.info("Aligned preview already exists: $previewFile")
                } else {
                    Log.info("Saving aligned preview $previewFile")
                    val previewImage = alignedImage.stretchAutoSTF(
                        config.align.autoStretchPreview.shadowClipping,
                        config.align.autoStretchPreview.targetBackground,
                        config.align.autoStretchPreview.perChannel,
                    )
                    writeImageAtomically(previewImage, previewFile)
                }
            } else {
                Log.info("Skipping aligned preview (autoStretchPreview disabled)")
            }

            return AlignFrameResult(outputFile, row, failed = false, aligned = true)
        }

        Log.info(if (failureStatus == "rejected") "Failed to align $calibratedFile: $failureReason" else "Failed to align $calibratedFile")
        // a result of an earlier version must not be stacked
        listOf(outputFile, transformFileFor(outputFile), outputFile.resolveSibling("${outputFile.nameWithoutExtension}_preview.jpg"))
            .filter { it.exists() }
            .forEach { it.delete() }
        return AlignFrameResult(null, row ?: AlignReportRow(frameName, failureStatus, reason = failureReason), failed = true, aligned = false)
    }

    /** Neutralizes and normalizes the background of one calibrated frame. Touches only its own output file. */
    private fun normalizeBackgroundFrame(calibratedFile: File, outputFile: File, minBackground: Map<Channel, Double>) {
        Log.info()
        Log.info("Loading calibrated $calibratedFile")
        val light = elapsed("Reading calibrated frame") { ImageReader.read(calibratedFile) }

        if (config.normalizeBackground.neutralize.enabled) {
            val cfg = config.normalizeBackground.neutralize
            elapsed("Neutralizing background of $calibratedFile") {
                for (channel in light.channels) {
                    val median = light[channel].values().median()
                    light[channel].applyEach { v -> v - median + cfg.offset }
                }
            }
        }

        if (config.normalizeBackground.normalize.enabled) {
            elapsed("Normalizing background of $calibratedFile") {
                for (channel in light.channels) {
                    val lowestBackground = minBackground[channel]
                    if (lowestBackground != null) {
                        val background = light[channel].values().median()
                        val delta = background - lowestBackground - config.normalizeBackground.normalize.offset
                        light[channel].applyEach { v -> v - delta }
                    }
                }
            }
        }

        light.applyEach { v -> clamp(v, 0.0, 1.0) }

        Log.info("Saving $outputFile")
        elapsed("Writing normalized frame") { writeImageAtomically(light, outputFile) }
    }

    /** Reads, calibrates and writes one light frame. Touches only its own files and reads the master frames. */
    private fun calibrateLightFrame(inputFile: File, outputFile: File, bias: Image?, dark: Image?, flat: Image?, vignette: RadialVignette?) {
        Log.info()
        Log.info("Loading $inputFile")
        var light = elapsed("Reading light frame $inputFile") { ImageReader.read(inputFile) }

        if (config.format.debayer.enabled && config.calibrate.debayer.enabled) {
            light = elapsed("Debayering light frame $inputFile") {
                debayerImageIfConfigured(light, config.format.debayer)
            }
        }

        elapsed("Calibrating light frame $inputFile") {
            light = calibrateLight(
                light,
                bias,
                if (config.calibrate.darkskip) null else dark,
                flat,
                config.calibrate.darkScalingFactor,
                config.calibrate.pedestal,
                if (config.calibrate.enabled) config.calibrate.blackLevel else null,
                vignette,
            )

            if (config.format.debayer.enabled && !config.calibrate.debayer.enabled) {
                light = elapsed("Debayering light frame $inputFile") {
                    debayerImageIfConfigured(light, config.format.debayer)
                }
            }

            light.applyEach { v -> clamp(v, 0.0, 1.0) }
        }

        Log.info("Saving $outputFile")
        elapsed("Writing calibrated light frame") { writeImageAtomically(light, outputFile) }

        if (config.calibrate.autoStretchPreview.enabled) {
            val previewFile = outputFile.parentFile.resolve("${outputFile.nameWithoutExtension}_preview.jpg")
            if (previewExists(outputFile.parentFile, outputFile.nameWithoutExtension)) {
                Log.info("Calibrated preview already exists: $previewFile")
            } else {
                Log.info("Saving calibrated preview $previewFile")
                val previewImage = light.stretchAutoSTF(
                    config.calibrate.autoStretchPreview.shadowClipping,
                    config.calibrate.autoStretchPreview.targetBackground,
                    config.calibrate.autoStretchPreview.perChannel,
                )
                writeImageAtomically(previewImage, previewFile)
            }
        } else {
            Log.info("Skipping calibrated preview (autoStretchPreview disabled)")
        }
    }

    /** Analyzes the frames in parallel (each frame needs a lot of memory, see [logFrameThreads]). */
    private fun analyzeFrames(files: List<File>, cfaPattern: BayerPattern?): List<FrameQuality> {
        requirePerformanceConfig()
        if (files.isEmpty()) return emptyList()
        val threads = logFrameThreads(files.first(), COPIES_ANALYZE)
        return files.parallelMapOrdered(threads) { _, file -> analyzeFrameQuality(ImageReader.read(file), cfaPattern) }
    }

    private val frameQualityColumns = listOf("name", "size", "lastModified", "cfa", "starCount", "measuredStarCount", "fwhm", "roundness", "background", "noise", "snr")

    /**
     * Analyzes the frames, reusing the results in [cacheFile] for frames that did not change (same size and modification time).
     */
    private fun analyzeFramesCached(files: List<File>, cfaPattern: BayerPattern?, cacheFile: File): List<FrameQuality> {
        val cfa = cfaPattern?.name ?: "none"
        val cached = mutableMapOf<String, List<String>>()
        if (cacheFile.exists()) {
            val lines = cacheFile.readLines().filter { it.isNotBlank() }
            if (lines.firstOrNull()?.split("\t") == frameQualityColumns) {
                for (line in lines.drop(1)) {
                    val columns = line.split("\t")
                    if (columns.size == frameQualityColumns.size) cached[columns[0]] = columns
                }
            }
        }

        fun fromCache(file: File): FrameQuality? {
            val columns = cached[file.imageNameWithoutExtension] ?: return null
            if (columns[1] != file.length().toString() || columns[2] != file.lastModified().toString() || columns[3] != cfa) return null
            return FrameQuality(
                starCount = columns[4].toInt(),
                measuredStarCount = columns[5].toInt(),
                fwhm = columns[6].toDouble(),
                roundness = columns[7].toDouble(),
                background = columns[8].toDouble(),
                noise = columns[9].toDouble(),
                snr = columns[10].toDouble(),
            )
        }

        val fromCache = files.associateWith { fromCache(it) }
        val missing = files.filter { fromCache[it] == null }
        if (missing.isNotEmpty()) Log.info("Analyzing star quality of ${missing.size} frames (${files.size - missing.size} cached)")
        val analyzed = missing.zip(elapsed("Analyzing star quality of ${missing.size} frames") { analyzeFrames(missing, cfaPattern) }).toMap()
        val qualities = files.map { fromCache[it] ?: analyzed.getValue(it) }

        for ((file, quality) in files.zip(qualities)) {
            cached[file.imageNameWithoutExtension] = listOf(
                file.imageNameWithoutExtension, file.length().toString(), file.lastModified().toString(), cfa,
                quality.starCount.toString(), quality.measuredStarCount.toString(), quality.fwhm.toString(), quality.roundness.toString(),
                quality.background.toString(), quality.noise.toString(), quality.snr.toString(),
            )
        }
        cacheFile.parentFile?.mkdirs()
        cacheFile.writeText((listOf(frameQualityColumns) + cached.values.sortedBy { it[0] }).joinToString("") { it.joinToString("\t") + "\n" })
        return qualities
    }

    private class FrameSelection(val accepted: List<File>, val rejected: Map<File, String>, val best: File?, val qualities: Map<String, FrameQuality> = emptyMap())

    /** Rejects frames (if enabled) and selects the best of the accepted frames. */
    private fun selectFrames(files: List<File>, qualities: List<FrameQuality>, keep: File? = null): FrameSelection {
        if (files.isEmpty()) return FrameSelection(emptyList(), emptyMap(), null)
        var reasons = if (config.align.reject.enabled) rejectFrames(qualities, config.align.reject.criteria()) else List(files.size) { null }
        reasons = reasons.mapIndexed { index, reason -> if (files[index] == keep) null else reason }
        if (reasons.all { it != null }) {
            Log.info("WARNING: All frames would be rejected, using all frames")
            reasons = List(files.size) { null }
        }
        val acceptedIndices = files.indices.filter { reasons[it] == null }
        val rejected = files.indices.filter { reasons[it] != null }.associate { files[it] to reasons[it]!! }
        val best = files[acceptedIndices[selectBestFrame(acceptedIndices.map { qualities[it] })]]
        return FrameSelection(acceptedIndices.map { files[it] }, rejected, best)
    }

    private fun referenceSelectionMode(): String =
        if (config.align.referenceFile != null) "File" else config.align.reference.name

    /** Runs the pipeline and logs to the console and to a timestamped file in `astro-process/logs`. */
    fun processAstro() {
        Log.withFile(workingDirectory.resolve("astro-process/logs")) {
            Log.info(Yaml().dumpAsMap(config))
            processAstroSteps()
        }
    }

    private fun processAstroSteps() {
        requirePerformanceConfig()
        requireCalibrateConfig()
        requireStarNetAvailable()
        val infoTokens = mutableMapOf<String, String>()
        var dirty = false
        val currentDir = workingDirectory

        require(config.stack.perFrame || config.stack.weighting == FrameWeighting.None || config.stack.algorithm.supportsWeights) {
            "stack.weighting ${config.stack.weighting} requires one of the algorithms ${StackAlgorithm.entries.filter { it.supportsWeights }.joinToString()}, but stack.algorithm is ${config.stack.algorithm}"
        }

        require(config.stack.autoCrop.minCoverage > 0.0 && config.stack.autoCrop.minCoverage <= 1.0) {
            "stack.autoCrop.minCoverage must be greater than 0 and at most 1, but is ${config.stack.autoCrop.minCoverage}"
        }

        currentDir.absoluteFile.parentFile?.let {
            infoTokens[InfoTokens.parentDir.name] = it.name
        }

        var bias: Image? = null
        var flat: Image? = null
        var darkflat: Image? = null
        var dark: Image? = null
        var vignette: RadialVignette? = null

        if (config.calibrate.enabled) {
            Log.info("### Processing calibration images ...")

            Log.info()
            val (biasResult, dirtyBias) = elapsed("Processing bias frames") {
                processCalibrationImages(
                    "bias",
                    currentDir,
                    dirty,
                    config.calibrate.biasDirectory,
                    config.calibrate.searchParentDirectories,
                    shouldDebayerCalibrationMasters(config),
                    config.format.debayer.bayerPattern,
                    config.format.inputImageExtension,
                    config.format.outputImageExtension,
                    debayerImage = { debayerImageIfConfigured(it, config.format.debayer) },
                )
            }
            bias = biasResult
            if (bias != null) {
                infoTokens.merge(InfoTokens.calibration.name, "bias") { old, new -> "$old,$new" }
            }
            dirty = dirty || dirtyBias

            Log.info()
            val (flatResult, dirtyFlat) = elapsed("Processing flat frames") {
                processCalibrationImages(
                    "flat",
                    currentDir,
                    dirty,
                    config.calibrate.flatDirectory,
                    config.calibrate.searchParentDirectories,
                    shouldDebayerCalibrationMasters(config),
                    config.format.debayer.bayerPattern,
                    config.format.inputImageExtension,
                    config.format.outputImageExtension,
                    debayerImage = { debayerImageIfConfigured(it, config.format.debayer) },
                )
            }
            flat = flatResult
            if (flat != null) {
                infoTokens.merge(InfoTokens.calibration.name, "flat") { old, new -> "$old,$new" }
            }
            dirty = dirty || dirtyFlat

            Log.info()
            val (darkflatResult, dirtyDarkFlat) = elapsed("Processing darkflat frames") {
                processCalibrationImages(
                    "darkflat",
                    currentDir,
                    dirty,
                    config.calibrate.darkflatDirectory,
                    config.calibrate.searchParentDirectories,
                    shouldDebayerCalibrationMasters(config),
                    config.format.debayer.bayerPattern,
                    config.format.inputImageExtension,
                    config.format.outputImageExtension,
                    debayerImage = { debayerImageIfConfigured(it, config.format.debayer) },
                )
            }
            darkflat = darkflatResult
            if (darkflat != null) {
                infoTokens.merge(InfoTokens.calibration.name, "darkflat") { old, new -> "$old,$new" }
            }
            dirty = dirty || dirtyDarkFlat

            Log.info()
            val (darkResult, dirtyDark) = elapsed("Processing dark frames") {
                processCalibrationImages(
                    "dark",
                    currentDir,
                    dirty,
                    config.calibrate.darkDirectory,
                    config.calibrate.searchParentDirectories,
                    shouldDebayerCalibrationMasters(config),
                    config.format.debayer.bayerPattern,
                    config.format.inputImageExtension,
                    config.format.outputImageExtension,
                    debayerImage = { debayerImageIfConfigured(it, config.format.debayer) },
                )
            }
            dark = darkResult
            if (dark != null) {
                infoTokens.merge(InfoTokens.calibration.name, "dark") { old, new -> "$old,$new" }
            }
            dirty = dirty || dirtyDark

            Log.info()
            Log.info("Images used for calibration:")
            if (bias != null) Log.info("- bias frame")
            if (dark != null) Log.info("- dark frame")
            if (darkflat != null) Log.info("- darkflat frame")
            if (flat != null) Log.info("- flat frame")
            if (bias == null && dark == null && darkflat == null && flat == null) Log.info("- no calibration frames used ")
            if (config.calibrate.vignette.enabled) {
                if (flat == null) {
                    vignette = config.calibrate.vignette.toRadialVignette()
                    Log.info("- vignette")
                    infoTokens.merge(InfoTokens.calibration.name, "vignette") { old, new -> "$old,$new" }
                } else {
                    Log.info("calibrate.vignette is ignored because there is a flat")
                }
            }
            config.calibrate.blackLevel?.let { Log.info(if (bias == null) "- black level $it" else "calibrate.blackLevel is ignored because there is a bias") }
            if ((flat != null || vignette != null) && bias == null && (dark == null || config.calibrate.darkskip) && config.calibrate.blackLevel == null) {
                Log.warn("No bias or dark is subtracted from the light frames before the ${if (flat != null) "flat" else "vignette"} is applied. If the camera adds a constant offset, the corners become too bright: add bias frames or set calibrate.blackLevel")
            }
        } else {
            Log.info("### Calibration disabled - skipping bias/dark/flat/darkflat frames")
            Log.info("- no calibration frames used ")
        }

        currentDir.resolve(config.calibrate.calibratedOutputDirectory).mkdirs()
        deleteTemporaryFiles(currentDir.resolve(config.calibrate.calibratedOutputDirectory))
        currentDir.resolve(config.align.alignedOutputDirectory).mkdirs()
        currentDir.resolve(config.stack.stackedOutputDirectory).mkdirs()

        flat?.let { rawFlat ->
            when {
                darkflat != null -> Log.info("Subtracting darkflat from flat")
                bias != null -> Log.info("Subtracting bias from flat")
            }
            Log.info("Normalizing flat")
            val bayerMosaic = config.format.debayer.enabled && !config.calibrate.debayer.enabled
            flat = prepareMasterFlat(rawFlat, bias, darkflat, bayerMosaic, config.calibrate.blackLevel)
        }

        var inputFiles = findInputFiles()
        if (config.quick) {
            Log.info()
            Log.info("Quick mode: only processing ${config.quickCount} input file")
            inputFiles = inputFiles.take(config.quickCount)
        }

        infoTokens[InfoTokens.inputCount.name] = inputFiles.size.toString()
        if (inputFiles.isEmpty()) {
            throw IllegalStateException("No input files found with extension '${config.format.inputImageExtension}' in ${inputDirectory().absoluteFile.normalize()}. Check format.inputImageExtension and format.inputDirectory, or run 'init' in the directory with the light frames.")
        }
        inputFiles[0].let {
            infoTokens[InfoTokens.firstInput.name] = it.imageNameWithoutExtension
            infoTokens[InfoTokens.processDate.name] = formatProcessDate()
            resolveObservationDate(observationDateOf(it, config.format.dateFilenamePattern), config.format.date)?.let { date -> infoTokens[InfoTokens.date.name] = date }
            if (config.format.filenameTokens.enabled) {
                val tokens = it.imageNameWithoutExtension.split(config.format.filenameTokens.separator)
                require(tokens.size == config.format.filenameTokens.names.size) { "Wrong number of tokens in filename '${it.imageNameWithoutExtension}', expected ${config.format.filenameTokens.names.size} but found ${tokens.size}" }
                for (i in tokens.indices) {
                    infoTokens[config.format.filenameTokens.names[i]] = tokens[i]
                }
            }
        }

        Log.info()
        Log.info("### Calibrating ${inputFiles.size} images ...")

        requirePerformanceConfig()
        val calibrateThreads = logFrameThreads(inputFiles.first(), COPIES_CALIBRATE, reservedBytes = masterFramesBytes(bias, dark, flat), debayerEnabled = config.format.debayer.enabled)
        val dirtyAtCalibrate = dirty
        val calibratedFrames = elapsed("Calibrating ${inputFiles.size} light frames") {
            inputFiles.parallelMapOrdered(calibrateThreads) { _, inputFile ->
                val outputFile = currentDir.resolve(config.calibrate.calibratedOutputDirectory)
                    .resolve("${inputFile.imageNameWithoutExtension}.${config.format.outputImageExtension}")
                if (outputFile.exists() && !dirtyAtCalibrate) {
                    return@parallelMapOrdered CalibratedFrame(outputFile, wasProcessed = false)
                }

                try {
                    Log.buffered(inputFile.name, enabled = calibrateThreads > 1) {
                        calibrateLightFrame(inputFile, outputFile, bias, dark, flat, vignette)
                    }
                } catch (e: Exception) {
                    throw IllegalStateException("Failed to process frame ${inputFile.name}: ${e.message ?: e.javaClass.name}", e)
                }
                CalibratedFrame(outputFile, wasProcessed = true)
            }
        }
        val calibratedFiles = calibratedFrames.map { it.file }
        val dirtyCalibratedFiles = calibratedFrames.filter { it.wasProcessed }.map { it.file }.toSet()
        val dirtyCalibrated = dirtyCalibratedFiles.isNotEmpty()

        Log.info()
        Log.info("### Normalizing backgrounds for ${calibratedFiles.size} images ...")

        val preAlignFiles: List<File>
        val dirtyNormalizedFiles: Set<File>
        if (config.normalizeBackground.enabled) {
            val normalizedOutputDir = currentDir.resolve(config.normalizeBackground.outputDirectory)
            normalizedOutputDir.mkdirs()
            deleteTemporaryFiles(normalizedOutputDir)
            val normalizeThreads = logFrameThreads(calibratedFiles.first(), COPIES_NORMALIZE)
            val dirtyAtNormalize = dirty

            val minBackground: Map<Channel, Double> = if (config.normalizeBackground.normalize.enabled) {
                val minBackgroundFile = normalizedOutputDir.resolve("minBackground.yaml")
                if (minBackgroundFile.exists() && !dirty) {
                    val yaml = Yaml()
                    val stringMap = minBackgroundFile.inputStream().use { yaml.load<Map<String, Double>>(it) }
                    stringMap.mapKeys { Channel.valueOf(it.key) }
                } else {
                    val minBg = mutableMapOf<Channel, Double>()
                    elapsed("Computing minimum background from ${calibratedFiles.size} calibrated frames") {
                        val frameBackgrounds = calibratedFiles.parallelMapOrdered(normalizeThreads) { _, calibratedFile ->
                            val normalizedFile = normalizedOutputDir
                                .resolve("${calibratedFile.nameWithoutExtension}.${config.format.outputImageExtension}")
                            if (!normalizedFile.exists() || dirtyAtNormalize) {
                                try {
                                    Log.buffered(calibratedFile.name, enabled = normalizeThreads > 1) {
                                        val light = elapsed("Reading calibrated frame $calibratedFile") {
                                            ImageReader.read(calibratedFile)
                                        }
                                        light.channels.map { channel ->
                                            val median = light[channel].values().median()
                                            Log.info("Background $channel: $median")
                                            channel to median
                                        }
                                    }
                                } catch (e: Exception) {
                                    throw IllegalStateException("Failed to process frame ${calibratedFile.name}: ${e.message ?: e.javaClass.name}", e)
                                }
                            } else {
                                emptyList()
                            }
                        }
                        // exact min reduction on the calling thread in input order
                        for (medians in frameBackgrounds) {
                            for ((channel, median) in medians) {
                                minBg[channel] = minBg[channel]?.let { min(it, median) } ?: median
                            }
                        }
                    }
                    val yaml = Yaml()
                    minBackgroundFile.writeText(yaml.dumpAsMap(minBg.mapKeys { it.key.name }))
                    minBg
                }
            } else {
                emptyMap()
            }

            val normalizedFrames = calibratedFiles.parallelMapOrdered(normalizeThreads) { _, calibratedFile ->
                val outputFile = normalizedOutputDir
                    .resolve("${calibratedFile.nameWithoutExtension}.${config.format.outputImageExtension}")
                if (outputFile.exists() && !dirtyAtNormalize && !dirtyCalibratedFiles.contains(calibratedFile)) {
                    return@parallelMapOrdered NormalizedFrame(outputFile, wasProcessed = false)
                }

                try {
                    Log.buffered(calibratedFile.name, enabled = normalizeThreads > 1) {
                        normalizeBackgroundFrame(calibratedFile, outputFile, minBackground)
                    }
                } catch (e: Exception) {
                    throw IllegalStateException("Failed to process frame ${calibratedFile.name}: ${e.message ?: e.javaClass.name}", e)
                }
                NormalizedFrame(outputFile, wasProcessed = true)
            }
            preAlignFiles = normalizedFrames.map { it.file }
            dirtyNormalizedFiles = normalizedFrames.filter { it.wasProcessed }.map { it.file }.toSet()
        } else {
            preAlignFiles = calibratedFiles
            dirtyNormalizedFiles = emptySet()
        }
        dirty = dirty || dirtyNormalizedFiles.isNotEmpty()

        Log.info()
        Log.info("### Aligning ${preAlignFiles.size} images ...")

        val alignedOutputDir = currentDir.resolve(config.align.alignedOutputDirectory)
        alignedOutputDir.mkdirs()
        deleteTemporaryFiles(alignedOutputDir)

        val requestedReferenceFile = config.align.referenceFile?.let { name ->
            val wanted = File(name).nameWithoutExtension
            preAlignFiles.firstOrNull { it.nameWithoutExtension == wanted }
                ?: throw IllegalArgumentException("Reference file '$name' not found, available frames: ${preAlignFiles.joinToString { it.nameWithoutExtension }}")
        }
        val needsQuality = config.stack.weighting != FrameWeighting.None || config.align.reject.enabled || (requestedReferenceFile == null && config.align.reference == AlignReference.Best)
        val frameSelection = if (needsQuality) {
            // calibrated frames are only debayered if calibrate.debayer is enabled
            val cfaPattern = if (config.format.debayer.enabled && !config.calibrate.debayer.enabled) config.format.debayer.bayerPattern else null
            val qualities = analyzeFramesCached(preAlignFiles, cfaPattern, alignedOutputDir.resolve("frame-quality.tsv"))
            val selection = selectFrames(preAlignFiles, qualities, keep = requestedReferenceFile)
            Log.info("Frames sorted by score:")
            formatFrameRanking(preAlignFiles.mapIndexed { index, file ->
                FrameReviewEntry(file.nameWithoutExtension, qualities[index], selection.rejected[file])
            }).forEach { Log.info(it) }
            selection.best?.let { Log.info("Best reference frame: ${it.name}") }
            markRejectedPreviews(
                currentDir.resolve(config.calibrate.calibratedOutputDirectory),
                preAlignFiles.map { it.nameWithoutExtension },
                selection.rejected.keys.map { it.nameWithoutExtension }.toSet(),
            )
            FrameSelection(selection.accepted, selection.rejected, selection.best, preAlignFiles.map { it.nameWithoutExtension }.zip(qualities).toMap())
        } else {
            FrameSelection(preAlignFiles, emptyMap(), null)
        }
        if (frameSelection.rejected.isNotEmpty()) {
            Log.info("Rejected ${frameSelection.rejected.size} of ${preAlignFiles.size} frames")
        }
        val acceptedFiles = frameSelection.accepted
        // remove aligned results of rejected frames, the aligned directory contains exactly the frames that are stacked
        for (rejectedFile in frameSelection.rejected.keys) {
            val alignedFile = alignedOutputDir.resolve("${rejectedFile.nameWithoutExtension}.${config.format.outputImageExtension}")
            listOf(alignedFile, transformFileFor(alignedFile), alignedFile.resolveSibling("${alignedFile.nameWithoutExtension}_preview.jpg"))
                .filter { it.exists() }
                .forEach { it.delete() }
        }

        val acceptedMarkerFile = alignedOutputDir.resolve("frames.txt")
        val previousAccepted = if (acceptedMarkerFile.exists()) acceptedMarkerFile.readLines().filter { it.isNotBlank() } else preAlignFiles.map { it.nameWithoutExtension }
        val acceptedChanged = previousAccepted != acceptedFiles.map { it.nameWithoutExtension }

        val referenceMarkerFile = alignedOutputDir.resolve("reference.txt")
        val previousReference = if (referenceMarkerFile.exists()) referenceMarkerFile.readLines().getOrNull(1) else preAlignFiles.first().nameWithoutExtension
        val referenceCalibratedFile = requestedReferenceFile ?: when (config.align.reference) {
            AlignReference.First -> acceptedFiles.first()
            AlignReference.Best -> frameSelection.best!!
        }
        val referenceChanged = previousReference != referenceCalibratedFile.nameWithoutExtension
        if (referenceChanged) {
            Log.info("Reference changed from $previousReference to ${referenceCalibratedFile.nameWithoutExtension}, aligning all frames")
        }

        // Aligned frames of another version of the algorithm or with other alignment settings are aligned again
        val alignSignature = "version=$ALIGN_ALGORITHM_VERSION starThreshold=${config.align.starThreshold} maxStars=${config.align.maxStars} " +
            "positionTolerance=${config.align.positionTolerance} starSeparation=${config.align.starSeparation} " +
            "maxScaleDeviation=${config.align.maxScaleDeviation} minMatchFraction=${config.align.minMatchFraction} resampling=${config.align.resampling}"
        val alignSettingsFile = alignedOutputDir.resolve("alignment-settings.txt")
        val alignSettingsChanged = !alignSettingsFile.exists() || alignSettingsFile.readText().trim() != alignSignature
        val hadAlignedFrames = alignedOutputDir.listFiles { f -> f.extension == config.format.outputImageExtension }?.isNotEmpty() == true
        if (alignSettingsChanged && hadAlignedFrames) {
            Log.info("The alignment settings changed or the frames were aligned by an older version, aligning all frames again")
        }
        val realign = referenceChanged || alignSettingsChanged
        Log.info("Alignment reference: $referenceCalibratedFile")

        val correctedTargetConfig = resolvedTarget(config.target)

        // A WCS from a previous run may belong to other input files: only the solution of this run is used
        val referenceWcsFile = currentDir.resolve("astro-process").resolve("reference.wcs")
        if (config.platesolve.enabled) {
            referenceWcsFile.delete()
        }

        val referenceInputFile = inputFiles.firstOrNull { it.imageNameWithoutExtension == referenceCalibratedFile.nameWithoutExtension } ?: inputFiles[0]
        val wcsData: Map<String, String>? = referenceInputFile.let { referenceInputFile ->
            if (config.platesolve.enabled) {
                Log.info()
                Log.info("### Platesolve reference image ...")

                val plateSolver = plateSolverFactory(config.platesolve)

                var image = ImageReader.read(referenceInputFile)
                image = debayerImageIfConfigured(image, config.format.debayer.copy(cleanupBadPixels = false))

                elapsed("Platesolving reference image") {
                    plateSolver.solve(image, referenceInputFile, correctedTargetConfig.ra, correctedTargetConfig.dec)
                }
            } else {
                null
            }
        }

        if (wcsData != null && !referenceWcsFile.exists()) {
            writeWcs(wcsData, referenceWcsFile)
        }

        if (wcsData != null) {
            Log.info()
            Log.info("Platesolved:")
            wcsData.forEach {
                Log.info("  wcs.${it.key} = ${it.value}")
                infoTokens["wcs." + it.key] = it.value
            }

            solvedCenter(wcsData)?.let { (ra, dec) ->
                correctedTargetConfig.ra = ra
                correctedTargetConfig.dec = dec
            }
        }

        correctedTargetConfig.ra?.let {
            infoTokens["ra"] = raToString(it)
        }
        correctedTargetConfig.dec?.let {
            infoTokens["dec"] = decToString(it)
        }

        var foundReferenceStars: List<Star> = emptyList<Star>()

        Log.info()
        Log.info("Loading reference $referenceCalibratedFile")
        val referenceLight = ImageReader.read(referenceCalibratedFile)

        elapsed("Finding reference stars") {
            val foundStars = findStars(prepareImageForStarFinding(referenceLight), config.align.starThreshold)
            foundReferenceStars = deduplicateStars(foundStars, config.align.starSeparation)
            Log.info("Reference stars: ${foundReferenceStars.size} distinct stars (${foundStars.size} detections)")
        }
        val referenceStars = foundReferenceStars
        val referenceImageWidth = referenceLight.width
        val referenceImageHeight = referenceLight.height
        val usedReferenceStars = referenceStars.take(config.align.maxStars)

        // Frames that cannot be aligned are remembered, so that later runs do not try them again.
        // They are tried again if the alignment settings, the reference or the frame itself changed.
        val failedMarkerFile = alignedOutputDir.resolve("failed.txt")
        val previousFailures: Set<String> = if (failedMarkerFile.exists() && !alignSettingsChanged) {
            val lines = failedMarkerFile.readLines()
            if (lines.firstOrNull() == alignSignature) lines.drop(1).filter { it.isNotBlank() }.toSet() else emptySet()
        } else {
            emptySet()
        }
        val failedNames = mutableListOf<String>()
        val reportFile = alignedOutputDir.resolve("alignment-report.tsv")
        val previousReport = readAlignReport(reportFile)
        val reportRows = mutableMapOf<String, AlignReportRow>()

        val alignThreads = logFrameThreads(acceptedFiles.first(), COPIES_ALIGN, reservedBytes = masterFramesBytes(referenceLight))
        val dirtyAtAlign = dirty

        // Phase A: one frame per worker, each worker writes only the files of its own frame
        val alignResults = acceptedFiles.parallelMapOrdered(alignThreads) { _, calibratedFile ->
            Log.buffered(calibratedFile.name, enabled = alignThreads > 1) {
                try {
                    alignFrame(
                        calibratedFile, referenceCalibratedFile, usedReferenceStars, referenceImageWidth, referenceImageHeight,
                        failedMarkerFile, previousFailures, previousReport, alignedOutputDir,
                        unchanged = !dirtyAtAlign && !realign && !dirtyNormalizedFiles.contains(calibratedFile) && !dirtyCalibratedFiles.contains(calibratedFile),
                    )
                } catch (e: Exception) {
                    throw IllegalStateException("Failed to process frame ${calibratedFile.name}: ${e.message}", e)
                }
            }
        }

        // Phase B: calling thread, in frame order
        var dirtyAligned = false
        for ((calibratedFile, result) in acceptedFiles.zip(alignResults)) {
            val frameName = calibratedFile.nameWithoutExtension
            if (result.failed) failedNames.add(frameName)
            result.reportRow?.let { reportRows[frameName] = it }
            if (result.aligned) dirtyAligned = true
        }
        val alignedFiles = alignResults.mapNotNull { it.outputFile }
        if (failedNames.isEmpty()) {
            failedMarkerFile.delete()
        } else {
            failedMarkerFile.writeText((listOf(alignSignature) + failedNames).joinToString("\n", postfix = "\n"))
            val shown = failedNames.take(10).joinToString(", ") + if (failedNames.size > 10) ", ..." else ""
            Log.info("WARNING: ${failedNames.size} of ${acceptedFiles.size} frames are not stacked because they could not be aligned ($shown), see ${reportFile.name}")
        }
        alignSettingsFile.writeText(alignSignature + "\n")
        writeAlignReport(
            reportFile,
            preAlignFiles.map { file ->
                val name = file.nameWithoutExtension
                val qualityReason = frameSelection.rejected[file]
                when {
                    qualityReason != null -> AlignReportRow(name, "rejected", reason = "frame quality: $qualityReason")
                    else -> reportRows[name] ?: previousReport[name]?.takeIf { it.status == "aligned" || it.status == "reference" } ?: AlignReportRow(name, "aligned")
                }
            },
        )
        referenceMarkerFile.writeText("${referenceSelectionMode()}\n${referenceCalibratedFile.nameWithoutExtension}\n")
        acceptedMarkerFile.writeText(acceptedFiles.joinToString("") { "${it.nameWithoutExtension}\n" })
        dirty = dirty || dirtyCalibrated || dirtyAligned || realign || acceptedChanged

        val sourceRegistry = mutableMapOf<String, Image>()

        if (config.stack.perFrame) {
            Log.info()
            Log.info("### Per-frame mode: processing ${alignedFiles.size} aligned images individually ...")
            infoTokens[InfoTokens.stackedCount.name] = alignedFiles.size.toString()

            for ((frameIndex, alignedFile) in alignedFiles.withIndex()) {
                val frameImage = ImageReader.read(alignedFile)
                val frameInfoTokens = infoTokens.toMutableMap()
                frameInfoTokens[InfoTokens.frameIndex.name] = (frameIndex + 1).toString()

                val frameCacheDir = currentDir.resolve(config.enhance.enhancedOutputDirectory)
                    .resolve(alignedFile.nameWithoutExtension)
                frameCacheDir.mkdirs()

                Log.info()
                Log.info("### Enhancing frame ${frameIndex + 1}/${alignedFiles.size}: $alignedFile ...")
                val (enhancedImage, _, enhancedWcs) = processEnhanceSteps(
                    frameImage, dirty, config.enhance.steps, config.format, config.enhance, frameCacheDir, sourceRegistry, wcsData
                )
                processOutput(enhancedImage, frameInfoTokens, config.output)
                processAnnotate(enhancedImage, frameInfoTokens, enhancedWcs, config.annotate, config.output)
            }
        } else {
            Log.info()
            Log.info("### Stacking ${alignedFiles.size} aligned images ...")
            infoTokens[InfoTokens.stackedCount.name] = alignedFiles.size.toString()

            var dirtyStacked = false
            val outputStackedFile = currentDir
                .resolve(config.stack.stackedOutputDirectory)
                .resolve("${inputFiles[0].imageNameWithoutExtension}_stacked_${alignedFiles.size}.${config.format.outputImageExtension}")
            val stackedImage = if (!outputStackedFile.exists() || dirty) {
                val weights = if (config.stack.weighting == FrameWeighting.None) {
                    null
                } else {
                    val qualities = alignedFiles.map { frameSelection.qualities.getValue(it.nameWithoutExtension) }
                    frameWeights(qualities, config.stack.weighting).also { weights ->
                        alignedFiles.zip(weights).forEach { (file, weight) -> Log.info("Weight %s : %.3f".format(file.name, weight)) }
                    }
                }
                val outputStackedMaxFile = currentDir
                    .resolve(config.stack.stackedOutputDirectory)
                    .resolve("${inputFiles[0].imageNameWithoutExtension}_stacked-max_${alignedFiles.size}.${config.format.outputImageExtension}")
                dirtyStacked = true
                var stackedMaxImage: Image? = null

                fun accumulateMax(image: Image) {
                val current = stackedMaxImage
                if (current == null) {
                    stackedMaxImage = MatrixImage(image)
                } else {
                    maxInPlace(current as MatrixImage, image)
                }
            }

            val stackedImage = if (config.stack.algorithm == StackAlgorithm.Drizzle) {
                elapsed("Drizzle stacking images") {
                    val preAlignByName = preAlignFiles.associateBy { it.nameWithoutExtension }
                    val frames = alignedFiles.map { alignedFile ->
                        val preAlignFile = preAlignByName[alignedFile.nameWithoutExtension]
                            ?: error("No unaligned file found for ${alignedFile.name}")
                        val transform = loadTransformMatrix(transformFileFor(alignedFile))
                        val imageSupplier: () -> Image = {
                            Log.info("Loading $preAlignFile for drizzle")
                            ImageReader.read(preAlignFile)
                        }
                        imageSupplier to transform
                    }
                    drizzle(frames, config.stack.drizzle, tempDir = config.stack.tempDir?.let { File(it) }, maxDiskSpaceBytes = parseDiskSpaceBytes(config.stack.maxDiskSpaceBytes), onImageLoaded = { image -> accumulateMax(image) }, weights = weights)
                }
            } else {val alignedFileSuppliers = alignedFiles.map {
                    {
                        Log.info("Loading $it")
                        val image = ImageReader.read(it)
                        accumulateMax(image)
                        maskPixelsOutsideAlignedFrame(image, it)
                    }
                }
                 elapsed("Stacking images") {
                    stack(imageSuppliers = alignedFileSuppliers,
                        config = CoreStackConfig(
                        algorithm = config.stack.algorithm,
                        kappa = config.stack.kappa,
                            iterations = config.stack.iterations,
                            precision = config.stack.precision,
                            tempDir = config.stack.tempDir?.let { File(it) },
                            maxDiskSpaceBytes = parseDiskSpaceBytes(config.stack.maxDiskSpaceBytes),
                            weights = weights,
                        )
                    )
                    }
                }

                Log.info("Saving $outputStackedFile")
                ImageWriter.write(stackedImage, outputStackedFile)

                if (config.stack.autoStretchPreview.enabled) {
                    val previewFile = outputStackedFile.parentFile.resolve("${outputStackedFile.nameWithoutExtension}_preview.jpg")
                    if (previewFile.exists()) {
                        Log.info("Stacked preview already exists: $previewFile")
                    } else {
                        Log.info("Saving stacked preview $previewFile")
                        val previewImage = stackedImage.stretchAutoSTF(
                            config.stack.autoStretchPreview.shadowClipping,
                            config.stack.autoStretchPreview.targetBackground,
                            config.stack.autoStretchPreview.perChannel,
                        )
                        ImageWriter.write(previewImage, previewFile)
                    }
                } else {
                    Log.info("Skipping stacked preview (autoStretchPreview disabled)")
                }

                stackedMaxImage?.let {
                    Log.info("Saving $outputStackedMaxFile")
                    ImageWriter.write(it, outputStackedMaxFile)

                    if (config.stack.autoStretchPreview.enabled) {
                        val maxPreviewFile = outputStackedMaxFile.parentFile.resolve("${outputStackedMaxFile.nameWithoutExtension}_preview.jpg")
                        if (maxPreviewFile.exists()) {
                            Log.info("Max-stacked preview already exists: $maxPreviewFile")
                        } else {
                            Log.info("Saving max-stacked preview $maxPreviewFile")
                            val maxPreviewImage = it.stretchAutoSTF(
                                config.stack.autoStretchPreview.shadowClipping,
                                config.stack.autoStretchPreview.targetBackground,
                                config.stack.autoStretchPreview.perChannel,
                            )
                            ImageWriter.write(maxPreviewImage, maxPreviewFile)
                        }
                    } else {
                        Log.info("Skipping max-stacked preview (autoStretchPreview disabled)")
                    }
                }

                stackedImage
            } else {
                Log.info("Stacked image already exists: $outputStackedFile")
                ImageReader.read(outputStackedFile)
            }
            dirty = dirty || dirtyStacked

            // The stacked file keeps the full frame, only the input of the enhance steps is cropped
            val crop = if (config.stack.autoCrop.enabled) {
                autoCropRectangle(alignedFiles, referenceImageWidth, referenceImageHeight, stackedImage)
            } else {
                null
            }

            // Everything the enhance steps need from the earlier stages, so that `process --from-stacked` does not need the frames
            writeStackedMetadata(
                stackedMetadataFile(outputStackedFile),
                StackedMetadata(
                    stackedFile = outputStackedFile.name,
                    algorithm = config.stack.algorithm.name,
                    stackedCount = alignedFiles.size,
                    inputCount = inputFiles.size,
                    tokens = infoTokens.toMap(),
                    referenceWidth = referenceImageWidth,
                    referenceHeight = referenceImageHeight,
                    autoCrop = crop,
                    minCoverage = if (config.stack.autoCrop.enabled) config.stack.autoCrop.minCoverage else null,
                    wcs = wcsData,
                    frames = alignedFiles.map { it.nameWithoutExtension },
                    rejected = frameSelection.rejected.entries.sortedBy { it.key.name }.associate { it.key.nameWithoutExtension to it.value },
                )
            )

            enhanceStackedImage(stackedImage, crop, wcsData, infoTokens, dirty)
        }
    }

    /**
     * Enhances, outputs and annotates the stacked result of an earlier run (`process --from-stacked`),
     * without calibrating, aligning or stacking the frames and without the original frames.
     *
     * [stackedName] is the name of the stacked image (or its metadata file), `null` if there is exactly one.
     */
    fun processAstroFromStacked(stackedName: String? = null) {
        Log.withFile(workingDirectory.resolve("astro-process/logs")) {
            Log.info(Yaml().dumpAsMap(config))
            requireStarNetAvailable()
            check(!config.stack.perFrame) { "--from-stacked cannot be used with stack.perFrame, there is no stacked result" }

            val stackedDirectory = workingDirectory.resolve(config.stack.stackedOutputDirectory)
            val metadataFile = findStackedMetadataFile(stackedDirectory, stackedName)
            val metadata = readStackedMetadata(metadataFile)
            val stackedImageFile = metadataFile.resolveSibling(metadata.stackedFile)
            check(stackedImageFile.isFile) { "The stacked image ${stackedImageFile.path} named in ${metadataFile.name} does not exist" }

            Log.info()
            Log.info("### Using stacked result $stackedImageFile (${metadata.stackedCount} frames), calibrating, aligning and stacking are skipped")
            if (config.stack.autoCrop.enabled && metadata.minCoverage != null && metadata.minCoverage != config.stack.autoCrop.minCoverage) {
                Log.info("WARNING: stack.autoCrop.minCoverage is ${config.stack.autoCrop.minCoverage}, but the stacked result was cropped with ${metadata.minCoverage}")
            }

            val infoTokens = metadata.tokens.toMutableMap()
            infoTokens[InfoTokens.stackedCount.name] = metadata.stackedCount.toString()
            infoTokens[InfoTokens.inputCount.name] = metadata.inputCount.toString()
            infoTokens[InfoTokens.processDate.name] = formatProcessDate()
            metadata.wcs?.forEach { Log.info("  wcs.${it.key} = ${it.value}") }

            val crop = if (config.stack.autoCrop.enabled) metadata.autoCrop else null
            enhanceStackedImage(ImageReader.read(stackedImageFile), crop, metadata.wcs, infoTokens, false)
        }
    }

    /** Enhances the stacked image and writes the output and annotated images. */
    private fun enhanceStackedImage(
        stackedImage: Image,
        crop: CropRectangle?,
        wcsData: Map<String, String>?,
        infoTokens: Map<String, String>,
        dirty: Boolean,
    ) {
        val currentDir = workingDirectory
        val sourceRegistry = mutableMapOf<String, Image>()

        fun autoCropped(image: Image): Image =
            if (crop != null && image.width == stackedImage.width && image.height == stackedImage.height) {
                copyImage(image.crop(crop.x, crop.y, crop.width, crop.height))
            } else {
                image
            }
        val mainImage = autoCropped(stackedImage)
        sourceRegistry["main"] = mainImage

        // Multi-source enhancement: load stacked images for named sources
        for (source in config.sources ?: emptyList()) {
            val sourceCacheDir = currentDir.resolve("astro-process/${source.name}")
            val sourceStackDir = sourceCacheDir.resolve("stacked")
            val sourceStackFiles = sourceStackDir.listFiles()?.filter {
                it.extension == config.format.outputImageExtension
            } ?: emptyList()
            if (sourceStackFiles.isNotEmpty()) {
                sourceRegistry[source.name] = autoCropped(ImageReader.read(sourceStackFiles.first()))
            }
        }

        val inputSourceName = config.enhance.input ?: "main"
        val enhanceInputImage = sourceRegistry[inputSourceName] ?: mainImage

        // The platesolve was done on the reference frame, which has the geometry of the (non-drizzled) stacked image
        val stackedWcs = if (config.stack.algorithm == StackAlgorithm.Drizzle) {
            wcsData?.transformPixels(drizzlePixelTransform(config.stack.drizzle), stackedImage.width, stackedImage.height)
        } else {
            wcsData
        }
        val mainWcs = if (crop == null) {
            stackedWcs
        } else {
            stackedWcs?.transformPixels(PixelTransform.translate(-crop.x.toDouble(), -crop.y.toDouble()), crop.width, crop.height)
        }
        val enhanceInputWcs = if (enhanceInputImage === mainImage) mainWcs else null
        val enhanceInputWcsMissingReason = if (enhanceInputImage !== mainImage && mainWcs != null) "the enhance input is not the main stacked image" else null

        Log.info()
        Log.info("### Enhancing stacked image ...")
        Log.info()

        if (!config.enhance.branches.isNullOrEmpty()) {
            val (commonImage, commonDirty, commonWcs) = if (config.enhance.steps.isNotEmpty()) {
                val commonCacheDir = currentDir.resolve(config.enhance.enhancedOutputDirectory).resolve("common")
                commonCacheDir.mkdirs()
                elapsed("enhance common steps") {
                    processEnhanceSteps(
                        enhanceInputImage, dirty, config.enhance.steps, config.format, config.enhance, commonCacheDir, sourceRegistry, enhanceInputWcs, enhanceInputWcsMissingReason
                    )
                }
            } else {
                EnhanceResult(enhanceInputImage, dirty, enhanceInputWcs)
            }

            fun processBranch(
                image: Image,
                isDirty: Boolean,
                wcs: Map<String, String>?,
                namePath: List<String>,
                parentCacheDir: File,
                branch: BranchConfig,
                inheritedOutputName: String? = null,
                namesSinceInherited: List<String> = emptyList(),
            ) {
                val segmentName = branch.name.ifEmpty { "anonymous" }
                val branchCacheDir = parentCacheDir.resolve(segmentName)
                branchCacheDir.mkdirs()

                val (branchImage, branchDirty, branchWcs) = elapsed("enhance branch '${branch.name}'") {
                    processEnhanceSteps(
                        image, isDirty, branch.steps, config.format, config.enhance, branchCacheDir, sourceRegistry, wcs
                    )
                }

                val currentNamePath = namePath + branch.name

                val newInheritedOutputName: String?
                val newNamesSinceInherited: List<String>
                if (branch.outputName != null) {
                    newInheritedOutputName = branch.outputName
                    newNamesSinceInherited = emptyList()
                } else {
                    newInheritedOutputName = inheritedOutputName
                    newNamesSinceInherited = namesSinceInherited + branch.name
                }

                if (!branch.branches.isNullOrEmpty()) {
                    for (subBranch in branch.branches!!) {
                        processBranch(branchImage, branchDirty, branchWcs, currentNamePath, branchCacheDir, subBranch, newInheritedOutputName, newNamesSinceInherited)
                    }
                } else {
                    val branchName = when {
                        branch.outputName != null -> branch.outputName!!
                        inheritedOutputName != null -> (listOf(inheritedOutputName) + namesSinceInherited + branch.name).joinToString("_")
                        else -> currentNamePath.joinToString("_")
                    }
                    val branchInfoTokens = infoTokens.toMutableMap()
                    branchInfoTokens[InfoTokens.branchName.name] = branchName

                    Log.info()
                    Log.info("### Writing output images for branch '${branch.name}' ...")
                    processOutput(branchImage, branchInfoTokens, config.output)
                    processAnnotate(branchImage, branchInfoTokens, branchWcs, config.annotate, config.output)
                }
            }

            val enhancedBaseDir = currentDir.resolve(config.enhance.enhancedOutputDirectory)
            for (branch in config.enhance.branches!!) {
                processBranch(commonImage, commonDirty, commonWcs, emptyList(), enhancedBaseDir, branch)
            }
        } else {
            val (enhancedImage, _, enhancedWcs) = elapsed("enhance") {
                val cacheDir = workingDirectory.resolve(config.enhance.enhancedOutputDirectory)
                processEnhanceSteps(enhanceInputImage, dirty, config.enhance.steps, config.format, config.enhance, cacheDir, sourceRegistry, enhanceInputWcs, enhanceInputWcsMissingReason)
            }

            Log.info()
            Log.info("### Writing output images ...")
            Log.info()
            processOutput(enhancedImage, infoTokens, config.output)

            Log.info()
            Log.info("### Annotating image ...")
            Log.info()
            processAnnotate(enhancedImage, infoTokens, enhancedWcs, config.annotate, config.output)
        }
    }

    /** Returns the part of the [stackedImage] that is covered by enough aligned frames, or `null` to keep all of it. */
    private fun autoCropRectangle(alignedFiles: List<File>, referenceWidth: Int, referenceHeight: Int, stackedImage: Image): CropRectangle? {
        val transforms = alignedFiles.map { transformFileFor(it) }.filter { it.exists() }.map { loadTransformMatrix(it) }
        val covered = coveredRectangle(referenceWidth, referenceHeight, transforms, config.stack.autoCrop.minCoverage)
        if (covered == null) {
            Log.info("WARNING: No pixel is covered by enough frames, auto crop skipped")
            return null
        }

        val rectangle = if (config.stack.algorithm == StackAlgorithm.Drizzle) {
            // map the reference frame rectangle to the drizzled image, only keeping complete pixels
            val drizzle = config.stack.drizzle
            val scale = drizzle.scale.toDouble()
            val cropX = if (drizzle.crop.enabled) drizzle.crop.x else 0
            val cropY = if (drizzle.crop.enabled) drizzle.crop.y else 0
            val left = ceil((covered.x - cropX) * scale).toInt().coerceAtLeast(0)
            val top = ceil((covered.y - cropY) * scale).toInt().coerceAtLeast(0)
            val right = floor((covered.x + covered.width - cropX) * scale).toInt().coerceAtMost(stackedImage.width)
            val bottom = floor((covered.y + covered.height - cropY) * scale).toInt().coerceAtMost(stackedImage.height)
            if (right <= left || bottom <= top) {
                Log.info("WARNING: The drizzle crop does not overlap the covered area, auto crop skipped")
                return null
            }
            CropRectangle(left, top, right - left, bottom - top)
        } else {
            covered
        }

        Log.info("Auto crop: ${rectangle.width}x${rectangle.height} at (${rectangle.x}, ${rectangle.y}) of ${stackedImage.width}x${stackedImage.height}")
        return rectangle
    }

    fun processEnhance(
        inputImage: Image,
        alreadyDirty: Boolean,
        formatConfig: FormatConfig,
        enhanceConfig: EnhanceConfig,
        sourceRegistry: MutableMap<String, Image> = mutableMapOf(),
    ): Image {
        val cacheDir = workingDirectory.resolve(enhanceConfig.enhancedOutputDirectory)
        cacheDir.mkdirs()
        return processEnhanceSteps(inputImage, alreadyDirty, enhanceConfig.steps, formatConfig, enhanceConfig, cacheDir, sourceRegistry).image
    }

    private fun processEnhanceSteps(
        inputImage: Image,
        alreadyDirty: Boolean,
        steps: List<EnhanceStepConfig>,
        formatConfig: FormatConfig,
        enhanceConfig: EnhanceConfig,
        cacheDir: File,
        sourceRegistry: MutableMap<String, Image>,
        inputWcs: Map<String, String>? = null,
        inputWcsMissingReason: String? = null,
    ): EnhanceResult {
        val currentDir = workingDirectory
        cacheDir.mkdirs()

        var image = inputImage
        var dirty = alreadyDirty
        var wcs = inputWcs
        var wcsMissingReason = inputWcsMissingReason
        var stepIndex = 1

        fun step(name: String, stretchFunc: (Image) -> Image) {
            elapsed(name) {
                val stepImageFile = cacheDir.resolve("step_${stepIndex}_$name.${formatConfig.outputImageExtension}")
                if (stepImageFile.exists() && !dirty) {
                    image = elapsed("  Reading already existing file: $stepImageFile") {
                        ImageReader.read(stepImageFile)
                    }
                } else {
                    dirty = true
                    elapsed("  Executing function: $name") {
                        image = stretchFunc(image)
                    }
                    elapsed("  Writing result image") {
                        ImageWriter.write(image, stepImageFile)
                    }
                    if (enhanceConfig.histogram.enabled) {
                        elapsed("  Writing histogram") {
                            ImageWriter.write(
                                image.histogramImage(
                                    enhanceConfig.histogram.histogramWidth,
                                    enhanceConfig.histogram.histogramHeight
                                ),
                                cacheDir.resolve("histogram_step_${stepIndex}_$name.${formatConfig.outputImageExtension}")
                            )
                        }
                        if (enhanceConfig.histogram.printPercentiles) {
                            elapsed("  Printing histogram percentiles") {
                                val histogram = Histogram(enhanceConfig.histogram.histogramWidth)
                                histogram.add(image[Channel.Gray])
                                for (percentile in listOf(0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9, 0.95, 0.99)) {
                                    val percentileInt = (percentile * 100 + 0.5).toInt()
                                    Log.info("    percentile ${percentileInt}% : ${histogram.estimatePercentile(percentile)}")
                                }
                            }
                        }
                    }
                }
                val levels = image.levels()
                Log.info("  Levels after $name: background %.3f, highlights %.3f".format(Locale.ROOT, levels.background, levels.highlight))
                stepIndex++
            }
        }

        val hdrSourceImages = mutableListOf<Image>()
        val effectiveSteps = steps.toMutableList()
        for (enhanceStepIndex in steps.indices) {
            solveHdrTargets(image, effectiveSteps, enhanceStepIndex)
            val enhanceStepConfig = effectiveSteps[enhanceStepIndex]
            if (!enhanceStepConfig.enabled) {
                stepIndex++
                continue
            }
            val type = enhanceStepConfig.type
            val stepInputWidth = image.width
            val stepInputHeight = image.height
            step(type.name) {
                val rawResult = when (type) {
                    EnhanceStepType.Debayer -> {
                        val debayerConfig = enhanceStepConfig.debayer!!
                        val badPixels = if (debayerConfig.cleanupBadPixels) {
                            val mosaic = image[Channel.Red]
                            val badPixels = mosaic.findBayerBadPixels(
                                minSigma = debayerConfig.badPixelMinSigma,
                                gradientThresholdFactor = debayerConfig.badPixelGradientThresholdFactor,
                                steepCountThresholdFactor = debayerConfig.badPixelSteepCountThresholdFactor,
                            )
                            Log.info("Found ${badPixels.size} bad pixels")
                            badPixels
                        } else {
                            emptySet()
                        }
                        it.debayer(debayerConfig.bayerPattern, interpolation = debayerConfig.interpolation, badpixelCoords = badPixels)
                    }

                    EnhanceStepType.Crop -> {
                        val width =
                            if (enhanceStepConfig.crop!!.width < 0) it.width - enhanceStepConfig.crop!!.x + enhanceStepConfig.crop!!.width else enhanceStepConfig.crop!!.width
                        val height =
                            if (enhanceStepConfig.crop!!.height < 0) it.height - enhanceStepConfig.crop!!.y + enhanceStepConfig.crop!!.height else enhanceStepConfig.crop!!.height
                        // copy: a cropped view fails on reads beyond its border, later steps expect them to be clamped
                        copyImage(it.crop(enhanceStepConfig.crop!!.x, enhanceStepConfig.crop!!.y, width, height))
                    }

                    EnhanceStepType.Rotate -> {
                        when (enhanceStepConfig.rotate!!.angle) {
                            90.0, -270.0 -> it.rotateRight()
                            180.0, -180.0 -> it.rotateRight().rotateRight()
                            -90.0, 270.0 -> it.rotateLeft()
                            else -> {
                                val angleRad = enhanceStepConfig.rotate!!.angle.toRadians()
                                val cosA = cos(angleRad)
                                val sinA = sin(angleRad)
                                val transformationMatrix = DoubleMatrix.matrixOf(
                                    3, 3,
                                    cosA, -sinA, 0.0,
                                    sinA, cosA, 0.0,
                                    0.0, 0.0, 1.0
                                )
                                applyTransformationToImage(it, transformationMatrix)
                            }
                        }
                    }

                    EnhanceStepType.Scale -> {
                        val cfg = enhanceStepConfig.scale!!
                        it.scaleBy(cfg.factor, cfg.factor, scaling = cfg.scaling)
                    }

                    EnhanceStepType.LinearPercentile -> {
                        if (enhanceConfig.measure.enabled) {
                            it.stretchLinearPercentile(
                                enhanceStepConfig.linearPercentile!!.minPercentile,
                                enhanceStepConfig.linearPercentile!!.maxPercentile,
                                it.crop(enhanceConfig.measure.x, enhanceConfig.measure.y, enhanceConfig.measure.width, enhanceConfig.measure.height).histogram()
                            )
                        } else {
                            it.stretchLinearPercentile(
                                enhanceStepConfig.linearPercentile!!.minPercentile,
                                enhanceStepConfig.linearPercentile!!.maxPercentile
                            )
                        }
                    }

                    EnhanceStepType.RemoveBackground -> {
                        val config = enhanceStepConfig.removeBackground!!
                        when (config.method) {
                            BackgroundMethod.Interpolate -> {
                                val fixPoints = getFixPoints(it, config.fixPoints)
                                val fixPointValues = it.getFixPointValues(fixPoints, config.medianRadius)
                                val background = it.interpolate(fixPointValues, power = config.power)
                                it - background + config.offset
                            }
                            BackgroundMethod.Polynomial -> {
                                val customPoints = if (config.fixPoints.type == FixPointType.Custom) getFixPoints(it, config.fixPoints) else null
                                it.removePolynomialBackground(config.degree, config.sampleGrid, config.medianRadius, config.kappa, config.offset, customPoints)
                            }
                        }
                    }

                    EnhanceStepType.AutoStretch -> {
                        it.stretchAutoSTF(
                            enhanceStepConfig.autoStretch!!.shadowClipping,
                            enhanceStepConfig.autoStretch!!.targetBackground,
                            enhanceStepConfig.autoStretch!!.perChannel,
                        )
                    }

                    EnhanceStepType.Whitebalance -> {
                        val whitebalance = enhanceStepConfig.whitebalance!!
                        // The applyWhitebalance* functions work in place: never modify the step input,
                        // it may be shared with other branches, the source registry or highDynamicRange.
                        when (whitebalance.type) {
                            WhitebalanceType.Global -> copyImage(it).also { result ->
                                result.applyWhitebalanceGlobal(whitebalance.valueRangeMin, whitebalance.valueRangeMax)
                            }
                            WhitebalanceType.Local -> copyImage(it).also { result ->
                                result.applyWhitebalanceLocal(getFixPoints(result, whitebalance.fixPoints), whitebalance.localMedianRadius)
                            }
                            WhitebalanceType.Custom -> copyImage(it).also { result ->
                                result.applyWhitebalanceCustom(whitebalance.customRed, whitebalance.customGreen, whitebalance.customBlue)
                            }
                            WhitebalanceType.Stars -> it.calibrateStarColors(
                                StarColorSettings(
                                    minStars = whitebalance.minStars,
                                    starSigma = whitebalance.starSigma,
                                    apertureRadius = whitebalance.starApertureRadius,
                                    saturationLimit = whitebalance.valueRangeMax,
                                )
                            )
                            // the plate solution has the geometry of the step input
                            WhitebalanceType.Catalog -> it.calibrateCatalogColors(
                                wcs,
                                colorStarCatalogProvider(),
                                CatalogColorSettings(
                                    minStars = whitebalance.minStars,
                                    starSigma = whitebalance.starSigma,
                                    apertureRadius = whitebalance.starApertureRadius,
                                    saturationLimit = whitebalance.valueRangeMax,
                                    minMagnitude = whitebalance.catalogMinMagnitude,
                                    maxMagnitude = whitebalance.catalogMaxMagnitude,
                                    matchRadius = whitebalance.catalogMatchRadius,
                                    clippingSigma = whitebalance.catalogClippingSigma,
                                ),
                                wcsMissingReason,
                            )
                        }
                    }

                    EnhanceStepType.RemoveGreenNoise -> {
                        it.removeGreenNoise(enhanceStepConfig.removeGreenNoise!!.amount)
                    }

                    EnhanceStepType.Saturation -> {
                        it.adjustSaturation(enhanceStepConfig.saturation!!.factor)
                    }

                    EnhanceStepType.TargetStretch -> {
                        val cfg = enhanceStepConfig.targetStretch!!
                        val result = it.stretchToTarget(
                            cfg.targetBackground ?: cfg.look.targetBackground,
                            cfg.targetHighlight ?: cfg.look.targetHighlight,
                            cfg.shadowClipping,
                            cfg.highlightPercentile,
                        )
                        Log.info("  Stretch: asinh strength %.1f, midtones %.4f".format(Locale.ROOT, result.asinhStrength, result.midtones))
                        result.image
                    }

                    EnhanceStepType.Sigmoid -> {
                        it.stretchSigmoidLike(enhanceStepConfig.sigmoid!!.midpoint, enhanceStepConfig.sigmoid!!.strength)
                    }

                    EnhanceStepType.ArcSinh -> {
                        it.stretchAsinh(enhanceStepConfig.arcsinh!!.beta)
                    }

                    EnhanceStepType.GHS -> {
                        val cfg = enhanceStepConfig.generalizedHyperbolicStretch!!
                        it.stretchGHS(cfg.D, cfg.b, cfg.SP, cfg.LP, cfg.HP)
                    }

                    EnhanceStepType.Blur -> {
                        (it * (1.0 - enhanceStepConfig.blur!!.strength)) + (it.gaussianBlur3Filter() * enhanceStepConfig.blur!!.strength)
                    }

                    EnhanceStepType.Sharpen -> {
                        it.sharpenFilter() * enhanceStepConfig.sharpen!!.strength + it * (1.0 - enhanceStepConfig.sharpen!!.strength)
                    }

                    EnhanceStepType.UnsharpMask -> {
                        it.unsharpMaskFilter(enhanceStepConfig.unsharpMask!!.radius, enhanceStepConfig.unsharpMask!!.strength)
                    }

                    EnhanceStepType.ReduceNoise -> {
                        val thresholdingFunc: (Double, Double) -> Double = when (enhanceStepConfig.reduceNoise!!.thresholding) {
                            Thresholding.Hard -> { v, threshold -> thresholdHard(v, threshold) }
                            Thresholding.Soft -> { v, threshold -> thresholdSoft(v, threshold) }
                            Thresholding.Sigmoid -> { v, threshold -> thresholdSigmoid(v, threshold) }
                            Thresholding.SigmoidLike -> { v, threshold -> thresholdSigmoidLike(v, threshold) }
                        }
                        when (enhanceStepConfig.reduceNoise!!.algorithm) {
                            NoiseReductionAlgorithm.MultiScaleMedianOverAllChannels ->
                                it.reduceNoiseUsingMultiScaleMedianTransformOverAllChannels(enhanceStepConfig.reduceNoise!!.thresholds, thresholdingFunc)
                            NoiseReductionAlgorithm.MultiScaleMedianOverGrayChannel ->
                                it.reduceNoiseUsingMultiScaleMedianTransformOverGrayChannel(enhanceStepConfig.reduceNoise!!.thresholds, thresholdingFunc)
                        }
                    }

                    EnhanceStepType.TGVDenoise -> {
                        val cfg = enhanceStepConfig.tgvDenoise!!
                        it.tgvDenoise(cfg.lambda, cfg.alpha0, cfg.alpha1, cfg.iterations)
                    }

                    EnhanceStepType.HighDynamicRange -> {
                        applyHdrLevels(
                            combineHighDynamicRange(hdrSourceImages, enhanceStepConfig.highDynamicRange!!),
                            enhanceStepConfig.highDynamicRange!!,
                        )
                    }

                    EnhanceStepType.CosmeticCorrection -> {
                        it.cosmeticCorrect(enhanceStepConfig.cosmeticCorrection!!)
                    }

                    EnhanceStepType.Deconvolve -> {
                        when (enhanceStepConfig.deconvolve!!.algorithm) {
                            DeconvolutionAlgorithm.RichardsonLucy -> it.richardsonLucyDeconvolution(
                                enhanceStepConfig.deconvolve!!.psfSigma,
                                enhanceStepConfig.deconvolve!!.iterations
                            )
                            DeconvolutionAlgorithm.Wiener -> it.wienerDeconvolution(
                                enhanceStepConfig.deconvolve!!.psfSigma,
                                enhanceStepConfig.deconvolve!!.iterations,
                                    enhanceStepConfig.deconvolve!!.noiseLevel
                            )
                        }
                    }

                    EnhanceStepType.ExtractStars -> {
                        val cfg = enhanceStepConfig.extractStars!!
                        val subCacheDir = cacheDir.resolve("step_${stepIndex}_ExtractStars")
                        processExtractStars(it, cfg, formatConfig, enhanceConfig, subCacheDir, dirty, sourceRegistry)
                    }

                    EnhanceStepType.RemoveStars -> {
                        val cfg = enhanceStepConfig.removeStars!!
                        val starsYamlFile = workingDirectory.resolve(config.align.alignedOutputDirectory).resolve("stars.yaml")
                        val stars = loadOrFindStars(starsYamlFile, it, config.align)
                        val starImage = copyOnlyStars(it, stars, cfg.factor)
                        val background = it - starImage
                        inpaintStars(background, stars, cfg.factor, cfg.inpaint)
                    }

                    EnhanceStepType.Decompose -> {
                        val cfg = enhanceStepConfig.decompose!!
                        val subCacheDir = cacheDir.resolve("step_${stepIndex}_Decompose")
                        processDecompose(it, cfg, formatConfig, enhanceConfig, subCacheDir, dirty, sourceRegistry)
                    }

                    EnhanceStepType.CompositeChannels -> {
                        val cfg = enhanceStepConfig.compositeChannels!!
                        val redMatrix = extractSingleChannelMatrix(sourceRegistry[cfg.red] ?: error("Source '${cfg.red}' not found in registry"))
                        val greenMatrix = extractSingleChannelMatrix(sourceRegistry[cfg.green] ?: error("Source '${cfg.green}' not found in registry"))
                        val blueMatrix = extractSingleChannelMatrix(sourceRegistry[cfg.blue] ?: error("Source '${cfg.blue}' not found in registry"))
                        MatrixImage(redMatrix, greenMatrix, blueMatrix)
                    }

                    EnhanceStepType.MergeWith -> {
                        val cfg = enhanceStepConfig.mergeWith!!
                        val otherImage = registeredImage(cfg.image, sourceRegistry, enhanceConfig, formatConfig)
                        when (cfg.method) {
                            MergeMethod.Hdr -> highDynamicRange(listOf({ it }, { otherImage }))
                            MergeMethod.Screen -> {
                                require(it.width == otherImage.width && it.height == otherImage.height) { "Source '${cfg.image}' has the size ${otherImage.width}x${otherImage.height}, but the image is ${it.width}x${it.height}" }
                                (it + otherImage - it * otherImage).onEach { v -> clamp(v, 0.0, 1.0) }
                            }
                            MergeMethod.Add -> {
                                require(it.width == otherImage.width && it.height == otherImage.height) { "Source '${cfg.image}' has the size ${otherImage.width}x${otherImage.height}, but the image is ${it.width}x${it.height}" }
                                (it + otherImage).onEach { v -> clamp(v, 0.0, 1.0) }
                            }
                        }
                    }

                    EnhanceStepType.StackSources -> {
                        val cfg = enhanceStepConfig.stackSources!!
                        val sourceImages = cfg.images.map { name ->
                            sourceRegistry[name] ?: error("Source '$name' not found in registry")
                        }
                        val weights = cfg.weights?.takeIf {
                            cfg.algorithm.supportsWeights.also { supported ->
                                if (!supported) Log.info("WARNING: stackSources.weights are ignored, algorithm ${cfg.algorithm} does not support weights")
                            }
                        }
                        require(weights == null || weights.size == sourceImages.size) {
                            "stackSources.weights needs one weight for each of the ${sourceImages.size} images, but has ${weights?.size}"
                        }
                        val suppliers = sourceImages.map { img -> { img } }
                        val result = stack(suppliers, CoreStackConfig(algorithm = cfg.algorithm, weights = weights))
                        if (cfg.outputName != null) {
                            sourceRegistry[cfg.outputName!!] = result
                        }
                        result
                    }

                    EnhanceStepType.MaskedProcess -> {
                        val cfg = enhanceStepConfig.maskedProcess!!
                        val subCacheDir = cacheDir.resolve("step_${stepIndex}_MaskedProcess")
                        processMaskedProcess(it, cfg, formatConfig, enhanceConfig, subCacheDir, dirty, sourceRegistry)
                    }

                    EnhanceStepType.Quantize -> {
                        val levels = enhanceStepConfig.quantize!!.levels.toDouble()
                        it.onEach { v -> floor(v * levels) / levels }
                    }

                    EnhanceStepType.Edge -> {
                        val cfg = enhanceStepConfig.edge!!
                        val edgeImage = when (cfg.algorithm) {
                            EdgeAlgorithm.Sobel -> it.sobelFilter()
                            EdgeAlgorithm.Sobel3 -> it.sobel3Filter()
                            EdgeAlgorithm.Sobel5 -> it.sobel5Filter()
                            EdgeAlgorithm.Laplacian -> it.laplacianFilter()
                            EdgeAlgorithm.EdgeStrong -> it.edgeDetectionStrongFilter()
                            EdgeAlgorithm.EdgeCross -> it.edgeDetectionCrossFilter()
                            EdgeAlgorithm.EdgeDiagonal -> it.edgeDetectionDiagonalFilter()
                            EdgeAlgorithm.EdgeEnhancement -> it.edgeEnhancementFilter()
                        }
                        if (cfg.strength == 1.0) edgeImage
                        else edgeImage.onEach { v -> (v * cfg.strength).coerceIn(0.0, 1.0) }
                    }

                    EnhanceStepType.RemapChannels -> {
                        val cfg = enhanceStepConfig.remapChannels!!
                        val signals = cfg.signals.mapValues { (_, sc) ->
                            SignalSpec(
                                from = sc.from,
                                transform = sc.transform?.let { t ->
                                    SignalTransform(type = t.type, gamma = t.gamma, scale = t.scale, offset = t.offset, midpoint = t.midpoint, strength = t.strength)
                                },
                                expression = sc.expression,
                            )
                        }
                        val outputWeights = mapOf(
                            Channel.Red to cfg.red,
                            Channel.Green to cfg.green,
                            Channel.Blue to cfg.blue,
                        )
                        it.remapChannels(signals, outputWeights)
                    }
                }
                val stepResultImage = enhanceStepConfig.highlightProtection?.let { hp ->
                    it.stretchMasked(hp.threshold, rawResult)
                } ?: rawResult
                if (enhanceConfig.regionOfInterest.enabled) {
                    val roiImage = stepResultImage.crop(
                        enhanceConfig.regionOfInterest.x,
                        enhanceConfig.regionOfInterest.y,
                        enhanceConfig.regionOfInterest.width,
                        enhanceConfig.regionOfInterest.height
                    )
                    val roiImageFile = cacheDir.resolve("region_step_${stepIndex}_${type.name}.${formatConfig.outputImageExtension}")
                    ImageWriter.write(roiImage, roiImageFile)
                }
                stepResultImage
            }
            if (wcs != null) {
                val pixelTransform = enhanceStepPixelTransform(enhanceStepConfig, stepInputWidth, stepInputHeight, image.width, image.height)
                wcs = if (pixelTransform == null) {
                    Log.info("WARNING: Step $type changed the image size, the platesolve result can no longer be used")
                    wcsMissingReason = "the step $type changed the image geometry in an unknown way"
                    null
                } else if (pixelTransform == PixelTransform.IDENTITY) {
                    wcs
                } else {
                    wcs.transformPixels(pixelTransform, image.width, image.height)
                }
            }
            if (enhanceStepConfig.addToHighDynamicRange) {
                hdrSourceImages.add(image)
            }
        }
        return EnhanceResult(image, dirty, wcs)
    }

    /** Calculates the settings of an HDR chain with targets, when its first exposure is the next step. */
    private fun solveHdrTargets(image: Image, steps: MutableList<EnhanceStepConfig>, index: Int) {
        fun isExposure(step: EnhanceStepConfig) = step.enabled && step.addToHighDynamicRange
        if (!isExposure(steps[index]) || steps.subList(0, index).any { isExposure(it) }) return
        val end = (index until steps.size).firstOrNull { steps[it].enabled && steps[it].highDynamicRange != null } ?: return
        if (steps[end].highDynamicRange!!.skyTarget == null) return

        val solved = solveHdrChain(image, steps.subList(index, end + 1).toList())
        solved.forEachIndexed { offset, step -> steps[index + offset] = step }
        val autoStretch = solved.firstNotNullOf { it.autoStretch }
        val sigmoid = solved.firstNotNullOfOrNull { it.sigmoid }
        Log.info("HDR settings: autoStretch targetBackground %.3f".format(Locale.ROOT, autoStretch.targetBackground) +
                (sigmoid?.let { ", sigmoid midpoint %.3f".format(Locale.ROOT, it.midpoint) } ?: ""))
    }

    private data class EnhanceResult(val image: Image, val dirty: Boolean, val wcs: Map<String, String>?)

    private fun prepareImageForStarFinding(image: Image): Image = image.stretchAutoSTF()

    /**
     * Marks the pixels of an aligned frame that lie outside the transformed source frame as missing (NaN),
     * so that stacking ignores them instead of treating them as black.
     * Without a transform file (aligned by an older version) the image is returned unchanged.
     */
    private fun maskPixelsOutsideAlignedFrame(alignedImage: Image, alignedFile: File): Image {
        val transformFile = transformFileFor(alignedFile)
        if (!transformFile.exists()) return alignedImage
        val coverage = coverageMask(alignedImage.width, alignedImage.height, loadTransformMatrix(transformFile))
        return alignedImage.maskUncovered(coverage)
    }

    private fun copyImage(image: Image): Image =
        MatrixImage(image.width, image.height, image.channels) { channel, _, _ -> image[channel].copy() }

    private fun extractSingleChannelMatrix(image: Image): ch.obermuhlner.kimage.core.matrix.Matrix {
        return if (image.channels.contains(Channel.Gray)) {
            image[Channel.Gray]
        } else {
            val r = image[Channel.Red]
            val g = image[Channel.Green]
            val b = image[Channel.Blue]
            FloatMatrix(r.rows, r.cols) { row, col ->
                (0.2126 * r[row, col] + 0.7152 * g[row, col] + 0.0722 * b[row, col]).toFloat()
            }
        }
    }

    private fun loadOrFindStars(
        starsYamlFile: File,
        image: Image,
        alignConfig: AlignConfig,
    ): List<ch.obermuhlner.kimage.astro.align.Star> {
        if (starsYamlFile.exists()) {
            val yaml = Yaml()
            val list = starsYamlFile.inputStream().use { yaml.load<List<Map<String, Any>>>(it) }
            return list?.map { map ->
                ch.obermuhlner.kimage.astro.align.Star(
                    x = (map["x"] as Number).toDouble(),
                    y = (map["y"] as Number).toDouble(),
                    brightness = (map["brightness"] as Number).toDouble(),
                    fwhmX = (map["fwhmX"] as Number).toDouble(),
                    fwhmY = (map["fwhmY"] as Number).toDouble(),
                )
            } ?: emptyList()
        }
        // alignConfig.maxStars only limits the stars used for the alignment
        val found = findStars(prepareImageForStarFinding(image), alignConfig.starThreshold)
        val stars = withoutExtendedObjects(found)
        Log.info("Found ${stars.size} stars (ignored ${found.size - stars.size} detections that are too large or elongated)")
        return stars
    }



    private fun blendWithMask(insideImage: Image, outsideImage: Image, maskMatrix: ch.obermuhlner.kimage.core.matrix.Matrix): Image {
        val width = insideImage.width
        val height = insideImage.height
        val channels = insideImage.channels
        return MatrixImage(width, height, channels) { channel, rows, cols ->
            FloatMatrix(rows, cols) { row, col ->
                val m = maskMatrix[row, col].toFloat()
                val inside = insideImage[channel][row, col].toFloat()
                val outside = outsideImage[channel][row, col].toFloat()
                (inside * m + outside * (1f - m)).coerceIn(0f, 1f)
            }
        }
    }

    /** File that keeps a registered image, so that it is available again when a later run skips the cached step that created it. */
    private fun registryFile(enhanceConfig: EnhanceConfig, formatConfig: FormatConfig, name: String): File =
        workingDirectory.resolve(enhanceConfig.enhancedOutputDirectory).resolve("registry").resolve("$name.${formatConfig.outputImageExtension}")

    private fun registeredImage(name: String, sourceRegistry: MutableMap<String, Image>, enhanceConfig: EnhanceConfig, formatConfig: FormatConfig): Image {
        sourceRegistry[name]?.let { return it }
        val file = registryFile(enhanceConfig, formatConfig, name)
        if (file.exists()) {
            return ImageReader.read(file).also { sourceRegistry[name] = it }
        }
        error("Source '$name' not found in registry")
    }

    private fun processExtractStars(
        image: Image,
        cfg: ExtractStarsConfig,
        formatConfig: FormatConfig,
        enhanceConfig: EnhanceConfig,
        subCacheDir: File,
        dirty: Boolean,
        sourceRegistry: MutableMap<String, Image>,
    ): Image {
        subCacheDir.mkdirs()

        val stars by lazy { findStars(image, cfg.starThreshold, cfg.channel) }

        val starMaskMatrix by lazy { buildStarMask(image, { stars }, cfg) }

        val (starImage, backgroundImage) = when (cfg.starImageAlgorithm) {
            StarImageAlgorithm.StarNet -> {
                val remover = StarNetStarRemover(cfg.starnetExecutable ?: StarNetStarRemover.DEFAULT_EXECUTABLE, cfg.starnetStride, starNetRunner)
                val starless = elapsed("  Removing stars with StarNet++") { remover.removeStars(image, cfg.starnetStretch) }.onEach { clamp(it, 0.0, 1.0) }
                (image - starless).onEach { clamp(it, 0.0, 1.0) } to starless
            }
            StarImageAlgorithm.Copy -> {
                val s = copyOnlyStars(image, stars, cfg.factor)
                s to (image - s)
            }
            StarImageAlgorithm.Subtract -> {
                val bg = inpaintStars(image, stars, cfg.factor, cfg.inpaint)
                (image - bg) to bg
            }
            StarImageAlgorithm.SoftMaskedMultiply -> {
                val s = image * MatrixImage(starMaskMatrix)
                val bg = image - s
                s to bg
            }
        }

        val starsCacheDir = subCacheDir.resolve(cfg.starsBranch.name.ifEmpty { "stars" })
        val backgroundCacheDir = subCacheDir.resolve(cfg.backgroundBranch.name.ifEmpty { "background" })
        starsCacheDir.mkdirs()
        backgroundCacheDir.mkdirs()

        // Write the initial separated star and background images to cache for inspection
        elapsed("  Writing initial star image") {
            ImageWriter.write(starImage, starsCacheDir.resolve("step_0.${formatConfig.outputImageExtension}"))
        }
        elapsed("  Writing initial background image") {
            ImageWriter.write(backgroundImage, backgroundCacheDir.resolve("step_0.${formatConfig.outputImageExtension}"))
        }

        val processedStars = processEnhanceSteps(starImage, dirty, cfg.starsBranch.steps, formatConfig, enhanceConfig, starsCacheDir, sourceRegistry).image
        val processedBackground = processEnhanceSteps(backgroundImage, dirty, cfg.backgroundBranch.steps, formatConfig, enhanceConfig, backgroundCacheDir, sourceRegistry).image

        if (cfg.starsOutputName != null) {
            sourceRegistry[cfg.starsOutputName!!] = processedStars
            val file = registryFile(enhanceConfig, formatConfig, cfg.starsOutputName!!)
            file.parentFile.mkdirs()
            ImageWriter.write(processedStars, file)
        }

        return when (cfg.mergeAlgorithm) {
            MergeAlgorithm.LinearSoftBlend -> blendWithMask(processedStars, processedBackground, starMaskMatrix)
            MergeAlgorithm.AdditiveMerge -> (processedBackground + processedStars).onEach { clamp(it, 0.0, 1.0) }
            MergeAlgorithm.None -> processedBackground
        }
    }

    private fun processDecompose(
        image: Image,
        cfg: DecomposeConfig,
        formatConfig: FormatConfig,
        enhanceConfig: EnhanceConfig,
        subCacheDir: File,
        dirty: Boolean,
        sourceRegistry: MutableMap<String, Image>,
    ): Image {
        subCacheDir.mkdirs()
        return when (cfg.mode) {
            DecomposeMode.LRGB -> {
                val luminanceMatrix = image[Channel.Gray]
                val luminanceImage = MatrixImage(luminanceMatrix)

                val processedLuminance = if (cfg.luminance != null) {
                    val lCacheDir = subCacheDir.resolve(cfg.luminance!!.name.ifEmpty { "luminance" })
                    lCacheDir.mkdirs()
                    processEnhanceSteps(luminanceImage, dirty, cfg.luminance!!.steps, formatConfig, enhanceConfig, lCacheDir, sourceRegistry).image
                } else {
                    luminanceImage
                }

                val processedColor = if (cfg.color != null) {
                    val cCacheDir = subCacheDir.resolve(cfg.color!!.name.ifEmpty { "color" })
                    cCacheDir.mkdirs()
                    processEnhanceSteps(image, dirty, cfg.color!!.steps, formatConfig, enhanceConfig, cCacheDir, sourceRegistry).image
                } else {
                    image
                }

                processedColor.replaceBrightness(processedLuminance, 1.0, Channel.Gray)
            }

            DecomposeMode.RGB -> {
                fun processBranch(branch: BranchConfig?, channelMatrix: ch.obermuhlner.kimage.core.matrix.Matrix, branchName: String): ch.obermuhlner.kimage.core.matrix.Matrix {
                    if (branch == null) return channelMatrix
                    val branchCacheDir = subCacheDir.resolve(branch.name.ifEmpty { branchName })
                    branchCacheDir.mkdirs()
                    val channelImage = MatrixImage(channelMatrix)
                    val processed = processEnhanceSteps(channelImage, dirty, branch.steps, formatConfig, enhanceConfig, branchCacheDir, sourceRegistry).image
                    return processed[Channel.Gray]
                }
                val redResult = processBranch(cfg.red, image[Channel.Red], "red")
                val greenResult = processBranch(cfg.green, image[Channel.Green], "green")
                val blueResult = processBranch(cfg.blue, image[Channel.Blue], "blue")
                MatrixImage(redResult, greenResult, blueResult)
            }

            DecomposeMode.HSB -> {
                fun processBranch(branch: BranchConfig?, channelMatrix: ch.obermuhlner.kimage.core.matrix.Matrix, branchName: String): ch.obermuhlner.kimage.core.matrix.Matrix {
                    if (branch == null) return channelMatrix
                    val branchCacheDir = subCacheDir.resolve(branch.name.ifEmpty { branchName })
                    branchCacheDir.mkdirs()
                    val channelImage = MatrixImage(channelMatrix)
                    val processed = processEnhanceSteps(channelImage, dirty, branch.steps, formatConfig, enhanceConfig, branchCacheDir, sourceRegistry).image
                    return processed[Channel.Gray]
                }
                val hueResult = processBranch(cfg.hue, image[Channel.Hue], "hue")
                val saturationResult = processBranch(cfg.saturation, image[Channel.Saturation], "saturation")
                val brightnessResult = processBranch(cfg.brightness, image[Channel.Brightness], "brightness")
                val hsbImage = MatrixImage(
                    image.width, image.height,
                    Channel.Hue to hueResult,
                    Channel.Saturation to saturationResult,
                    Channel.Brightness to brightnessResult,
                )
                MatrixImage(
                    image.width, image.height,
                    Channel.Red to hsbImage[Channel.Red],
                    Channel.Green to hsbImage[Channel.Green],
                    Channel.Blue to hsbImage[Channel.Blue],
                )
            }
        }
    }

    private fun processMaskedProcess(
        image: Image,
        cfg: MaskedProcessConfig,
        formatConfig: FormatConfig,
        enhanceConfig: EnhanceConfig,
        subCacheDir: File,
        dirty: Boolean,
        sourceRegistry: MutableMap<String, Image>,
    ): Image {
        subCacheDir.mkdirs()

        val maskMatrix = when (cfg.mask.source) {
            MaskSource.Stars -> {
                val starsYamlFile = workingDirectory.resolve(config.align.alignedOutputDirectory).resolve("stars.yaml")
                val stars = loadOrFindStars(starsYamlFile, image, config.align)
                buildStarMask(image, { stars }, ExtractStarsConfig(factor = cfg.mask.factor, softMaskBlurRadius = cfg.mask.blur))
            }
            MaskSource.Luminance -> {
                val threshold = cfg.mask.threshold
                val blur = cfg.mask.blur
                val binaryMatrix = FloatMatrix(image.height, image.width) { row, col ->
                    if (image[Channel.Gray][row, col] >= threshold) 1f else 0f
                }
                val binaryImage = MatrixImage(binaryMatrix)
                val blurred = if (blur > 0) binaryImage.gaussianBlurFilter(blur) else binaryImage
                blurred[Channel.Red]
            }
            MaskSource.File -> {
                val maskFile = File(cfg.mask.maskFile ?: error("maskFile must be set for MaskSource.File"))
                val loadedMask = ImageReader.read(maskFile)
                loadedMask[Channel.Gray]
            }
            MaskSource.Platesolve -> {
                val objName = cfg.mask.objectName ?: error("objectName must be set for MaskSource.Platesolve")
                val dso = DeepSkyObjects.name(objName) ?: error("Unknown deep sky object: $objName")
                FloatMatrix(image.height, image.width) { _, _ -> 0f }
            }
        }

        val insideCacheDir = subCacheDir.resolve(cfg.insideMask.name.ifEmpty { "inside" })
        val outsideCacheDir = subCacheDir.resolve(cfg.outsideMask.name.ifEmpty { "outside" })
        insideCacheDir.mkdirs()
        outsideCacheDir.mkdirs()

        val processedInside = processEnhanceSteps(image, dirty, cfg.insideMask.steps, formatConfig, enhanceConfig, insideCacheDir, sourceRegistry).image
        val processedOutside = processEnhanceSteps(image, dirty, cfg.outsideMask.steps, formatConfig, enhanceConfig, outsideCacheDir, sourceRegistry).image

        return blendWithMask(processedInside, processedOutside, maskMatrix)
    }

    private fun processOutput(
        image: Image,
        infoTokens: Map<String, String>,
        outputConfig: OutputFormatConfig
    ): Image {
        val currentDir = workingDirectory

        currentDir.resolve(outputConfig.outputDirectory).mkdirs()

        val outputName = outputConfig.outputName.replaceTokens(infoTokens)
        for (finalOutputImageExtension in outputConfig.outputImageExtensions) {
            val enhancedFile = currentDir.resolve(outputConfig.outputDirectory)
                .resolve("$outputName.$finalOutputImageExtension")
            Log.info("Writing $enhancedFile")
            ImageWriter.write(image, enhancedFile)
            writtenOutputs.record(enhancedFile, infoTokens)
        }

        return image
    }

    fun processAnnotate(
        inputImage: Image,
        infoTokens: Map<String, String>,
        wcs: Map<String, String>?,
        annotateConfig: AnnotateConfig,
        outputConfig: OutputFormatConfig
    ): Image {
        if (!annotateConfig.enabled) return inputImage

        val currentDir = workingDirectory

        val annotateOutputDir = currentDir.resolve(annotateConfig.annotatedOutputDirectory)
        annotateOutputDir.mkdirs()

        var annotatedImage = inputImage

        annotatedImage = if (annotateConfig.decorate.enabled) {
            val annotateZoom = AnnotateZoom()
            annotateZoom.title = annotateConfig.decorate.title.replaceTokens(infoTokens)
            annotateZoom.subtitle = annotateConfig.decorate.subtitle.replaceTokens(infoTokens)
            annotateZoom.text = annotateConfig.decorate.text.replaceTokens(infoTokens)
            annotateZoom.setColorTheme(annotateConfig.decorate.colorTheme)
            annotateZoom.markerStyle = annotateConfig.decorate.markerStyle
            annotateZoom.markerLabelStyle = annotateConfig.decorate.markerLabelStyle
            annotateZoom.magnitude = Optional.ofNullable(config.annotate.decorate.platesolveMarkers.magnitude)
            annotateZoom.minObjectSize = config.annotate.decorate.platesolveMarkers.minObjectSize
            annotateZoom.whiteList = Optional.ofNullable(config.annotate.decorate.platesolveMarkers.whiteList)
            annotateZoom.blackList = Optional.ofNullable(config.annotate.decorate.platesolveMarkers.blackList)
            annotateZoom.grid = annotateConfig.decorate.grid || annotateConfig.decorate.coordinates.grid
            annotateZoom.gridSpacing = annotateConfig.decorate.coordinates.spacing
            annotateZoom.ticks = annotateConfig.decorate.coordinates.ticks
            annotateZoom.labels = annotateConfig.decorate.coordinates.labels
            annotateZoom.scaleBar = annotateConfig.decorate.coordinates.scaleBar
            annotateZoom.scaleBarLength = annotateConfig.decorate.coordinates.scaleBarLength
            annotateZoom.scaleBarPosition = annotateConfig.decorate.coordinates.scaleBarPosition
            for (markerConfig in annotateConfig.decorate.markers) {
                annotateZoom.addMarker(Marker(
                    markerConfig.name,
                    markerConfig.x,
                    markerConfig.y,
                    markerConfig.size,
                    markerConfig.info1,
                    markerConfig.info2
                ))
            }
            val wcsConverter = wcs?.let { WCSConverter(it) }

            if (wcsConverter != null && config.annotate.decorate.platesolveMarkers.enabled) {
                annotateZoom.addPlatesolve(inputImage, wcsConverter)
            }
            annotateZoom.annotate(annotatedImage, wcsConverter)
        } else {
            annotatedImage
        }

        annotatedImage = if (annotateConfig.draw.enabled) {
            val drawConfig = annotateConfig.draw
            graphics(
                annotatedImage,
                drawConfig.margin.top,
                drawConfig.margin.left,
                drawConfig.margin.bottom,
                drawConfig.margin.right
            ) { graphics2D, width, height, _, _ ->
                for (drawStepIndex in drawConfig.steps.indices) {
                    val drawStepConfig = drawConfig.steps[drawStepIndex]

                    when (drawStepConfig.type) {
                        DrawStepType.Color -> {
                            val colorConfig = drawStepConfig.color!!
                            graphics2D.color = java.awt.Color(colorConfig.color.toInt(16))
                        }

                        DrawStepType.Stroke -> {
                            val strokeConfig = drawStepConfig.stroke!!
                            graphics2D.stroke = java.awt.BasicStroke(strokeConfig.width)
                        }

                        DrawStepType.FontSize -> {
                            val fontSizeConfig = drawStepConfig.fontSize!!
                            graphics2D.font = graphics2D.font.deriveFont(fontSizeConfig.size)
                        }

                        DrawStepType.Line -> {
                            val lineConfig = drawStepConfig.line!!
                            graphics2D.drawLine(lineConfig.x1, lineConfig.y1, lineConfig.x2, lineConfig.y2)
                        }

                        DrawStepType.Rectangle -> {
                            val rectangleConfig = drawStepConfig.rectangle!!
                            graphics2D.drawRect(rectangleConfig.x, rectangleConfig.y, rectangleConfig.width, rectangleConfig.height)
                        }

                        DrawStepType.Text -> {
                            val textConfig = drawStepConfig.text!!
                            val text = textConfig.text.replaceTokens(infoTokens)
                            graphics2D.drawString(text, textConfig.x, textConfig.y)
                        }
                    }
                }
            }
        } else {
            annotatedImage
        }

        val outputName = outputConfig.outputName.replaceTokens(infoTokens)
        for (finalOutputImageExtension in outputConfig.outputImageExtensions) {
            val annotatedFile = currentDir.resolve(annotateConfig.annotatedOutputDirectory)
                .resolve("$outputName.$finalOutputImageExtension")
            Log.info("Writing $annotatedFile")
            ImageWriter.write(annotatedImage, annotatedFile)
            writtenOutputs.record(annotatedFile, infoTokens)
        }
        if (wcs != null) {
            val annotatedWcsFile = currentDir.resolve(annotateConfig.annotatedOutputDirectory).resolve("$outputName.wcs")
            Log.info("Writing $annotatedWcsFile")
            writeWcs(wcs, annotatedWcsFile)
        }

        return annotatedImage
    }

    private fun String.replaceTokens(tokenValues: Map<String, String>): String {
        val tokenRegex = Regex("\\{(\\w+)}")
        return this.replace(tokenRegex) { match ->
            val key = match.groupValues[1]
            tokenValues[key] ?: ""
        }
    }

    private fun debayerImageIfConfigured(image: Image, debayerConfig: DebayerConfig): Image {
        return if (debayerConfig.enabled) {
            val badPixels = if (debayerConfig.cleanupBadPixels) {
                val mosaic = image[Channel.Red]
                val badPixels = mosaic.findBayerBadPixels(
                    minSigma = debayerConfig.badPixelMinSigma,
                    gradientThresholdFactor = debayerConfig.badPixelGradientThresholdFactor,
                    steepCountThresholdFactor = debayerConfig.badPixelSteepCountThresholdFactor,
                )
                Log.info("Found ${badPixels.size} bad pixels")
                badPixels
            } else {
                emptySet()
            }
            image.debayer(debayerConfig.bayerPattern, interpolation = debayerConfig.interpolation, badpixelCoords = badPixels)
        } else {
            image
        }
    }

    private fun getFixPoints(image: Image, fixPointsConfig: FixPointsConfig): List<PointXY> {
        return when (fixPointsConfig.type) {
            FixPointType.Grid -> image.createFixPointGrid(fixPointsConfig.gridSize)
            FixPointType.FourCorners -> image.createFixPointFourCorners(fixPointsConfig.borderDistance)
            FixPointType.EightCorners -> image.createFixPointEightCorners(fixPointsConfig.borderDistance)
            FixPointType.Custom -> fixPointsConfig.customPoints.map { PointXY(it.x, it.y)}
        }
    }

    private fun resolvedTarget(target: TargetConfig): TargetConfig {
        val resolved = target.copy()

        if (resolved.ra == null && resolved.dec == null) {
            val name = target.name
            if (name != null) {
                val ngc = DeepSkyObjects.name(name)
                if (ngc != null) {
                    resolved.ra = ngc.ra
                    resolved.dec = ngc.dec
                }
            }
        }

        return resolved
    }

    private fun writeWcs(wcs: Map<String, String>, file: File) {
        file.parentFile?.mkdirs()
        file.writeText(wcs.entries.joinToString("") { (key, value) -> "${key.padEnd(8)}= $value\n" })
    }

    private fun transformFileFor(imageFile: File): File =
        imageFile.resolveSibling("${imageFile.nameWithoutExtension}.transform")

    private fun saveTransformMatrix(transform: ch.obermuhlner.kimage.core.matrix.Matrix, file: File) {
        val sb = StringBuilder()
        for (row in 0 until transform.rows) {
            sb.append((0 until transform.cols).joinToString(" ") { col -> transform[row, col].toString() })
            sb.append("\n")
        }
        writeAtomically(file) { it.writeText(sb.toString()) }
    }

    private fun loadTransformMatrix(file: File): ch.obermuhlner.kimage.core.matrix.Matrix {
        val lines = file.readLines().filter { it.isNotBlank() }
        val values = lines.map { line -> line.trim().split(" ").map { it.toDouble() } }
        val rows = values.size
        val cols = values[0].size
        return DoubleMatrix(rows, cols) { row, col -> values[row][col] }
    }

    private fun executeCommand(vararg arguments: String): String {
        val process = ProcessBuilder(*arguments)
            .redirectErrorStream(true)
            .start()

        val output = process.inputStream.bufferedReader().readText()
        val exitCode = process.waitFor()
        if (exitCode != 0) {
            Log.info("WARNING: Command '${arguments[0]}' exited with code $exitCode")
        }

        return output
    }
}

fun raToString(raDegrees: Double): String {
    val totalHours = raDegrees / 15.0
    val hours = floor(totalHours).toInt()
    val minutes = floor((totalHours - hours) * 60).toInt()
    val seconds = (totalHours * 3600) - (hours * 3600) - (minutes * 60)
    return String.format("%02dh %02dm %05.2fs", hours, minutes, seconds)
}

fun decToString(decDegrees: Double): String {
    val sign = if (decDegrees >= 0) "+" else "-"
    val absDeg = abs(decDegrees)
    val degrees = floor(absDeg).toInt()
    val minutes = floor((absDeg - degrees) * 60).toInt()
    val seconds = (absDeg * 3600) - (degrees * 3600) - (minutes * 60)
    return String.format("%s%02d° %02d' %05.2f\"", sign, degrees, minutes, seconds)
}

