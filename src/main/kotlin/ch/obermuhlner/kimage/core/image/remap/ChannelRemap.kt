package ch.obermuhlner.kimage.core.image.remap

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix
import kotlin.math.asinh
import kotlin.math.exp
import kotlin.math.pow

data class SignalSpec(
    val from: Map<String, Double>,
    val transform: SignalTransform? = null,
)

data class SignalTransform(
    val type: String = "",
    val gamma: Double = 1.0,
    val scale: Double = 1.0,
    val offset: Double = 0.0,
    val midpoint: Double = 0.5,
    val strength: Double = 5.0,
)

fun Image.remapChannels(
    redFromRed: Double = 1.0,
    redFromGreen: Double = 0.0,
    redFromBlue: Double = 0.0,
    greenFromRed: Double = 0.0,
    greenFromGreen: Double = 1.0,
    greenFromBlue: Double = 0.0,
    blueFromRed: Double = 0.0,
    blueFromGreen: Double = 0.0,
    blueFromBlue: Double = 1.0,
): Image {
    val redIn = this[Channel.Red]
    val greenIn = this[Channel.Green]
    val blueIn = this[Channel.Blue]

    val redOut = FloatMatrix(redIn.rows, redIn.cols) { row, col ->
        (redIn[row, col] * redFromRed + greenIn[row, col] * redFromGreen + blueIn[row, col] * redFromBlue)
            .coerceIn(0.0, 1.0).toFloat()
    }
    val greenOut = FloatMatrix(greenIn.rows, greenIn.cols) { row, col ->
        (redIn[row, col] * greenFromRed + greenIn[row, col] * greenFromGreen + blueIn[row, col] * greenFromBlue)
            .coerceIn(0.0, 1.0).toFloat()
    }
    val blueOut = FloatMatrix(blueIn.rows, blueIn.cols) { row, col ->
        (redIn[row, col] * blueFromRed + greenIn[row, col] * blueFromGreen + blueIn[row, col] * blueFromBlue)
            .coerceIn(0.0, 1.0).toFloat()
    }

    return MatrixImage(redOut, greenOut, blueOut)
}

fun Image.remapChannels(
    signals: Map<String, SignalSpec>,
    outputWeights: Map<Channel, Map<String, Double>>,
): Image {
    val rawChannelNames = setOf("red", "green", "blue")

    for ((signalName, spec) in signals) {
        for (key in spec.from.keys) {
            if (key !in rawChannelNames) {
                throw IllegalArgumentException("Unknown raw channel name '$key' in signal '$signalName'")
            }
        }
    }
    val validSourceNames = rawChannelNames + signals.keys
    for ((channel, weights) in outputWeights) {
        for (key in weights.keys) {
            if (key !in validSourceNames) {
                throw IllegalArgumentException("Unknown source name '$key' in output channel '$channel'")
            }
        }
    }

    val redIn = this[Channel.Red]
    val greenIn = this[Channel.Green]
    val blueIn = this[Channel.Blue]

    val rawMatrices = mapOf("red" to redIn, "green" to greenIn, "blue" to blueIn)

    val signalMatrices: Map<String, FloatMatrix> = signals.mapValues { (_, spec) ->
        FloatMatrix(redIn.rows, redIn.cols) { row, col ->
            var v = spec.from.entries.sumOf { (ch, w) -> rawMatrices[ch]!![row, col] * w }
            if (spec.transform != null) {
                v = when (spec.transform.type) {
                    "power" -> v.pow(spec.transform.gamma)
                    "linear" -> spec.transform.scale * v + spec.transform.offset
                    "sigmoid" -> 1.0 / (1.0 + exp(-spec.transform.strength * (v - spec.transform.midpoint)))
                    "asinh" -> if (spec.transform.scale == 0.0) v else asinh(spec.transform.scale * v) / asinh(spec.transform.scale)
                    else -> v
                }
            }
            v.coerceIn(0.0, 1.0).toFloat()
        }
    }

    fun buildOutput(channel: Channel, rawFallbackKey: String): FloatMatrix {
        val weights = outputWeights[channel]
            ?: return FloatMatrix(redIn.rows, redIn.cols) { row, col ->
                rawMatrices[rawFallbackKey]!![row, col].toFloat()
            }
        return FloatMatrix(redIn.rows, redIn.cols) { row, col ->
            weights.entries.sumOf { (src, w) ->
                (rawMatrices[src]?.get(row, col) ?: signalMatrices[src]!!.get(row, col).toDouble()) * w
            }.coerceIn(0.0, 1.0).toFloat()
        }
    }

    return MatrixImage(
        buildOutput(Channel.Red, "red"),
        buildOutput(Channel.Green, "green"),
        buildOutput(Channel.Blue, "blue"),
    )
}
