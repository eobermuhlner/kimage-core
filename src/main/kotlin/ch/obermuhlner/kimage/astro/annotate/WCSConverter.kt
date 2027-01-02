package ch.obermuhlner.kimage.astro.annotate

import ch.obermuhlner.kimage.core.matrix.DoubleMatrix
import ch.obermuhlner.kimage.core.matrix.linearalgebra.invert
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * See: https://danmoser.github.io/notes/gai_fits-imgs.html
 * See: http://astro.physics.uiowa.edu/~kaaret/2018s_a4850/Lab05_astrometry.html
 * See: https://github.com/esdc-esac-esa-int/JWcs
 */

class WCSConverter(
    private val crpix1: Double,
    private val crpix2: Double,
    private val crval1: Double,
    private val crval2: Double,
    private val cdelt1: Double,
    private val cdelt2: Double,
    private val crota1: Double,
    private val crota2: Double,
    private val cd1_1: Double,
    private val cd1_2: Double,
    private val cd2_1: Double,
    private val cd2_2: Double
) {
    constructor(wcs: Map<String, String>) :
            this(
                wcs["CRPIX1"]!!.toDouble(),
                wcs["CRPIX2"]!!.toDouble(),
                wcs["CRVAL1"]!!.toDouble(),
                wcs["CRVAL2"]!!.toDouble(),
                wcs["CDELT1"]!!.toDouble(),
                wcs["CDELT2"]!!.toDouble(),
                wcs["CROTA1"]!!.toDouble(),
                wcs["CROTA2"]!!.toDouble(),
                wcs["CD1_1"]!!.toDouble(),
                wcs["CD1_2"]!!.toDouble(),
                wcs["CD2_1"]!!.toDouble(),
                wcs["CD2_2"]!!.toDouble())

    fun convertXYToRADec(x: Double, y: Double): Pair<Double, Double> {
        val deltaX = x - crpix1
        val deltaY = y - crpix2
        val ra = crval1 + (cd1_1 * deltaX + cd1_2 * deltaY)
        val dec = crval2 + (cd2_1 * deltaX + cd2_2 * deltaY)
        return Pair(ra, dec)
    }

    /**
     * Converts pixel coordinates to sky coordinates (RA, Dec in degrees) using the TAN projection.
     * This is the exact inverse of [convertRADecToXYOrNull], unlike the linear [convertXYToRADec].
     */
    fun convertXYToRADecTan(x: Double, y: Double): Pair<Double, Double> {
        val deltaX = x - crpix1
        val deltaY = y - crpix2
        val xi = Math.toRadians(cd1_1 * deltaX + cd1_2 * deltaY)
        val eta = Math.toRadians(cd2_1 * deltaX + cd2_2 * deltaY)
        val dec0 = Math.toRadians(crval2)
        val denominator = cos(dec0) - eta * sin(dec0)
        val ra = crval1 + Math.toDegrees(atan2(xi, denominator))
        val dec = Math.toDegrees(atan2(sin(dec0) + eta * cos(dec0), hypot(xi, denominator)))
        return Pair(((ra % 360.0) + 360.0) % 360.0, dec)
    }

    /**
     * Converts sky coordinates to pixel coordinates.
     *
     * Returns `null` for points that the TAN projection cannot represent:
     * 90 degrees or more away from the reference point (the far hemisphere would otherwise be mirrored
     * through the reference pixel, and exactly 90 degrees is at infinity).
     */
    fun convertRADecToXYOrNull(raDegrees: Double, decDegrees: Double): Pair<Double, Double>? {
        val ra = Math.toRadians(raDegrees)
        val dec = Math.toRadians(decDegrees)
        val ra_p = Math.toRadians(crval1)
        val dec_p = Math.toRadians(crval2)
        val sinTheta = sin(dec) * sin(dec_p) + (cos(dec) * cos(dec_p) * cos(ra - ra_p))
        if (sinTheta <= 1e-9) return null
        return convertRADecToXY(raDegrees, decDegrees)
    }

    fun convertRADecToXY(raDegrees: Double, decDegrees: Double): Pair<Double, Double> {
        val ra = Math.toRadians(raDegrees)
        val dec = Math.toRadians(decDegrees)
        val ra_p = Math.toRadians(crval1)
        val dec_p = Math.toRadians(crval2)


        val phi = phiRange(Math.PI + atan2(
            -cos(dec) * sin(ra - ra_p),
            sin(dec) * cos(dec_p) - (cos(dec) * sin(dec_p) * cos(ra - ra_p))
        ))
        val theta = asin(
            sin(dec) * sin(dec_p) + (cos(dec) * cos(dec_p) * cos(ra - ra_p))
        )
        val xy = projectInverse(phi, theta)

        val m1 = DoubleMatrix(2, 1)
        m1[0, 0] = xy.first
        m1[1, 0] = xy.second

        val m2 = DoubleMatrix(2, 2)
        m2[0, 0] = cd1_1
        m2[0, 1] = cd1_2
        m2[1, 0] = cd2_1
        m2[1, 1] = cd2_2
        val m3 = m2.invert()
        val m4 = m3!! * m1

        val x = crpix1 + m4[0, 0]
        val y = crpix2 + m4[1, 0]

        return Pair(x, y)
    }

    private fun phiRange(phi: Double): Double {
        val TWO_PI = Math.PI * 2
        var phiCorrect: Double = phi % TWO_PI
        if (phiCorrect > Math.PI) {
            phiCorrect -= TWO_PI
        } else if (phiCorrect < -Math.PI) {
            phiCorrect += TWO_PI
        }
        return phiCorrect
    }

    fun projectInverse(phi: Double, theta: Double): Pair<Double, Double> {
        val s = sin(theta)
//        if (NumericalUtility.equal(s, 0)) {
//            throw new PixelBeyondProjectionException(this, toDegrees(phi), toDegrees(theta), false);
//        }
        val r_theta = cos(theta) / s
        val x: Double = computeX(r_theta, phi)
        val y: Double = computeY(r_theta, phi)
        return Pair(Math.toDegrees(x), Math.toDegrees(y))
    }

    private fun computeX(radius: Double, phi: Double): Double {
        return radius * sin(phi)
    }

    private fun computeY(radius: Double, phi: Double): Double {
        return -radius * cos(phi)
    }

    /** Converts an angle on the sky to a length in pixels, independent of the rotation of the image. */
    fun convertDegreeToLength(degree: Double): Double {
        return degree / sqrt(abs(cd1_1 * cd2_2 - cd1_2 * cd2_1))
    }

    /**
     * Converts a position angle on the sky (degrees from north to east) at the given sky coordinates
     * to the direction in the image, in degrees clockwise from the positive x axis (y downwards).
     */
    fun convertPositionAngle(raDegrees: Double, decDegrees: Double, positionAngle: Double): Double {
        // the point in a small distance in the direction of the position angle
        val distance = Math.toRadians(0.001)
        val angle = Math.toRadians(positionAngle)
        val dec = Math.toRadians(decDegrees)
        val dec2 = asin(sin(dec) * cos(distance) + cos(dec) * sin(distance) * cos(angle))
        val deltaRa = atan2(sin(angle) * sin(distance) * cos(dec), cos(distance) - sin(dec) * sin(dec2))
        val (x1, y1) = convertRADecToXY(raDegrees, decDegrees)
        val (x2, y2) = convertRADecToXY(raDegrees + Math.toDegrees(deltaRa), Math.toDegrees(dec2))
        return Math.toDegrees(atan2(y2 - y1, x2 - x1))
    }

}