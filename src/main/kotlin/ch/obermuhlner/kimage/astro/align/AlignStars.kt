package ch.obermuhlner.kimage.astro.align

import ch.obermuhlner.kimage.util.Log
import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.MatrixImage
import ch.obermuhlner.kimage.core.image.PointXY
import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.Matrix
import ch.obermuhlner.kimage.core.matrix.linearalgebra.invert
import ch.obermuhlner.kimage.core.matrix.values.MatrixXY
import ch.obermuhlner.kimage.core.matrix.values.asXY
import java.util.ArrayDeque
import kotlin.math.*
import kotlin.random.Random

data class Star(val x: Double, val y: Double, val brightness: Double, val fwhmX: Double, val fwhmY: Double) {
    val intX: Int get() = (x + 0.5).toInt()
    val intY: Int get() = (y + 0.5).toInt()
}

data class TriangleFeature(
    val indices: List<Int>,
    val angles: List<Double>,
    val orientation: Int
)

data class QuadFeature(
    val indices: List<Int>,
    val xC: Double,
    val yC: Double,
    val xD: Double,
    val yD: Double
)

fun selectUniformStars(stars: List<Star>, width: Double, height: Double, gridX: Int = 4, gridY: Int = 4, starsPerCell: Int = 5): List<Star> {
    if (stars.isEmpty()) return emptyList()

    val minX = stars.minOf { it.x }
    val maxX = stars.maxOf { it.x }
    val minY = stars.minOf { it.y }
    val maxY = stars.maxOf { it.y }

    val actualWidth = max(width, maxX - minX)
    val actualHeight = max(height, maxY - minY)
    val offsetX = if (width > 0) 0.0 else minX
    val offsetY = if (height > 0) 0.0 else minY

    val cellWidth = actualWidth / gridX
    val cellHeight = actualHeight / gridY
    val grid = Array(gridY) { Array(gridX) { mutableListOf<Star>() } }

    for (star in stars) {
        val gx = ((star.x - offsetX) / cellWidth).toInt().coerceIn(0, gridX - 1)
        val gy = ((star.y - offsetY) / cellHeight).toInt().coerceIn(0, gridY - 1)
        grid[gy][gx].add(star)
    }

    val selectedStars = mutableListOf<Star>()
    for (y in 0 until gridY) {
        for (x in 0 until gridX) {
            selectedStars.addAll(grid[y][x].sortedByDescending { it.brightness }.take(starsPerCell))
        }
    }

    return selectedStars.sortedByDescending { it.brightness }
}

fun findStars(image: Image, threshold: Double = 0.2, channel: Channel = Channel.Gray): List<Star> {
    val height = image.height
    val width = image.width

    val matrixXY = image[channel].asXY()
    val visited = Array(height) { BooleanArray(width) }
    // Bitmap avoids per-lookup PointXY allocations in the BFS hot path.
    val localMaximaBitmap = Array(height) { BooleanArray(width) }
    val localMaximaPositions = mutableListOf<PointXY>()

    for (y in 1 until height - 1) {
        for (x in 1 until width - 1) {
            val centerValue = matrixXY[x, y]
            if (centerValue >= threshold) {
                var isLocalMax = true
                loop@ for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val neighborValue = matrixXY[x + dx, y + dy]
                        // Canonical tie-breaking: among equal-valued pixels only the one
                        // earliest in scan order (smallest y, then smallest x) wins.
                        // This collapses flat/quantized regions to one local maximum each
                        // while still detecting real star peaks.
                        if (neighborValue > centerValue ||
                            (neighborValue == centerValue && (dy < 0 || (dy == 0 && dx < 0)))) {
                            isLocalMax = false
                            break@loop
                        }
                    }
                }
                if (isLocalMax) {
                    localMaximaBitmap[y][x] = true
                    localMaximaPositions.add(PointXY(x, y))
                }
            }
        }
    }

    val clusters = mutableListOf<List<PointXY>>()
    val labelMap = Array(height) { IntArray(width) { -1 } }
    var currentLabel = 0

    for ((x, y) in localMaximaPositions) {
        if (!visited[y][x]) {
            val queue = ArrayDeque<PointXY>()
            val cluster = mutableListOf<PointXY>()
            queue.add(PointXY(x, y))
            visited[y][x] = true

            while (queue.isNotEmpty()) {
                val (cx, cy) = queue.removeFirst()
                cluster.add(PointXY(cx, cy))
                labelMap[cy][cx] = currentLabel

                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val nx = cx + dx
                        val ny = cy + dy
                        if (nx in 0 until width && ny in 0 until height &&
                            !visited[ny][nx] && localMaximaBitmap[ny][nx]) {
                            visited[ny][nx] = true
                            queue.add(PointXY(nx, ny))
                        }
                    }
                }
            }
            clusters.add(cluster)
            currentLabel++
        }
    }

    val stars = clusters.map { cluster ->
        var sumX = 0.0
        var sumY = 0.0
        var totalBrightness = 0.0
        var maxBrightness = 0.0

        for ((x, y) in cluster) {
            val brightness = matrixXY[x, y]
            sumX += x * brightness
            sumY += y * brightness
            totalBrightness += brightness
            if (brightness > maxBrightness) {
                maxBrightness = brightness
            }
        }

        val centroidX = sumX / totalBrightness
        val centroidY = sumY / totalBrightness
        val averageBrightness = totalBrightness / cluster.size
        val halfMax = maxBrightness / 2.0

        var fwhmX = 0.0
        var currentX = centroidX.toInt()
        while (currentX < width && matrixXY[currentX, centroidY.toInt()] > halfMax) {
            currentX++
            fwhmX++
        }
        currentX = centroidX.toInt()
        while (currentX >= 0 && matrixXY[currentX, centroidY.toInt()] > halfMax) {
            currentX--
            fwhmX++
        }

        var fwhmY = 0.0
        var currentY = centroidY.toInt()
        while (currentY < height && matrixXY[centroidX.toInt(), currentY] > halfMax) {
            currentY++
            fwhmY++
        }
        currentY = centroidY.toInt()
        while (currentY >= 0 && matrixXY[centroidX.toInt(), currentY] > halfMax) {
            currentY--
            fwhmY++
        }

        val (subPixelX, subPixelY) = subPixelCentroid(matrixXY, width, height, centroidX.roundToInt(), centroidY.roundToInt())
        Star(subPixelX, subPixelY, averageBrightness, fwhmX, fwhmY)
    }

    return stars.sortedByDescending { it.brightness }
}

private const val CENTROID_MIN_RADIUS = 2
private const val CENTROID_MAX_RADIUS = 10
private const val CENTROID_MAX_ITERATIONS = 30
private const val CENTROID_CONVERGENCE = 1e-5

/**
 * Background subtracted, Gaussian windowed centroid around the peak pixel ([peakX], [peakY]).
 *
 * The Gaussian window width matches the measured half maximum width of the star, and the centroid is
 * iterated until it converges (the true center is a fixed point for symmetric star profiles).
 * The window weighting suppresses the noise of the outer pixels.
 * The background is the median of the ring just outside the window.
 */
private fun subPixelCentroid(matrixXY: MatrixXY, width: Int, height: Int, peakX: Int, peakY: Int): Pair<Double, Double> {
    val peakResult = Pair(peakX.toDouble(), peakY.toDouble())
    val initialBackground = ringMedian(matrixXY, width, height, peakX, peakY, CENTROID_MIN_RADIUS + 1) ?: return peakResult
    val peak = matrixXY[peakX, peakY]
    if (peak <= initialBackground) return peakResult

    val halfMax = initialBackground + (peak - initialBackground) / 2.0
    val halfWidth = max(
        halfMaxWidth(peakX, width) { x -> matrixXY[x, peakY] > halfMax },
        halfMaxWidth(peakY, height) { y -> matrixXY[peakX, y] > halfMax },
    )
    val radius = ceil(1.5 * halfWidth).toInt().coerceIn(CENTROID_MIN_RADIUS, CENTROID_MAX_RADIUS)
    val windowSigma = max(0.5, halfWidth / 2.355)
    val windowFactor = -1.0 / (2.0 * windowSigma * windowSigma)

    var centerX = peakX.toDouble()
    var centerY = peakY.toDouble()
    var backgroundX = Int.MIN_VALUE
    var backgroundY = Int.MIN_VALUE
    var background = initialBackground
    for (iteration in 0 until CENTROID_MAX_ITERATIONS) {
        val windowX = centerX.roundToInt()
        val windowY = centerY.roundToInt()
        if (windowX != backgroundX || windowY != backgroundY) {
            background = ringMedian(matrixXY, width, height, windowX, windowY, radius + 1) ?: return peakResult
            backgroundX = windowX
            backgroundY = windowY
        }
        var sumWeight = 0.0
        var sumX = 0.0
        var sumY = 0.0
        for (y in max(0, windowY - radius)..min(height - 1, windowY + radius)) {
            for (x in max(0, windowX - radius)..min(width - 1, windowX + radius)) {
                val value = matrixXY[x, y] - background
                if (value > 0.0) {
                    val dx = x - centerX
                    val dy = y - centerY
                    val weight = value * exp((dx * dx + dy * dy) * windowFactor)
                    sumWeight += weight
                    sumX += weight * x
                    sumY += weight * y
                }
            }
        }
        if (sumWeight <= 0.0) return peakResult
        val newX = sumX / sumWeight
        val newY = sumY / sumWeight
        if (abs(newX - peakX) > radius || abs(newY - peakY) > radius) return peakResult
        val converged = abs(newX - centerX) + abs(newY - centerY) < CENTROID_CONVERGENCE
        centerX = newX
        centerY = newY
        if (converged) break
    }
    return Pair(centerX, centerY)
}

/** Number of consecutive pixels from [center] (inclusive) in both directions that satisfy [above]. */
private fun halfMaxWidth(center: Int, size: Int, above: (Int) -> Boolean): Int {
    var count = 1
    var i = center + 1
    while (i < size && above(i)) { count++; i++ }
    i = center - 1
    while (i >= 0 && above(i)) { count++; i-- }
    return count
}

/** Median of the pixels on the square ring at Chebyshev distance [ringRadius] that lie inside the image. */
private fun ringMedian(matrixXY: MatrixXY, width: Int, height: Int, centerX: Int, centerY: Int, ringRadius: Int): Double? {
    val values = mutableListOf<Double>()
    for (y in centerY - ringRadius..centerY + ringRadius) {
        if (y < 0 || y >= height) continue
        for (x in centerX - ringRadius..centerX + ringRadius) {
            if (x < 0 || x >= width) continue
            if (max(abs(x - centerX), abs(y - centerY)) == ringRadius) {
                values.add(matrixXY[x, y])
            }
        }
    }
    if (values.isEmpty()) return null
    values.sort()
    val n = values.size
    return if (n % 2 == 1) values[n / 2] else (values[n / 2 - 1] + values[n / 2]) / 2.0
}

fun copyOnlyStars(image: Image, stars: List<Star>, factor: Double = 3.0): Image {
    val width = image.width
    val height = image.height

    val starImage = MatrixImage(image.width, image.height, image.channels)

    for (channel in image.channels) {
        val matrixXY = starImage[channel].asXY()

        for (star in stars) {
            val radiusX = (star.fwhmX * factor / 2 + 0.5).toInt()
            val radiusY = (star.fwhmY * factor / 2 + 0.5).toInt()
            val centerX = star.intX
            val centerY = star.intY

            for (y in (centerY - radiusY)..(centerY + radiusY)) {
                for (x in (centerX - radiusX)..(centerX + radiusX)) {
                    if (x in 0 until width && y in 0 until height) {
                        val distanceX = (x - centerX).toDouble() / radiusX
                        val distanceY = (y - centerY).toDouble() / radiusY
                        if (distanceX * distanceX + distanceY * distanceY <= 1.0) {
                            matrixXY[x, y] = image[channel][y, x]
                        }
                    }
                }
            }
        }
    }
    return starImage
}

/**
 * Removes the duplicate detections of the same star: of all stars that lie within the width of a brighter star
 * only the brightest is kept. The result is sorted by brightness, the brightest first.
 *
 * A saturated star has a flat, noisy top that [findStars] reports as several local maxima. Without this,
 * the brightest "stars" of a frame with saturated stars are mostly copies of a few stars, which makes the alignment unreliable.
 *
 * The distance that merges two detections is the measured width (FWHM) of the brighter star, but at least
 * [MIN_STAR_SEPARATION] and at most [maxSeparation] pixels. Small stars are therefore never merged with their neighbours.
 */
fun deduplicateStars(stars: List<Star>, maxSeparation: Double): List<Star> {
    val sorted = stars.sortedByDescending { it.brightness }
    if (maxSeparation <= 0.0) return sorted

    val upper = max(maxSeparation, MIN_STAR_SEPARATION)
    val cell = upper
    val grid = HashMap<Long, MutableList<Star>>()
    fun key(cx: Int, cy: Int): Long = (cx.toLong() shl 32) xor (cy.toLong() and 0xffffffffL)

    val kept = mutableListOf<Star>()
    for (star in sorted) {
        val cx = floor(star.x / cell).toInt()
        val cy = floor(star.y / cell).toInt()
        var duplicate = false
        loop@ for (dy in -1..1) {
            for (dx in -1..1) {
                val neighbours = grid[key(cx + dx, cy + dy)] ?: continue
                for (other in neighbours) {
                    val separation = max(other.fwhmX, other.fwhmY).coerceIn(MIN_STAR_SEPARATION, upper)
                    val ddx = other.x - star.x
                    val ddy = other.y - star.y
                    if (ddx * ddx + ddy * ddy < separation * separation) {
                        duplicate = true
                        break@loop
                    }
                }
            }
        }
        if (!duplicate) {
            kept.add(star)
            grid.getOrPut(key(cx, cy)) { mutableListOf() }.add(star)
        }
    }
    return kept
}

/** Detections closer than this many pixels are always the same star. */
const val MIN_STAR_SEPARATION = 1.5

/**
 * How well an alignment matches the stars of two frames.
 *
 * @param matched number of stars of the other frame that are within the tolerance of a reference star
 * @param candidates number of stars that can possibly be matched: the stars of the other frame that lie inside the
 *   reference frame after the transformation, but at most the number of reference stars (a shallow or out of focus reference
 *   shows fewer stars than a sharp frame, which is no reason to doubt the alignment)
 */
data class MatchQuality(val matched: Int, val candidates: Int) {
    /** Fraction of the possible stars that are matched, 0 if there are no stars. */
    val fraction: Double get() = if (candidates == 0) 0.0 else matched.toDouble() / candidates
}

/**
 * Measures how many of the stars of the other frame that are inside the reference frame are matched one-to-one
 * to a reference star after the [transformation]. A wrong alignment matches only a few stars by chance.
 */
fun alignmentMatchQuality(
    transformation: Matrix,
    referenceStars: List<Star>,
    otherStars: List<Star>,
    imageWidth: Int,
    imageHeight: Int,
    positionTolerance: Double,
): MatchQuality {
    val transformed = applyTransformationToStars(otherStars, transformation, imageWidth, imageHeight)
    val inside = transformed.filter { it.x >= 0.0 && it.x < imageWidth && it.y >= 0.0 && it.y < imageHeight }
    val candidates = min(inside.size, referenceStars.size)
    if (candidates == 0) return MatchQuality(0, 0)
    return MatchQuality(matchStarsOneToOne(inside, referenceStars, positionTolerance).size, candidates)
}

const val DEFAULT_MIN_SCALE = 0.5
const val DEFAULT_MAX_SCALE = 2.0

fun isPlausibleScale(components: TransformationComponents, minScale: Double, maxScale: Double): Boolean =
    components.scaleX in minScale..maxScale && components.scaleY in minScale..maxScale

/**
 * Finds the transformation of the [otherStars] to the [referenceStars] with randomly selected patterns of 4 stars.
 *
 * In dense star fields, or if the frames have different focal lengths, only few patterns exist in both frames, so that
 * [maxIterations] random patterns can miss all of them. The search is then continued up to [maxAttempts] times.
 */
fun calculateTransformationMatrix(
    referenceStars: List<Star>,
    otherStars: List<Star>,
    imageWidth: Int,
    imageHeight: Int,
    brightnessToleranceFactor: Double = 0.1,
    angleTolerance: Double = 0.01,
    positionTolerance: Double = 5.0,
    maxIterations: Int = 1000,
    minInliersThresholdFactor: Double = 0.1,
    minScale: Double = DEFAULT_MIN_SCALE,
    maxScale: Double = DEFAULT_MAX_SCALE,
    maxAttempts: Int = 1,
): Matrix? {
    var bestTransformation: Matrix? = null
    var bestInliers = 0
    var bestError = Double.MAX_VALUE
    val minInliersThreshold = (min(referenceStars.count(), otherStars.count()) * minInliersThresholdFactor).toInt()

    val referenceQuads = computeQuadFeatures(referenceStars)
    val otherQuads = computeQuadFeatures(otherStars)
    if (otherQuads.isEmpty()) return null

    val sortedReferenceQuads = referenceQuads.sortedBy { it.xC }

    data class Result(val transformation: Matrix, val inliers: Int, val score: Double, val error: Double)

    // Seed must stay hardcoded to keep alignment deterministic.
    val random = Random(123)

    val nThreads = Runtime.getRuntime().availableProcessors()
    val iterationsPerThread = maxIterations / nThreads

    fun search(): List<Result> = (0 until nThreads).map { threadIdx ->
        val start = threadIdx * iterationsPerThread
        val end = if (threadIdx == nThreads - 1) maxIterations else (threadIdx + 1) * iterationsPerThread

        var bestLocalTransformation: Matrix? = null
        var bestLocalInliers = 0
        var bestLocalScore = -1.0
        var bestLocalError = Double.MAX_VALUE
        var matchedQuads = 0
        var rankConsistentQuads = 0

        for (iteration in start until end) {
            val randomIndex = random.nextInt(otherQuads.size)
            val otherQuad = otherQuads[randomIndex]

            val matchingQuads = findPotentialMatches(otherQuad, sortedReferenceQuads, angleTolerance)
            if (matchingQuads.isEmpty()) continue
            matchedQuads += matchingQuads.size

            for (refQuad in matchingQuads) {
                val quadOther = otherQuad.indices.map { otherStars[it] }
                val quadReference = refQuad.indices.map { referenceStars[it] }

                if (!isRankConsistent(quadOther, quadReference)) {
                    continue
                }
                rankConsistentQuads++

                // The quad matches are invariant to rotation, scale and shift only, so the seed is a similarity
                // transformation. A free affine seed from 3 stars can compensate a wrong match by stretching.
                val transformation = computeSimilarityTransformation(quadOther, quadReference, imageWidth, imageHeight)
                if (transformation != null) {
                    val components = decomposeTransformationMatrix(transformation)
                    if (!isPlausibleScale(components, minScale, maxScale)) {
                        continue
                    }

                    val transformedStars = applyTransformationToStars(otherStars, transformation, imageWidth, imageHeight)
                    val inliers = countInliers(transformedStars, referenceStars, positionTolerance)
                    val score = calculateScore(transformedStars, referenceStars, positionTolerance)
                    val error = calculateSquareError(transformedStars, referenceStars)

                    if (score > bestLocalScore) {
                        bestLocalScore = score
                        bestLocalInliers = inliers
                        bestLocalError = error
                        bestLocalTransformation = transformation
                    }
                }
            }
        }
        Log.info("Thread $threadIdx: iterations ${end - start}, matched quads $matchedQuads, rank consistent $rankConsistentQuads, best inliers $bestLocalInliers, best score $bestLocalScore")
        if (bestLocalTransformation != null) {
            Result(bestLocalTransformation, bestLocalInliers, bestLocalScore, bestLocalError)
        } else {
            null
        }
    }.filterNotNull()

    // Quad matching can miss the correct solution for small or noisy frames.
    // Pure translation hypotheses (the most common case between frames) compete using the same score.
    val translationResult = bestTranslationCandidate(referenceStars, otherStars, imageWidth, imageHeight, positionTolerance)?.let { (transformation, score) ->
        val inliers = countInliers(applyTransformationToStars(otherStars, transformation, imageWidth, imageHeight), referenceStars, positionTolerance)
        Result(transformation, inliers, score, 0.0)
    }

    var bestResult: Result? = null
    for (attempt in 1..maxAttempts) {
        if (attempt > 1) Log.info("No transformation found, attempt $attempt of $maxAttempts")
        bestResult = (search() + listOfNotNull(translationResult)).maxByOrNull { it.score }
        if (bestResult != null && bestResult.inliers >= minInliersThreshold) break
    }
    if (bestResult == null || bestResult.inliers < minInliersThreshold) {
        return null
    }

    return refineTransformation(bestResult.transformation, referenceStars, otherStars, imageWidth, imageHeight, positionTolerance, minScale, maxScale)
}

private const val TRANSLATION_CANDIDATE_STARS = 30

/**
 * Evaluates the translations between all pairs of the brightest reference and other stars
 * and returns the best scoring translation together with its score.
 */
private fun bestTranslationCandidate(
    referenceStars: List<Star>,
    otherStars: List<Star>,
    imageWidth: Int,
    imageHeight: Int,
    positionTolerance: Double,
): Pair<Matrix, Double>? {
    val translations = mutableSetOf<Pair<Double, Double>>()
    for (reference in referenceStars.take(TRANSLATION_CANDIDATE_STARS)) {
        for (other in otherStars.take(TRANSLATION_CANDIDATE_STARS)) {
            // round to 0.01 pixel to merge identical hypotheses
            translations.add(Pair(Math.round((reference.x - other.x) * 100) / 100.0, Math.round((reference.y - other.y) * 100) / 100.0))
        }
    }

    var best: Pair<Matrix, Double>? = null
    for ((tx, ty) in translations.sortedWith(compareBy({ it.first }, { it.second }))) {
        val transformation = DoubleMatrix.matrixOf(3, 3,
            1.0, 0.0, tx,
            0.0, 1.0, ty,
            0.0, 0.0, 1.0)
        val transformedStars = otherStars.map { Star(it.x + tx, it.y + ty, it.brightness, it.fwhmX, it.fwhmY) }
        val score = calculateScore(transformedStars, referenceStars, positionTolerance)
        if (best == null || score > best.second) {
            best = Pair(transformation, score)
        }
    }
    return best
}

/**
 * Refines a transformation by a least squares affine fit to all one-to-one matched stars.
 * The refined transformation is only accepted if its scale is plausible and it does not lower the score.
 */
internal fun refineTransformation(
    transformation: Matrix,
    referenceStars: List<Star>,
    otherStars: List<Star>,
    imageWidth: Int,
    imageHeight: Int,
    positionTolerance: Double,
    minScale: Double = DEFAULT_MIN_SCALE,
    maxScale: Double = DEFAULT_MAX_SCALE,
    iterations: Int = 5,
): Matrix {
    var best = transformation
    var bestScore = calculateScore(applyTransformationToStars(otherStars, best, imageWidth, imageHeight), referenceStars, positionTolerance)
    repeat(iterations) {
        val transformedStars = applyTransformationToStars(otherStars, best, imageWidth, imageHeight)
        val matches = matchStarsOneToOne(transformedStars, referenceStars, positionTolerance)
        if (matches.size < 3) return best
        val fitted = fitAffineLeastSquares(
            matches.map { otherStars[it.first] },
            matches.map { referenceStars[it.second] },
            imageWidth,
            imageHeight,
        ) ?: return best
        if (!isPlausibleScale(decomposeTransformationMatrix(fitted), minScale, maxScale)) return best
        val score = calculateScore(applyTransformationToStars(otherStars, fitted, imageWidth, imageHeight), referenceStars, positionTolerance)
        if (score < bestScore) return best
        best = fitted
        bestScore = score
    }
    return best
}

/**
 * Least squares affine transformation (in image center coordinates) mapping [otherStars] onto [referenceStars].
 */
private fun fitAffineLeastSquares(otherStars: List<Star>, referenceStars: List<Star>, imageWidth: Int, imageHeight: Int): Matrix? {
    val centerX = imageWidth / 2.0
    val centerY = imageHeight / 2.0
    // normal equations (A^T A) p = A^T b with rows [x, y, 1]
    val ata = DoubleMatrix.matrixOf(3, 3)
    val atbX = DoubleMatrix.matrixOf(3, 1)
    val atbY = DoubleMatrix.matrixOf(3, 1)
    for (i in otherStars.indices) {
        val row = doubleArrayOf(otherStars[i].x - centerX, otherStars[i].y - centerY, 1.0)
        val xPrime = referenceStars[i].x - centerX
        val yPrime = referenceStars[i].y - centerY
        for (r in 0..2) {
            for (c in 0..2) {
                ata[r, c] = ata[r, c] + row[r] * row[c]
            }
            atbX[r, 0] = atbX[r, 0] + row[r] * xPrime
            atbY[r, 0] = atbY[r, 0] + row[r] * yPrime
        }
    }
    val inverse = ata.invert() ?: return null
    val px = inverse.times(atbX)
    val py = inverse.times(atbY)
    return DoubleMatrix.matrixOf(3, 3,
        px[0, 0], px[1, 0], px[2, 0],
        py[0, 0], py[1, 0], py[2, 0],
        0.0, 0.0, 1.0)
}

private fun findPotentialMatches(otherQuad: QuadFeature, sortedReferenceQuads: List<QuadFeature>, tolerance: Double): List<QuadFeature> {
    val lowerBound = otherQuad.xC - tolerance
    val upperBound = otherQuad.xC + tolerance

    val startIndex = sortedReferenceQuads.binarySearch {
        it.xC.compareTo(lowerBound)
    }.let { if (it < 0) -it - 1 else it }

    val endIndex = sortedReferenceQuads.binarySearch {
        it.xC.compareTo(upperBound)
    }.let { if (it < 0) -it - 1 else it }

    return sortedReferenceQuads.subList(startIndex, endIndex).filter {
        abs(it.yC - otherQuad.yC) < tolerance &&
        abs(it.xD - otherQuad.xD) < tolerance &&
        abs(it.yD - otherQuad.yD) < tolerance
    }
}

/**
 * Greedy one-to-one matching: every reference star can be matched by at most one transformed star.
 * Returns pairs (transformedIndex, referenceIndex, distance), closest pairs first.
 */
internal fun matchStarsOneToOne(transformedStars: List<Star>, referenceStars: List<Star>, tolerance: Double): List<Triple<Int, Int, Double>> {
    val tol2 = tolerance * tolerance
    val candidates = mutableListOf<Triple<Int, Int, Double>>()
    for (i in transformedStars.indices) {
        val t = transformedStars[i]
        for (j in referenceStars.indices) {
            val r = referenceStars[j]
            val dx = t.x - r.x
            val dy = t.y - r.y
            val d2 = dx * dx + dy * dy
            if (d2 < tol2) candidates.add(Triple(i, j, sqrt(d2)))
        }
    }
    candidates.sortBy { it.third }
    val usedT = BooleanArray(transformedStars.size)
    val usedR = BooleanArray(referenceStars.size)
    val result = mutableListOf<Triple<Int, Int, Double>>()
    for (c in candidates) {
        if (!usedT[c.first] && !usedR[c.second]) {
            usedT[c.first] = true
            usedR[c.second] = true
            result.add(c)
        }
    }
    return result
}

internal fun calculateScore(transformedStars: List<Star>, referenceStars: List<Star>, positionTolerance: Double): Double {
    var score = 0.0
    for ((i, j, d) in matchStarsOneToOne(transformedStars, referenceStars, positionTolerance)) {
        val distanceScore = 1.0 - d / positionTolerance
        val brightnessScore = 1.0 - abs(transformedStars[i].brightness - referenceStars[j].brightness)
        score += distanceScore * brightnessScore
    }
    return score
}

private fun isRankConsistent(stars1: List<Star>, stars2: List<Star>): Boolean {
    fun getRankMatrix(stars: List<Star>): Array<IntArray> {
        val n = stars.size
        val matrix = Array(n) { IntArray(n) }
        val tolerance = 0.1 // 10% brightness tolerance
        for (i in 0 until n) {
            for (j in 0 until n) {
                matrix[i][j] = when {
                    stars[i].brightness > stars[j].brightness * (1.0 + tolerance) -> 1
                    stars[i].brightness < stars[j].brightness * (1.0 - tolerance) -> -1
                    else -> 0
                }
            }
        }
        return matrix
    }

    val m1 = getRankMatrix(stars1)
    val m2 = getRankMatrix(stars2)
    
    for (i in stars1.indices) {
        for (j in stars1.indices) {
            if (m1[i][j] != 0 && m2[i][j] != 0 && m1[i][j] != m2[i][j]) {
                return false
            }
        }
    }
    return true
}

private fun computeQuadFeatures(stars: List<Star>): List<QuadFeature> {
    val maxStarsForQuads = 50
    val topStars = stars.take(maxStarsForQuads)
    val n = topStars.size
    val quadFeatures = mutableListOf<QuadFeature>()

    for (i in 0 until n - 3) {
        for (j in i + 1 until n - 2) {
            for (k in j + 1 until n - 1) {
                for (l in k + 1 until n) {
                    val indices = listOf(i, j, k, l)
                    quadFeatures.add(computeQuadFeature(topStars, indices))
                }
            }
        }
    }
    Log.info("Computed ${quadFeatures.size} quads from $n stars")
    return quadFeatures
}

private fun computeQuadFeature(stars: List<Star>, indices: List<Int>): QuadFeature {
    val p = indices.map { stars[it] }
    var maxDistSq = -1.0
    var idxA = -1
    var idxB = -1
    for (i in 0..3) {
        for (j in i + 1..3) {
            val d2 = distanceSq(p[i], p[j])
            if (d2 > maxDistSq) {
                maxDistSq = d2
                idxA = i
                idxB = j
            }
        }
    }
    
    val pA = p[idxA]
    val pB = p[idxB]
    val otherIndices = (0..3).filter { it != idxA && it != idxB }
    val pC = p[otherIndices[0]]
    val pD = p[otherIndices[1]]
    
    fun getNormalizedCoords(a: Star, b: Star, c: Star, d: Star): QuadFeature {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val L2 = dx * dx + dy * dy
        val L = sqrt(L2)
        val ux = dx / L
        val uy = dy / L
        val vx = -uy
        val vy = ux
        
        fun project(p: Star): Pair<Double, Double> {
            val px = p.x - a.x
            val py = p.y - a.y
            return (px * ux + py * uy) / L to (px * vx + py * vy) / L
        }
        
        val (xc, yc) = project(c)
        val (xd, yd) = project(d)
        
        return if (xc < xd || (xc == xd && yc < yd)) {
            QuadFeature(indices, xc, yc, xd, yd)
        } else {
            QuadFeature(indices, xd, yd, xc, yc)
        }
    }
    
    val quad1 = getNormalizedCoords(pA, pB, pC, pD)
    val quad2 = getNormalizedCoords(pB, pA, pC, pD)
    
    return if (quad1.xC + quad1.xD < 1.0 || (abs(quad1.xC + quad1.xD - 1.0) < 1e-9 && quad1.yC + quad1.yD > 0)) {
        quad1
    } else {
        quad2
    }
}

private fun distanceSq(s1: Star, s2: Star): Double {
    val dx = s1.x - s2.x
    val dy = s1.y - s2.y
    return dx * dx + dy * dy
}

private fun calculateSquareError(transformedStars: List<Star>, referenceStars: List<Star>): Double {
    var totalError = 0.0
    val kdTree = StarKDTree(referenceStars)
    for (tStar in transformedStars) {
        val nearest = kdTree.findNearest(tStar.x, tStar.y, Double.MAX_VALUE)
        if (nearest != null) {
            val dx = tStar.x - nearest.x
            val dy = tStar.y - nearest.y
            totalError += dx * dx + dy * dy
        }
    }
    return totalError
}

fun distance(star1: Star, star2: Star): Double {
    val dx = (star1.x - star2.x).toDouble()
    val dy = (star1.y - star2.y).toDouble()
    return sqrt(dx * dx + dy * dy)
}

/**
 * Least squares similarity transformation (rotation, uniform scale and shift, no reflection, in image center coordinates)
 * that maps [other] onto [reference]. The stars are paired by index.
 */
fun computeSimilarityTransformation(other: List<Star>, reference: List<Star>, imageWidth: Int, imageHeight: Int): Matrix? {
    if (other.size != reference.size || other.size < 2) return null
    val centerX = imageWidth / 2.0
    val centerY = imageHeight / 2.0
    val n = other.size
    val ox = DoubleArray(n) { other[it].x - centerX }
    val oy = DoubleArray(n) { other[it].y - centerY }
    val rx = DoubleArray(n) { reference[it].x - centerX }
    val ry = DoubleArray(n) { reference[it].y - centerY }
    val meanOx = ox.average()
    val meanOy = oy.average()
    val meanRx = rx.average()
    val meanRy = ry.average()

    var sumSquares = 0.0
    var dot = 0.0
    var cross = 0.0
    for (i in 0 until n) {
        val px = ox[i] - meanOx
        val py = oy[i] - meanOy
        val qx = rx[i] - meanRx
        val qy = ry[i] - meanRy
        sumSquares += px * px + py * py
        dot += px * qx + py * qy
        cross += px * qy - py * qx
    }
    if (sumSquares < 1e-12) return null
    val a = dot / sumSquares
    val b = cross / sumSquares
    val tx = meanRx - (a * meanOx - b * meanOy)
    val ty = meanRy - (b * meanOx + a * meanOy)
    return DoubleMatrix.matrixOf(3, 3,
        a, -b, tx,
        b, a, ty,
        0.0, 0.0, 1.0)
}

fun computeTransformationMatrix(tripletOther: List<Star>, tripletReference: List<Star>, imageWidth: Int, imageHeight: Int): Matrix? {
    if (tripletOther.size != 3 || tripletReference.size != 3) return null
    val centerX = imageWidth / 2.0
    val centerY = imageHeight / 2.0
    val A = DoubleMatrix.matrixOf(6, 6)
    val B = DoubleMatrix.matrixOf(6, 1)

    for (i in 0..2) {
        val x = tripletOther[i].x.toDouble() - centerX
        val y = tripletOther[i].y.toDouble() - centerY
        val xPrime = tripletReference[i].x.toDouble() - centerX
        val yPrime = tripletReference[i].y.toDouble() - centerY

        A[i * 2, 0] = x
        A[i * 2, 1] = y
        A[i * 2, 2] = 1.0
        B[i * 2, 0] = xPrime
        A[i * 2 + 1, 3] = x
        A[i * 2 + 1, 4] = y
        A[i * 2 + 1, 5] = 1.0
        B[i * 2 + 1, 0] = yPrime
    }

    val inverseA = A.invert() ?: return null
    val params = inverseA.times(B)
    val transformation = DoubleMatrix.matrixOf(3, 3)
    transformation[0, 0] = params[0, 0]
    transformation[0, 1] = params[1, 0]
    transformation[0, 2] = params[2, 0]
    transformation[1, 0] = params[3, 0]
    transformation[1, 1] = params[4, 0]
    transformation[1, 2] = params[5, 0]
    transformation[2, 2] = 1.0
    return transformation
}

fun applyTransformationToStars(stars: List<Star>, transformationMatrix: Matrix, imageWidth: Int, imageHeight: Int): List<Star> {
    val transformedStars = mutableListOf<Star>()
    val centerX = imageWidth / 2.0
    val centerY = imageHeight / 2.0
    for (star in stars) {
        val vector = DoubleMatrix.matrixOf(3, 1)
        vector[0, 0] = star.x - centerX
        vector[1, 0] = star.y - centerY
        vector[2, 0] = 1.0
        val result = transformationMatrix.times(vector)
        transformedStars.add(Star(result[0, 0] + centerX, result[1, 0] + centerY, star.brightness, star.fwhmX, star.fwhmY))
    }
    return transformedStars
}

fun countInliers(transformedStars: List<Star>, referenceStars: List<Star>, tolerance: Double): Int {
    return matchStarsOneToOne(transformedStars, referenceStars, tolerance).size
}

class StarKDTree(stars: List<Star>) {
    private class Node(val star: Star, var left: Node? = null, var right: Node? = null)
    private val root: Node? = buildTree(stars, 0)

    private fun buildTree(stars: List<Star>, depth: Int): Node? {
        if (stars.isEmpty()) return null
        val sortedStars = if (depth % 2 == 0) stars.sortedBy { it.x } else stars.sortedBy { it.y }
        val median = sortedStars.size / 2
        val node = Node(sortedStars[median])
        node.left = buildTree(sortedStars.subList(0, median), depth + 1)
        node.right = buildTree(sortedStars.subList(median + 1, sortedStars.size), depth + 1)
        return node
    }

    fun findNearest(x: Double, y: Double, maxDist: Double): Star? {
        var bestStar: Star? = null
        var bestDistSq = maxDist * maxDist
        fun search(node: Node?, depth: Int) {
            if (node == null) return
            val d2 = (node.star.x - x).let { it * it } + (node.star.y - y).let { it * it }
            if (d2 < bestDistSq) {
                bestDistSq = d2
                bestStar = node.star
            }
            val diff = if (depth % 2 == 0) x - node.star.x else y - node.star.y
            val nearNode = if (diff < 0) node.left else node.right
            val farNode = if (diff < 0) node.right else node.left
            search(nearNode, depth + 1)
            if (diff * diff < bestDistSq) search(farNode, depth + 1)
        }
        search(root, 0)
        return bestStar
    }
}

private const val BORDER_EPSILON = 1e-9

/** Interpolation kernel used to resample an image when it is transformed. */
enum class Resampling {
    /** 2x2 taps, softens stars. */
    Bilinear,
    /** 4x4 taps (Catmull-Rom), clamped to the range of the 4 nearest pixels. */
    Bicubic,
    /** 6x6 taps (Lanczos a=3), clamped to the range of the 4 nearest pixels. Sharpest. */
    Lanczos3,
}

internal fun catmullRomWeight(t: Double): Double {
    val x = abs(t)
    return when {
        x < 1.0 -> 1.5 * x * x * x - 2.5 * x * x + 1.0
        x < 2.0 -> -0.5 * x * x * x + 2.5 * x * x - 4.0 * x + 2.0
        else -> 0.0
    }
}

internal fun lanczos3Weight(t: Double): Double {
    val x = abs(t)
    if (x < 1e-12) return 1.0
    if (x >= 3.0) return 0.0
    val px = PI * x
    return 3.0 * sin(px) * sin(px / 3.0) / (px * px)
}

fun applyTransformationToImage(inputImage: Image, transformationMatrix: Matrix, resampling: Resampling = Resampling.Lanczos3): Image {
    val width = inputImage.width
    val height = inputImage.height
    val redChannel = inputImage[Channel.Red]
    val greenChannel = inputImage[Channel.Green]
    val blueChannel = inputImage[Channel.Blue]
    val transformedRed = DoubleMatrix.matrixOf(height, width)
    val transformedGreen = DoubleMatrix.matrixOf(height, width)
    val transformedBlue = DoubleMatrix.matrixOf(height, width)
    val inverse = transformationMatrix.invert() ?: return inputImage

    val taps = when (resampling) {
        Resampling.Bilinear -> 1
        Resampling.Bicubic -> 2
        Resampling.Lanczos3 -> 3
    }
    val weightsX = DoubleArray(2 * taps)
    val weightsY = DoubleArray(2 * taps)

    fun fillWeights(weights: DoubleArray, fraction: Double) {
        var sum = 0.0
        for (i in weights.indices) {
            val distance = fraction - (i - (taps - 1))
            val w = if (resampling == Resampling.Bicubic) catmullRomWeight(distance) else lanczos3Weight(distance)
            weights[i] = w
            sum += w
        }
        for (i in weights.indices) weights[i] /= sum
    }

    fun resample(c: Matrix, x0: Int, y0: Int): Double {
        var result = 0.0
        for (j in weightsY.indices) {
            val row = (y0 + j - (taps - 1)).coerceIn(0, height - 1)
            var rowSum = 0.0
            for (i in weightsX.indices) {
                val col = (x0 + i - (taps - 1)).coerceIn(0, width - 1)
                rowSum += weightsX[i] * c[row, col]
            }
            result += weightsY[j] * rowSum
        }
        // Clamp to the range of the 4 nearest pixels, this suppresses ringing around bright stars
        val xa = x0.coerceIn(0, width - 1)
        val xb = (x0 + 1).coerceIn(0, width - 1)
        val ya = y0.coerceIn(0, height - 1)
        val yb = (y0 + 1).coerceIn(0, height - 1)
        val v1 = c[ya, xa]; val v2 = c[ya, xb]; val v3 = c[yb, xa]; val v4 = c[yb, xb]
        return result.coerceIn(min(min(v1, v2), min(v3, v4)), max(max(v1, v2), max(v3, v4)))
    }

    forEachCoveredPixel(width, height, inverse) { xPrime, yPrime, x, y ->
        val x0 = floor(x).toInt()
        val y0 = floor(y).toInt()
        if (resampling != Resampling.Bilinear) {
            fillWeights(weightsX, x - x0)
            fillWeights(weightsY, y - y0)
            transformedRed[yPrime, xPrime] = resample(redChannel, x0, y0)
            transformedGreen[yPrime, xPrime] = resample(greenChannel, x0, y0)
            transformedBlue[yPrime, xPrime] = resample(blueChannel, x0, y0)
        } else if (x0 < width - 1 && y0 < height - 1) {
            val dx = x - x0
            val dy = y - y0
            fun interp(c: Matrix) = c[y0, x0]*(1-dx)*(1-dy) + c[y0, x0+1]*dx*(1-dy) + c[y0+1, x0]*(1-dx)*dy + c[y0+1, x0+1]*dx*dy
            transformedRed[yPrime, xPrime] = interp(redChannel)
            transformedGreen[yPrime, xPrime] = interp(greenChannel)
            transformedBlue[yPrime, xPrime] = interp(blueChannel)
        } else {
            // Boundary pixel: nearest-neighbour instead of black
            val xi = x0.coerceIn(0, width - 1)
            val yi = y0.coerceIn(0, height - 1)
            transformedRed[yPrime, xPrime] = redChannel[yi, xi]
            transformedGreen[yPrime, xPrime] = greenChannel[yi, xi]
            transformedBlue[yPrime, xPrime] = blueChannel[yi, xi]
        }
    }
    return MatrixImage(width, height, listOf(Channel.Red, Channel.Green, Channel.Blue), listOf(transformedRed, transformedGreen, transformedBlue))
}

/**
 * Calls [action] for every output pixel ([xPrime], [yPrime]) whose source coordinate ([x], [y]) under the
 * [inverse] transformation (in image center coordinates) lies inside the source image.
 * Shared by [applyTransformationToImage] and [coverageMask], so both agree exactly on which pixels have data.
 */
private inline fun forEachCoveredPixel(width: Int, height: Int, inverse: Matrix, action: (xPrime: Int, yPrime: Int, x: Double, y: Double) -> Unit) {
    val centerX = width / 2.0
    val centerY = height / 2.0
    val a = inverse[0, 0]; val b = inverse[0, 1]; val c = inverse[0, 2]
    val d = inverse[1, 0]; val e = inverse[1, 1]; val f = inverse[1, 2]
    for (yPrime in 0 until height) {
        for (xPrime in 0 until width) {
            val u = xPrime - centerX
            val v = yPrime - centerY
            val rawX = a * u + b * v + c + centerX
            val rawY = d * u + e * v + f + centerY
            // Tolerate floating point noise at the lower border (e.g. -3.5e-15 instead of 0.0)
            if (rawX > -BORDER_EPSILON && rawX < width && rawY > -BORDER_EPSILON && rawY < height) {
                action(xPrime, yPrime, rawX.coerceAtLeast(0.0), rawY.coerceAtLeast(0.0))
            }
        }
    }
}

/**
 * Returns a matrix (rows = height, cols = width) with 1.0 for every pixel that [applyTransformationToImage]
 * fills with data from the source image and 0.0 for pixels outside the transformed source.
 */
fun coverageMask(width: Int, height: Int, transformationMatrix: Matrix): Matrix {
    val inverse = transformationMatrix.invert() ?: return DoubleMatrix.matrixOf(height, width) { _, _ -> 1.0 }
    val mask = DoubleMatrix.matrixOf(height, width)
    forEachCoveredPixel(width, height, inverse) { xPrime, yPrime, _, _ ->
        mask[yPrime, xPrime] = 1.0
    }
    return mask
}

/**
 * Returns a copy of this image with all pixels where [coverage] is 0 set to NaN (missing data, ignored by stacking).
 */
fun Image.maskUncovered(coverage: Matrix): Image =
    MatrixImage(width, height, channels) { channel, _, _ ->
        val m = this[channel].copy()
        m.applyEach { row, col, value -> if (coverage[row, col] == 0.0) Double.NaN else value }
        m
    }

data class TransformationComponents(val translationX: Double, val translationY: Double, val scaleX: Double, val scaleY: Double, val rotation: Double, val shear: Double)

fun decomposeTransformationMatrix(matrix: Matrix): TransformationComponents {
    val a = matrix[0, 0]; val b = matrix[0, 1]; val tx = matrix[0, 2]
    val c = matrix[1, 0]; val d = matrix[1, 1]; val ty = matrix[1, 2]
    val scaleX = sqrt(a*a + c*c)
    val scaleY = sqrt(b*b + d*d)
    return TransformationComponents(tx, ty, scaleX, scaleY, atan2(c, a), (a*b + c*d)/scaleY)
}

fun formatTransformation(components: TransformationComponents): String {
    val rotationDegrees = Math.toDegrees(components.rotation)
    return """
        Translation: (${components.translationX}, ${components.translationY})
        Scale: (X: ${components.scaleX}, Y: ${components.scaleY})
        Rotation: $rotationDegrees degrees
        Shear: ${components.shear}
    """.trimIndent()
}

fun alignStarImage(referenceImage: Image, otherImage: Image): Image? {
    val referenceStars = findStars(referenceImage)
    val otherStars = findStars(otherImage)
    val transform = calculateTransformationMatrix(referenceStars, otherStars, referenceImage.width, referenceImage.height) ?: return null
    return applyTransformationToImage(referenceImage, transform)
}

fun triangleArea(a: Star, b: Star, c: Star): Double {
    return 0.5 * abs(a.x * (b.y - c.y) + b.x * (c.y - a.y) + c.x * (a.y - b.y))
}

fun lawOfCosinesAngle(a: Double, b: Double, c: Double): Double {
    val cosC = (a * a + b * b - c * c) / (2 * a * b)
    return acos(cosC.coerceIn(-1.0, 1.0))
}

fun computeTriangleAngles(a: Star, b: Star, c: Star): List<Double> {
    val distAB = distance(a, b)
    val distBC = distance(b, c)
    val distCA = distance(c, a)

    return listOf(
        lawOfCosinesAngle(distAB, distCA, distBC),
        lawOfCosinesAngle(distAB, distBC, distCA),
        lawOfCosinesAngle(distBC, distCA, distAB)
    ).sorted()
}

fun anglesAreSimilar(angles1: List<Double>, angles2: List<Double>, tolerance: Double): Boolean {
    if (angles1.size != angles2.size) return false
    for (i in angles1.indices) {
        if (abs(angles1[i] - angles2[i]) > tolerance) return false
    }
    return true
}

fun computeTriangleFeatures(stars: List<Star>): List<TriangleFeature> {
    val n = stars.size
    val features = mutableListOf<TriangleFeature>()

    for (i in 0 until n - 2) {
        for (j in i + 1 until n - 1) {
            for (k in j + 1 until n) {
                val angles = computeTriangleAngles(stars[i], stars[j], stars[k])
                val orientation = 0 // Not implemented yet
                features.add(TriangleFeature(listOf(i, j, k), angles, orientation))
            }
        }
    }

    return features
}

fun interpolate(q11: Double, q21: Double, q12: Double, q22: Double, dx: Double, dy: Double): Double {
    val r1 = q11 * (1 - dx) + q21 * dx
    val r2 = q12 * (1 - dx) + q22 * dx
    return r1 * (1 - dy) + r2 * dy
}
