package ch.obermuhlner.kimage.astro.annotate

/**
 * The colors of an annotated image by role, as RGB hex codes without `#`.
 */
data class AnnotationColors(
    /** The margin around the image, not the image itself. */
    val background: String,
    val title: String,
    /** Subtitle, additional text, object information and coordinate labels, all in the margin. */
    val text: String,
    /** Markers in the image and their index. */
    val accent: String,
    /** Names of the objects. */
    val secondary: String,
    /** Borders of the image, the thumbnails and the brightness graphs. */
    val frame: String,
    /** Coordinate grid and the grid of the brightness graphs. */
    val grid: String,
    /** Soft shadow behind everything that is drawn on the image and the thumbnails. */
    val shadow: String = "000000",
    /** Scale bar and ticks, which are drawn on the image. */
    val overlay: String = text,
)
