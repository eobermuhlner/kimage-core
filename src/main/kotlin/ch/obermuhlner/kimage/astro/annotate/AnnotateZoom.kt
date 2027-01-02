package ch.obermuhlner.kimage.astro.annotate

import ch.obermuhlner.kimage.core.image.Channel
import ch.obermuhlner.kimage.core.image.Image
import ch.obermuhlner.kimage.core.image.PointXY
import ch.obermuhlner.kimage.core.image.awt.CrossPlatformFontMetrics
import ch.obermuhlner.kimage.core.image.awt.drawStringCP
import ch.obermuhlner.kimage.core.image.awt.fontMetricsCP
import ch.obermuhlner.kimage.core.image.awt.graphics
import ch.obermuhlner.kimage.core.image.awt.toBufferedImage
import ch.obermuhlner.kimage.core.image.crop.cropCenter
import ch.obermuhlner.kimage.core.image.scaling.scaleTo
import ch.obermuhlner.kimage.core.matrix.scaling.Scaling
import java.awt.Font
import java.awt.FontFormatException
import java.awt.Graphics2D
import java.io.IOException
import java.util.Optional
import kotlin.math.absoluteValue
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

class AnnotateZoom {

    companion object {
        private var bundledFont: Font? = null

        fun loadBundledFont(size: Float): Font {
            if (bundledFont == null) {
                bundledFont = try {
                    AnnotateZoom::class.java.getResourceAsStream("/Inter-Regular.ttf")?.use { inputStream ->
                        Font.createFont(Font.TRUETYPE_FONT, inputStream)
                    } ?: Font("SansSerif", Font.PLAIN, 1)
                } catch (e: IOException) {
                    Font("SansSerif", Font.PLAIN, 1)
                } catch (e: FontFormatException) {
                    Font("SansSerif", Font.PLAIN, 1)
                }
            }
            return bundledFont!!.deriveFont(size)
        }
    }

    enum class MarkerStyle {
        Square,
        Rectangle,
        Circle,
        Oval,
        None
    }

    enum class MarkerLabelStyle {
        Index,
        Name,
        None
    }

    enum class ScaleBarPosition {
        BottomLeft,
        BottomRight,
        TopLeft,
        TopRight
    }

    /** The colors in the order background, title, text, accent, secondary, frame, grid. */
    enum class ColorTheme(val colors: AnnotationColors) {
        White(AnnotationColors("000000", "ffffff", "a3a3a3", "e5e5e5", "d4d4d4", "525252", "5a5a5a")),
        Cyan(AnnotationColors("000000", "f0fafc", "8fa3a8", "22d3ee", "a5e8f3", "37535a", "45636b")),
        Red(AnnotationColors("000000", "faf2f2", "a89494", "f87171", "fca5a5", "5a3b3b", "664a4a")),
        Green(AnnotationColors("000000", "f2faf4", "94a899", "4ade80", "a7e8bc", "385441", "46654f")),
        Blue(AnnotationColors("000000", "f2f5fc", "949eb0", "60a5fa", "a9c8f5", "384a63", "485b78")),
        Aurora(AnnotationColors("0a0e14", "f2f5f9", "8b98a9", "5eead4", "a5b4fc", "3a4656", "435466")),
        Nebula(AnnotationColors("0d0a14", "f7f2fa", "a294b0", "f472b6", "a78bfa", "4a3f59", "554a66")),
        Gold(AnnotationColors("0e0c0a", "faf6ef", "a89f91", "f5b85b", "e8d5b0", "4f473b", "5c5344")),
        Hubble(AnnotationColors("080d10", "f1f6f6", "8a9ba0", "ff7a45", "4fb3bf", "35474e", "3f555d")),
        Mono(AnnotationColors("0b0b0c", "fafafa", "8e8e93", "ffffff", "c7c7cc", "48484b", "535357")),
        /** Dark texts on a white margin for printing, with bright colors for everything on the image. */
        Paper(AnnotationColors("ffffff", "14181d", "4a535e", "4dd8f0", "1f4e8c", "aab2bb", "7b8792", overlay = "e8ecf0")),
        /** Like [Paper] without colors, for black and white printing. */
        PaperMono(AnnotationColors("ffffff", "111111", "505050", "ffffff", "2b2b2b", "b0b0b0", "868686", overlay = "ececec"))
    }

    var magnitude: Optional<Double> = Optional.empty()
    var minObjectSize: Int = 50
    var title: String = ""
    var subtitle: String = ""
    var text: String = ""
    var whiteList: Optional<List<String>> = Optional.empty()
    var blackList: Optional<List<String>> = Optional.empty()
    var ignoreClipped: Boolean = true
    var grid: Boolean = false
    /** Grid spacing in degrees, 0 selects the spacing automatically. */
    var gridSpacing: Double = 0.0
    /** Draw short tick marks where the grid lines cross the border of the image. */
    var ticks: Boolean = false
    /** Write the RA/Dec of the grid lines next to the border of the image (in the margin). */
    var labels: Boolean = false
    var coordinateFontSizeFactor: Double = 0.6
    /** Draw an angular scale bar into a corner of the image. */
    var scaleBar: Boolean = false
    /** Length of the scale bar in degrees, 0 selects a round length automatically. */
    var scaleBarLength: Double = 0.0
    var scaleBarPosition: ScaleBarPosition = ScaleBarPosition.BottomLeft
    var markerStyle: MarkerStyle = MarkerStyle.Square
    var markerLabelStyle: MarkerLabelStyle = MarkerLabelStyle.Index
    var thumbnailSize: Int = 400
    var thumbnailMargin: Int = 20
    var brightnessGraphSize: Int = 200
    var baseFontSize: Double = 50.0
    var baseStrokeSize: Double = 3.0
    var titleFontSizeFactor: Double = 2.0
    var textFontSizeFactor: Double = 1.0
    var markerIndexFontSizeFactor: Double = 0.8
    var thumbnailLabelFontSizeFactor: Double = 1.2
    var thumbnailInfoFontSizeFactor: Double = 1.0
    var thumbnailIndexFontSizeFactor: Double = 0.8
    var titleColor: String = ""
    var subtitleColor: String = ""
    var textColor: String = ""
    var markerRectColor: String = ""
    var markerIndexColor: String = ""
    var thumbnailRectColor: String = ""
    var thumbnailLabelColor: String = ""
    var thumbnailInfoColor: String = ""
    var thumbnailIndexColor: String = ""
    var shadowColor: String = ""
    /** The color of the scale bar and the ticks on the image. */
    var overlayColor: String = ""
    /** The color of the margin around the image. */
    var backgroundColor: String = "000000"

    var titleFontSize = baseFontSize * titleFontSizeFactor
    var textFontSize = baseFontSize * textFontSizeFactor
    var markerIndexFontSize = baseFontSize * markerIndexFontSizeFactor
    var thumbnailLabelFontSize = baseFontSize * thumbnailLabelFontSizeFactor
    var thumbnailInfoFontSize = baseFontSize * thumbnailInfoFontSizeFactor
    var thumbnailIndexFontSize = baseFontSize * thumbnailIndexFontSizeFactor
    val coordinateFontSize get() = baseFontSize * coordinateFontSizeFactor

    var gridColor = ""
    var gridStrokeSize = baseStrokeSize * 0.5

    var brightnessGraphStrokeSize = baseStrokeSize * 0.5
    var brightnessGraphGridColor = ""
    var brightnessGraphGridStrokeSize = brightnessGraphStrokeSize

    /** The offsets are drawn on top of each other with [shadowOpacity], so the shadow gets softer to the outside. */
    val shadowOffsets: MutableList<PointXY> = mutableListOf(
        PointXY(-2, 0),
        PointXY(2, 0),
        PointXY(0, -2),
        PointXY(0, 2),
        PointXY(-1, -1),
        PointXY(1, -1),
        PointXY(-1, 1),
        PointXY(1, 1),
    )
    var shadowOpacity: Double = 0.35
    val markers = mutableListOf<Marker>()

    init {
        setColorTheme(ColorTheme.White)
    }

    fun setColors(colors: AnnotationColors) {
        backgroundColor = colors.background
        titleColor = colors.title
        subtitleColor = colors.text
        textColor = colors.text
        markerRectColor = colors.accent
        markerIndexColor = colors.accent
        thumbnailRectColor = colors.frame
        thumbnailLabelColor = colors.secondary
        thumbnailInfoColor = colors.text
        thumbnailIndexColor = colors.accent
        gridColor = colors.grid
        brightnessGraphGridColor = colors.grid
        shadowColor = colors.shadow
        overlayColor = colors.overlay
    }

    fun setColorTheme(colorTheme: ColorTheme) = setColors(colorTheme.colors)

    private fun arePointsOnSameSide(ra1: Double, dec1: Double, ra2: Double, dec2: Double): Boolean {
        val x1 = cos(Math.toRadians(ra1)) * cos(Math.toRadians(dec1))
        val y1 = sin(Math.toRadians(ra1)) * cos(Math.toRadians(dec1))
        val z1 = sin(Math.toRadians(dec1))

        val x2 = cos(Math.toRadians(ra2)) * cos(Math.toRadians(dec2))
        val y2 = sin(Math.toRadians(ra2)) * cos(Math.toRadians(dec2))
        val z2 = sin(Math.toRadians(dec2))

        val dotProduct = x1 * x2 + y1 * y2 + z1 * z2

        return dotProduct >= 0
    }

    fun addPlatesolve(inputImage: Image, wcsConverter: WCSConverter) {
        val (centerRa, centerDec) = wcsConverter.convertXYToRADec(inputImage.width/2.0, inputImage.height/2.0)

        val filteredNGCs = mutableListOf<DeepSkyObjects.NGC>()
        for (ngc in DeepSkyObjects.all()) {
            val (x, y) = wcsConverter.convertRADecToXY(ngc.ra, ngc.dec)
            if (x in 0.0..inputImage.width.toDouble() &&
                y in 0.0..inputImage.height.toDouble() &&
                arePointsOnSameSide(ngc.ra, ngc.dec, centerRa, centerDec) &&
                (!whiteList.isPresent || whiteList.get().contains(ngc.name) || whiteList.get().contains(ngc.messierOrName))) {
                filteredNGCs += ngc
            }
        }
        if (magnitude.isPresent) {
            filteredNGCs.removeIf { ngc ->
                val mag = ngc.mag
                if (mag == null) {
                    // objects without magnitude (nebulae) are shown when they are large enough
                    val size = ngc.majAx ?: ngc.minAx
                    size == null || wcsConverter.convertDegreeToLength(size).absoluteValue < minObjectSize
                } else {
                    mag > magnitude.get()
                }
            }
        }
        filteredNGCs.removeIf { ngc -> ngc.type == "*" || ngc.type == "Other" || ngc.type == "Dup" || ngc.type == "NonEx" }
        if (blackList.isPresent) {
            filteredNGCs.removeIf { ngc -> blackList.get().contains(ngc.name) || blackList.get().contains(ngc.messierOrName)}
        }
        filteredNGCs.sortBy { it.mag ?: Double.MAX_VALUE }

        title = if(title.isBlank() && filteredNGCs.isNotEmpty()) {
            filteredNGCs.sortedBy { it.mag ?: 99.9 }.take(3).joinToString(" ") { it.messierOrName }
        } else {
            title
        }
        subtitle = subtitle.ifBlank { "${formatDegreesToHMS(centerRa)} ${formatDegreesToDMS(centerDec)}" }

        filteredNGCs.forEach { ngc ->
            val (x, y) = wcsConverter.convertRADecToXY(ngc.ra, ngc.dec)
            val name = ngc.messierOrName
            val info1 = "${ngc.typeEnglish}" + if (ngc.mag != null) " ${ngc.mag}mag" else ""
            val info2 = "${formatDegreesToHMS(ngc.ra)} ${formatDegreesToDMS(ngc.dec)}"
            val pixelX = x.toInt()
            val pixelY = y.toInt()
            val majAx = ngc.majAx ?: ngc.minAx
            val minAx = ngc.minAx ?: ngc.majAx
            val posAngle = ngc.posAngle?.let { wcsConverter.convertPositionAngle(ngc.ra, ngc.dec, it) } ?: 0.0
            val pixelMajAx =
                if (majAx != null) wcsConverter.convertDegreeToLength(majAx).absoluteValue.toInt() else minObjectSize
            val pixelMinAx =
                if (minAx != null) wcsConverter.convertDegreeToLength(minAx).absoluteValue.toInt() else minObjectSize
            val pixelSize = if (majAx != null && minAx != null) {
                max(
                    wcsConverter.convertDegreeToLength(max(majAx, minAx)).absoluteValue.toInt(),
                    minObjectSize
                )
            } else minObjectSize

            addMarker(Marker(name, pixelX, pixelY, pixelSize, info1, info2, pixelMajAx, pixelMinAx, posAngle))
        }
    }

    fun addMarker(marker: Marker) {
        markers.add(marker)
    }

    fun annotate(inputImage: Image, wcsConverter: WCSConverter? = null): Image {
        var titleFontHeight = 0
        var textFontHeight = 0
        var thumbnailLabelFontHeight = 0
        var thumbnailInfoFontHeight = 0
        var coordinateLabelHeight = 0
        val coordinateLabelWidth = mutableMapOf<BorderLabel.Side, Int>()

        val gridLines = if ((grid || ticks || labels) && wcsConverter != null) {
            computeCoordinateGrid(wcsConverter, inputImage.width, inputImage.height, gridSpacing)
        } else {
            emptyList()
        }
        val scaleBarToDraw = if (scaleBar && wcsConverter != null) {
            computeScaleBar(wcsConverter, inputImage.width, inputImage.height, scaleBarLength)
        } else {
            null
        }
        val borderLabels = if (ticks || labels) computeBorderLabels(gridLines, inputImage.width, inputImage.height) else emptyList()

        graphics(inputImage, 0, 0, 0, 0) { graphics, width, height, offsetX, offsetY ->
            graphics.font = loadBundledFont(1f)
            if (title.isNotBlank() || subtitle.isNotBlank()) {
                graphics.font = graphics.font.deriveFont(titleFontSize.toFloat())
                titleFontHeight = graphics.fontMetricsCP.height
            }

            if (text.isNotBlank()) {
                graphics.font = graphics.font.deriveFont(textFontSize.toFloat())
                textFontHeight = graphics.fontMetricsCP.height
            }

            graphics.font = graphics.font.deriveFont(thumbnailLabelFontSize.toFloat())
            thumbnailLabelFontHeight = graphics.fontMetricsCP.height

            graphics.font = graphics.font.deriveFont(thumbnailInfoFontSize.toFloat())
            thumbnailInfoFontHeight = graphics.fontMetricsCP.height

            if (labels) {
                graphics.font = graphics.font.deriveFont(coordinateFontSize.toFloat())
                coordinateLabelHeight = graphics.fontMetricsCP.height
                for (label in borderLabels) {
                    coordinateLabelWidth.merge(label.side, graphics.fontMetricsCP.stringWidth(label.text), ::maxOf)
                }
            }
        }

        val coordinateGap = (coordinateFontSize * 0.3).roundToInt()
        fun labelExtra(side: BorderLabel.Side, size: Int) = if (labels && side in coordinateLabelWidth) size + coordinateGap else 0
        val extraLeft = labelExtra(BorderLabel.Side.Left, coordinateLabelWidth[BorderLabel.Side.Left] ?: 0)
        val extraRight = labelExtra(BorderLabel.Side.Right, coordinateLabelWidth[BorderLabel.Side.Right] ?: 0)
        val extraTop = labelExtra(BorderLabel.Side.Top, coordinateLabelHeight)
        val extraBottom = labelExtra(BorderLabel.Side.Bottom, coordinateLabelHeight)
        // labels at the top and bottom are centered on the line and may stick out sideways
        val halfHorizontalLabel = maxOf(coordinateLabelWidth[BorderLabel.Side.Top] ?: 0, coordinateLabelWidth[BorderLabel.Side.Bottom] ?: 0) / 2

        val textHeight = textFontHeight * text.lines().size

        val thumbnailColWidth = thumbnailSize + thumbnailMargin
        val thumbnailRowHeight = thumbnailSize + thumbnailMargin + thumbnailLabelFontHeight + thumbnailInfoFontHeight + thumbnailInfoFontHeight + brightnessGraphSize
        val thumbnailCols = inputImage.width / thumbnailColWidth
        val thumbnailRows = ceil(markers.size.toDouble() / thumbnailCols).toInt()

        val marginTop = thumbnailMargin + titleFontHeight + textHeight + extraTop
        val marginLeft = max(thumbnailMargin + extraLeft, halfHorizontalLabel)
        val marginBottom = thumbnailRows * thumbnailRowHeight + thumbnailMargin + extraBottom
        val marginRight = max(thumbnailMargin + extraRight, halfHorizontalLabel)

        return graphics(inputImage, marginTop, marginLeft, marginBottom, marginRight, java.awt.Color(backgroundColor.toInt(16)), antialias = true) { graphics, width, height, offsetX, offsetY ->
            val thumbnailStartX = offsetX
            val thumbnailStartY = offsetY + inputImage.height + extraBottom + thumbnailMargin + thumbnailLabelFontHeight + thumbnailInfoFontHeight + thumbnailInfoFontHeight

            var thumbnailX = thumbnailStartX
            var thumbnailY = thumbnailStartY
            var thumbnailIndex = 1

            var textY = 0

            graphics.stroke = java.awt.BasicStroke(baseStrokeSize.toFloat())
            val titleFont = loadBundledFont(titleFontSize.toFloat())
            val textFont = loadBundledFont(textFontSize.toFloat())
            val markerIndexFont = loadBundledFont(markerIndexFontSize.toFloat())
            val thumbnailLabelFont = loadBundledFont(thumbnailLabelFontSize.toFloat())
            val thumbnailInfoFont = loadBundledFont(thumbnailInfoFontSize.toFloat())
            val thumbnailIndexFont = loadBundledFont(thumbnailIndexFontSize.toFloat())

            val lightBackground = java.awt.Color(backgroundColor.toInt(16)).let { 0.299 * it.red + 0.587 * it.green + 0.114 * it.blue > 127 }
            val shadowColor = java.awt.Color(shadowColor.toInt(16)).let {
                java.awt.Color(it.red, it.green, it.blue, (shadowOpacity * 255).roundToInt())
            }
            /** Only for drawing on the image and the thumbnails: in the margin a shadow would blur the texts on a light background. */
            fun Graphics2D.drawShadow(drawFunc: (dx: Int, dy: Int) -> Unit) {
                val color = this.color
                this.color = shadowColor
                for (shadowOffset in shadowOffsets) {
                    drawFunc(shadowOffset.x, shadowOffset.y)
                }
                this.color = color
                drawFunc(0, 0)
            }

            if (gridLines.isNotEmpty()) {
                graphics.clipRect(offsetX, offsetY, inputImage.width, inputImage.height)
                if (grid) {
                    graphics.color = java.awt.Color(gridColor.toInt(16))
                    graphics.stroke = java.awt.BasicStroke(gridStrokeSize.toFloat())
                    for (gridLine in gridLines) {
                        for (segment in gridLine.segments) {
                            val path = java.awt.geom.Path2D.Double()
                            segment.forEachIndexed { index, (x, y) ->
                                if (index == 0) path.moveTo(x + offsetX, y + offsetY) else path.lineTo(x + offsetX, y + offsetY)
                            }
                            graphics.draw(path)
                        }
                    }
                }
                if (ticks) {
                    graphics.color = java.awt.Color(overlayColor.toInt(16))
                    graphics.stroke = java.awt.BasicStroke((baseStrokeSize * 0.7).toFloat())
                    val tickLength = coordinateFontSize * 0.6
                    for (label in borderLabels) {
                        val p = label.position
                        val line = when (label.side) {
                            BorderLabel.Side.Left -> java.awt.geom.Line2D.Double(offsetX.toDouble(), offsetY + p, offsetX + tickLength, offsetY + p)
                            BorderLabel.Side.Right -> java.awt.geom.Line2D.Double(offsetX + inputImage.width - tickLength, offsetY + p, offsetX + inputImage.width.toDouble(), offsetY + p)
                            BorderLabel.Side.Top -> java.awt.geom.Line2D.Double(offsetX + p, offsetY.toDouble(), offsetX + p, offsetY + tickLength)
                            BorderLabel.Side.Bottom -> java.awt.geom.Line2D.Double(offsetX + p, offsetY + inputImage.height - tickLength, offsetX + p, offsetY + inputImage.height.toDouble())
                        }
                        graphics.draw(line)
                    }
                }
                graphics.setClip(java.awt.Rectangle(0, 0, width, height))
            }

            if (labels && borderLabels.isNotEmpty()) {
                graphics.color = java.awt.Color(textColor.toInt(16))
                graphics.font = loadBundledFont(coordinateFontSize.toFloat())
                val metrics = graphics.fontMetricsCP
                for (label in borderLabels) {
                    val stringWidth = metrics.stringWidth(label.text)
                    val p = label.position.roundToInt()
                    val (x, y) = when (label.side) {
                        BorderLabel.Side.Left -> Pair(offsetX - coordinateGap - stringWidth, offsetY + p + metrics.height / 2 - metrics.descent)
                        BorderLabel.Side.Right -> Pair(offsetX + inputImage.width + coordinateGap, offsetY + p + metrics.height / 2 - metrics.descent)
                        BorderLabel.Side.Top -> Pair(offsetX + p - stringWidth / 2, offsetY - coordinateGap - metrics.descent)
                        BorderLabel.Side.Bottom -> Pair(offsetX + p - stringWidth / 2, offsetY + inputImage.height + coordinateGap + metrics.height - metrics.descent)
                    }
                    graphics.drawStringCP(label.text, x, y)
                }
                graphics.stroke = java.awt.BasicStroke(baseStrokeSize.toFloat())
            }

            if (scaleBarToDraw != null) {
                graphics.color = java.awt.Color(overlayColor.toInt(16))
                graphics.stroke = java.awt.BasicStroke(baseStrokeSize.toFloat())
                graphics.font = loadBundledFont(coordinateFontSize.toFloat())
                val metrics = graphics.fontMetricsCP
                val corner = (coordinateFontSize * 0.8).roundToInt()
                val cap = (coordinateFontSize * 0.4).roundToInt()
                val barLength = scaleBarToDraw.lengthPixels.roundToInt()
                val atBottom = scaleBarPosition == ScaleBarPosition.BottomLeft || scaleBarPosition == ScaleBarPosition.BottomRight
                val atLeft = scaleBarPosition == ScaleBarPosition.BottomLeft || scaleBarPosition == ScaleBarPosition.TopLeft
                val barX = if (atLeft) offsetX + corner else offsetX + inputImage.width - corner - barLength
                val barY = if (atBottom) offsetY + inputImage.height - corner else offsetY + corner
                val textX = barX + barLength / 2 - metrics.stringWidth(scaleBarToDraw.label) / 2
                val textY = if (atBottom) {
                    barY - cap - coordinateGap - metrics.descent
                } else {
                    barY + cap + coordinateGap + metrics.height - metrics.descent
                }
                graphics.drawShadow { dx, dy ->
                    graphics.drawLine(barX + dx, barY + dy, barX + barLength + dx, barY + dy)
                    graphics.drawLine(barX + dx, barY - cap + dy, barX + dx, barY + cap + dy)
                    graphics.drawLine(barX + barLength + dx, barY - cap + dy, barX + barLength + dx, barY + cap + dy)
                    graphics.drawStringCP(scaleBarToDraw.label, textX + dx, textY + dy)
                }
            }

            for (marker in markers) {
                if (ignoreClipped) {
                    if (marker.x - marker.size / 2 < 0 || marker.x + marker.size / 2 > inputImage.width || marker.y - marker.size / 2 < 0 || marker.y + marker.size / 2 > inputImage.height) {
                        continue
                    }
                }

                val inputCrop = inputImage.cropCenter(marker.size / 2, marker.x, marker.y, false).scaleTo(thumbnailSize, thumbnailSize, scaling = Scaling.Nearest)
                val crop = toBufferedImage(inputCrop)
                if (thumbnailX + thumbnailSize > width) {
                    thumbnailX = thumbnailStartX
                    thumbnailY += thumbnailRowHeight
                }
                graphics.color = java.awt.Color(markerIndexColor.toInt(16))
                graphics.font = markerIndexFont
                val markerLabel = when (markerLabelStyle) {
                    MarkerLabelStyle.Index -> thumbnailIndex.toString()
                    MarkerLabelStyle.Name -> marker.name
                    MarkerLabelStyle.None -> ""
                }
                val markerMetrics = graphics.fontMetricsCP
                when (markerStyle) {
                    MarkerStyle.Square -> {
                        graphics.drawShadow { dx, dy ->
                            graphics.drawStringCP(markerLabel, offsetX + marker.x - marker.size / 2 + dx, offsetY + marker.y - marker.size / 2 - markerMetrics.descent + dy)
                        }
                    }

                    else -> {
                        val stringWidth = markerMetrics.stringWidth(markerLabel)
                        graphics.drawShadow { dx, dy ->
                            graphics.drawStringCP(markerLabel, offsetX + marker.x - stringWidth / 2 + dx, offsetY + marker.y - marker.size / 2 - markerMetrics.descent + dy)
                        }
                    }
                }

                graphics.color = java.awt.Color(markerRectColor.toInt(16))
                when (markerStyle) {
                    MarkerStyle.Square -> {
                        graphics.drawShadow { dx, dy ->
                            graphics.drawRect(offsetX + marker.x - marker.size / 2 + dx, offsetY + marker.y - marker.size / 2 + dy, marker.size, marker.size)
                        }

                    }

                    MarkerStyle.Rectangle -> {
                        val backupTransform = graphics.transform
                        graphics.translate(offsetX + marker.x, offsetY + marker.y)
                        graphics.rotate(Math.toRadians(marker.posAngle))
                        graphics.drawShadow { dx, dy ->
                            graphics.drawRect(-marker.majAx / 2 + dx, -marker.minAx / 2 + dy, marker.majAx, marker.minAx)
                        }
                        graphics.transform = backupTransform
                    }

                    MarkerStyle.Circle -> {
                        graphics.drawShadow { dx, dy ->
                            graphics.drawOval(offsetX + marker.x - marker.size / 2 + dx, offsetY + marker.y - marker.size / 2 + dy, marker.size, marker.size)
                        }
                    }

                    MarkerStyle.Oval -> {
                        graphics.drawShadow { dx, dy ->
                            val backupTransform = graphics.transform
                            graphics.translate(offsetX + marker.x, offsetY + marker.y)
                            graphics.rotate(Math.toRadians(marker.posAngle))
                            graphics.drawOval(-marker.majAx / 2 + dx, -marker.minAx / 2 + dy, marker.majAx, marker.minAx)
                            graphics.transform = backupTransform
                        }
                    }

                    MarkerStyle.None -> {}
                }

                graphics.drawImage(crop, thumbnailX, thumbnailY, null)

                graphics.color = java.awt.Color(thumbnailLabelColor.toInt(16))
                setAdaptiveFont(graphics, thumbnailLabelFont, marker.name, thumbnailSize)
                graphics.drawStringCP(marker.name, thumbnailX, thumbnailY - thumbnailInfoFontHeight - thumbnailInfoFontHeight - graphics.fontMetricsCP.descent)

                graphics.color = java.awt.Color(thumbnailInfoColor.toInt(16))
                setAdaptiveFont(graphics, thumbnailInfoFont, marker.info1, thumbnailSize)
                val infoMetrics = graphics.fontMetricsCP
                graphics.drawStringCP(marker.info1, thumbnailX, thumbnailY - infoMetrics.height - infoMetrics.descent)
                setAdaptiveFont(graphics, thumbnailInfoFont, marker.info2, thumbnailSize)
                graphics.drawStringCP(marker.info2, thumbnailX, thumbnailY - graphics.fontMetricsCP.descent)

                if (markerLabelStyle == MarkerLabelStyle.Index) {
                    graphics.color = java.awt.Color(thumbnailIndexColor.toInt(16))
                    setAdaptiveFont(graphics, thumbnailIndexFont, markerLabel, thumbnailSize / 4)
                    graphics.drawShadow { dx, dy ->
                        graphics.drawStringCP(markerLabel, thumbnailX + baseStrokeSize.roundToInt() + dx, thumbnailY + baseStrokeSize.roundToInt() + graphics.fontMetricsCP.height + dy)
                    }
                }

                graphics.color = java.awt.Color(thumbnailRectColor.toInt(16))
                graphics.stroke = java.awt.BasicStroke(gridStrokeSize.toFloat())
                graphics.drawRect(thumbnailX, thumbnailY, crop.width, crop.height)

                if (brightnessGraphSize > 0) {
                    graphics.color = java.awt.Color(brightnessGraphGridColor.toInt(16))
                    graphics.stroke = java.awt.BasicStroke(brightnessGraphGridStrokeSize.toFloat())

                    //val inputCropChannel = inputCrop[Channel.Gray]
                    val graphX = thumbnailX
                    val graphY = thumbnailY + thumbnailSize

                    val gridStepsX = 10
                    val gridStepsY = 4
                    for (step in 1 until gridStepsX) {
                        graphics.drawLine(graphX + crop.width * step / gridStepsX, graphY, graphX + crop.width * step / gridStepsX, graphY + brightnessGraphSize)
                    }
                    for (step in 1 until gridStepsY) {
                        graphics.drawLine(graphX, graphY + brightnessGraphSize * step / gridStepsY, graphX + crop.width, graphY + brightnessGraphSize * step / gridStepsY)
                    }

                    for (channel in listOf(Channel.Red, Channel.Green, Channel.Blue)) {
                        val inputCropChannel = inputCrop[channel]

                        graphics.color = java.awt.Color(
                            when (channel) {
                                Channel.Red -> (if (lightBackground) "c92a2a" else "ff6b6b").toInt(16)
                                Channel.Green -> (if (lightBackground) "2b8a3e" else "5fd38d").toInt(16)
                                Channel.Blue -> (if (lightBackground) "1c5fd0" else "5b9dff").toInt(16)
                                else -> "888888".toInt(16)
                            }
                        )
                        graphics.stroke = java.awt.BasicStroke(brightnessGraphStrokeSize.toFloat())

                        var lastY = 0
                        for (x in 0 until crop.width) {
                            val value = inputCropChannel[x, crop.height / 2]
                            val y = ((1.0 - value) * (brightnessGraphSize - baseStrokeSize) + baseStrokeSize).toInt()
                            if (x > 0) {
                                graphics.drawLine(graphX + x - 1, graphY + lastY, graphX + x, graphY + y)
                            }
                            lastY = y
                        }
                    }

                    graphics.stroke = java.awt.BasicStroke(baseStrokeSize.toFloat())
                    graphics.color = java.awt.Color(thumbnailRectColor.toInt(16))
                    graphics.drawRect(graphX, graphY, crop.width, brightnessGraphSize)
                }

                thumbnailX += thumbnailSize + thumbnailMargin
                thumbnailIndex++
            }

            if (title.isNotBlank() || subtitle.isNotBlank()) {
                setAdaptiveFont(graphics, titleFont, title, inputImage.width)
                textY += titleFontHeight
                var titleWidth = graphics.fontMetricsCP.stringWidth(title)
                var subtitleWidth = inputImage.width - titleWidth
                if (subtitleWidth < inputImage.width / 3) {
                    subtitleWidth = inputImage.width / 3
                    titleWidth = inputImage.width - subtitleWidth
                }
                graphics.color = java.awt.Color(titleColor.toInt(16))
                setAdaptiveFont(graphics, titleFont, title, titleWidth)
                graphics.drawStringCP(title, offsetX, textY)

                graphics.color = java.awt.Color(subtitleColor.toInt(16))
                setAdaptiveFont(graphics, titleFont, subtitle, subtitleWidth)
                subtitleWidth = graphics.fontMetricsCP.stringWidth(subtitle)
                graphics.drawStringCP(subtitle, offsetX + inputImage.width - subtitleWidth, textY)
            }

            if (text.isNotBlank()) {
                graphics.color = java.awt.Color(textColor.toInt(16))
                for (textLine in text.lines()) {
                    textY += textFontHeight
                    graphics.font = textFont
                    graphics.drawStringCP(textLine, offsetX, textY)
                }
            }

            graphics.color = java.awt.Color(thumbnailRectColor.toInt(16))
            graphics.stroke = java.awt.BasicStroke(baseStrokeSize.toFloat())
            graphics.drawRect(offsetX, offsetY, inputImage.width, inputImage.height)
        }
    }

    fun setAdaptiveFont(graphics: Graphics2D, font: Font, text: String, maxWidth: Int) {
        graphics.font = font
        val width = graphics.fontMetricsCP.stringWidth(text)
        if (width > maxWidth) {
            val correctedFontSize = font.size.toDouble() * maxWidth / width
            graphics.font = font.deriveFont(correctedFontSize.toFloat())
        }
    }

    data class Marker(
        val name: String,
        val x: Int,
        val y: Int,
        val size: Int,
        val info1: String,
        val info2: String,
        val majAx: Int = size,
        val minAx: Int = size,
        /** Direction of the major axis in the image, in degrees clockwise from horizontal. */
        val posAngle: Double = 0.0
    )

    fun formatDegreesToHMS(degrees: Double): String = formatRa(degrees, 1)

    fun formatDegreesToDMS(degrees: Double): String = formatDec(degrees, 1)
}
