package ch.obermuhlner.kimage.core.image.remap

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.matrix.FloatMatrix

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
