# Annotation Configuration

[Back to the README](../README.md)

The workflow templates annotate every image with the title (`{targetName}`), the exposure (`{integration}`, for example `68x180s = 3h24m`) and a frame.
The object markers, the RA/Dec grid and the scale bar need a plate solution: for image sets with small targets or several
identifiable objects (galaxy fields, clusters) uncomment the `platesolve` section and the `coordinates` and `platesolveMarkers`
blocks of the `annotate` section in the generated configuration (needs ASTAP). For a single large target the plain annotation is enough.

<img src="images/readme_annotated.jpg" width="600" alt="Annotated image of Markarian's Chain with coordinate grid, object markers, scale bar and object close-ups">

*Markarian's Chain, 275 x 30 s, with `coordinates` and `platesolveMarkers` enabled and `colorTheme: Aurora`.*

```yaml
annotate:
  enabled: true                 # Whether to create annotated images (the templates set it to true)
  annotatedOutputDirectory: "astro-process/annotated" # Output directory
  decorate:                     # Text and marker decorations
    enabled: true               # Whether to add decorations
    title: "{targetName}"       # Main title (supports tokens like {targetName})
    subtitle: "{integration}"   # Subtitle (supports tokens), e.g. 68x180s = 3h24m
    text: ""                    # Additional text (optional)
    colorTheme: "Aurora"        # Aurora, Nebula, Gold, Hubble, Mono, Paper, PaperMono, White, Cyan, Red, Green, Blue (default: Green)
    colorThemes: []             # Several themes, wins over colorTheme, e.g. [Aurora, Paper] (see Annotation Colors)
    colors:                     # Replace single colors of the theme (optional, see Annotation Colors)
      accent: null              # Hex color code without #, null = color of the theme
    grid: false                 # Same as coordinates.grid (kept for older configurations)
    coordinates:                # Coordinate grid (needs a plate solved image)
      grid: false               # Overlay a RA/Dec grid on the image
      spacing: 0.0              # Grid spacing in degrees (0 = automatic, adapted to the field of view)
      ticks: false              # Short tick marks where the grid lines cross the image border
      labels: false             # RA/Dec labels at the image border (enlarges the margin)
      scaleBar: false           # Angular scale bar in a corner of the image
      scaleBarLength: 0.0       # Length of the scale bar in degrees (0 = automatic round value)
      scaleBarPosition: "BottomLeft" # BottomLeft, BottomRight, TopLeft, TopRight
    platesolveMarkers:          # Auto-markers from plate solve results
      enabled: true             # Whether to add markers for detected objects
      magnitude: 10.0           # Only show objects brighter than this magnitude (default: no limit)
      minObjectSize: 50         # Minimum object size in pixels to display
      whiteList: null           # Only show these object names (null = show all)
      blackList: null           # Never show these object names (null = block none)
    markerStyle: "Square"       # Square, Rectangle, Circle, Oval, None (default: Rectangle)
    markerLabelStyle: "Index"   # Index, Name, None
    markers:                    # List of manually placed markers
      - name: "Star Name"       # Marker name
        x: 100                  # X coordinate
        y: 100                  # Y coordinate
        size: 100               # Marker size
        info1: "Additional info" # Extra information line 1
        info2: "More info"      # Extra information line 2
  draw:                         # Custom drawing operations
    enabled: false              # Whether to enable custom drawing
    margin:                     # Margins for drawing area
      top: 0                    # Top margin
      left: 0                   # Left margin
      bottom: 0                 # Bottom margin
      right: 0                  # Right margin
    steps:                      # Drawing steps (executed in order)
      - color:                  # Set drawing color
          color: "ffffff"       # Hex color code (without #)
      - stroke:                 # Set stroke width
          width: 1.0            # Stroke width in pixels
      - fontSize:               # Set font size
          size: 12.0            # Font size in points (default 1.0)
      - line:                   # Draw line
          x1: 0                 # Start X coordinate
          y1: 0                 # Start Y coordinate
          x2: 100               # End X coordinate
          y2: 100               # End Y coordinate
      - rectangle:              # Draw rectangle
          x: 0                  # X coordinate
          y: 0                  # Y coordinate
          width: 100            # Rectangle width
          height: 100           # Rectangle height
      - text:                   # Draw text
          x: 10                 # X coordinate
          y: 20                 # Y coordinate
          text: "Hello World"   # Text to draw (supports tokens)
```

## Deep Sky Object Catalog

`platesolveMarkers` looks up the objects in the bundled catalog `NGC.csv` (about 19,500 objects):
Messier, NGC and IC objects (OpenNGC), Sharpless, Lynds dark (LDN, with the Barnard numbers) and bright nebulae (LBN),
van den Bergh reflection nebulae, Green supernova remnants, open clusters, Harris globular clusters,
Hickson compact groups and the globular clusters of M31. Objects that are in several catalogs appear once, the other names
are searched as common names (for example `Sh2-281` finds the Orion Nebula).

- With `magnitude` set, objects without magnitude (nebulae, dark clouds) are shown when they are at least `minObjectSize` pixels large.
- The markers have the size of the object in the catalog, at least `minObjectSize` for `Square` and `Circle`. `Rectangle` and `Oval` show its length, width and direction.
- An object is not marked if its marker does not fit completely into the image.
- Duplicate and non-existent catalog entries are never marked.
- The catalog is generated by `tools/generate_ngc_csv.py` (see `tools/README.md`). It is derived from
  [OpenNGC](https://github.com/mattiaverga/OpenNGC) (CC-BY-SA-4.0, Mattia Verga) and tables of NASA HEASARC (the original authors are
  Lynds, Sharpless, van den Bergh, Green, Dias, Harris, Hickson, Galleti et al.).

## Annotation Colors

`annotate.decorate.colorTheme` selects the colors of the texts, markers, lines and the margin around the image. It never changes the image itself.

| Theme | Look |
|---|---|
| `Aurora` | Mint markers and periwinkle names on a blue-black margin (used by the workflow templates) |
| `Nebula` | Pink markers and violet names, fits emission nebulae |
| `Gold` | Warm gold, fits galaxies |
| `Hubble` | Orange markers and teal names, fits SHO images |
| `Mono` | Only white and gray, leaves the color to the image |
| `Paper` | For printing: dark texts on a white margin, cyan markers and a light scale bar on the image |
| `PaperMono` | Like `Paper` without colors, for black and white printing |
| `White`, `Cyan`, `Red`, `Green`, `Blue` | One color with neutral texts on a black margin (`Green` is used if `colorTheme` is missing) |

`White` has white texts on a **black** margin. For a white margin use `Paper` or `PaperMono`.
The white margin makes the sky look darker, and prints are often darker than the screen: brighten the image a little for printing if needed.
The curves of the brightness graphs stay red, green and blue in every theme, they are darker on a light `background`.

`annotate.decorate.colorThemes` writes several versions of the annotated image, for example one for the screen and one for printing:

```yaml
annotate:
  decorate:
    colorThemes: [Aurora, Paper]
```

- `colorThemes` wins over `colorTheme`. If it is missing or empty, `colorTheme` is used.
- The **first** theme is the normal annotated image: it has the normal file name (`M42_RGB.jpg`), uses `colors` and is copied to the [Gallery](commands.md#gallery).
- The other themes are additional versions with the theme as suffix (`M42_RGB_Paper.jpg`). They do not use `colors`, are not copied to the gallery
  and have no own `.wcs` file (it is the same as the one of the first theme).
- The `draw` steps are the same in all versions, so a white `draw` text is not visible on the margin of `Paper`.
- A theme that is listed twice stops the processing at the start. The files of a theme that you remove from the list are not deleted.
- To add a theme to a finished session run `kimage-astro-process process --from-stacked`.

`annotate.decorate.colors` replaces single colors of the theme. All keys are optional, the others keep the color of the theme.
This example shows all keys with the colors of `Aurora`:

```yaml
annotate:
  decorate:
    colorTheme: "Aurora"
    colors:
      background: "0a0e14"      # Margin around the image ("000000" for a black margin)
      title: "f2f5f9"           # Title
      text: "8b98a9"            # Subtitle, text, object information and coordinate labels (in the margin)
      accent: "5eead4"          # Markers in the image and their index
      secondary: "a5b4fc"       # Object names
      frame: "3a4656"           # Borders of the image and the object close-ups
      grid: "435466"            # Coordinate grid and the grid of the brightness graphs
      shadow: "000000"          # Soft shadow behind everything drawn on the image and the close-ups
      overlay: "8b98a9"         # Scale bar and ticks on the image (if missing: text, or the color of the theme for Paper and PaperMono)
```

The colors are hex codes with 6 digits without `#` (YAML treats the text after an unquoted ` #` as a comment). An invalid color stops the processing at the start.

The texts use the bundled font [Inter](https://rsms.me/inter/) (SIL Open Font License 1.1, see `src/main/resources/Inter-LICENSE.txt`).

## Coordinate Grid, Ticks, Labels and Scale Bar

`annotate.decorate.coordinates` draws the sky coordinates (RA/Dec) and the angular size onto the annotated image.
It has four independent parts that can be combined freely:

| Key | Effect |
|---|---|
| `grid` | Thin lines of constant RA and Dec across the image. |
| `ticks` | Short marks at the image border where the grid lines cross it. |
| `labels` | The RA/Dec value of each line, written next to the border. The margin around the image is enlarged to make room. |
| `scaleBar` | A bar in a corner of the image with the angle it covers, for example `10′`, to judge sizes on the sky. |

For example, to get only labelled ticks at the border without lines across the image:

```yaml
annotate:
  enabled: true
  decorate:
    enabled: true
    coordinates:
      ticks: true
      labels: true
```

Requirements and behaviour:

- The image must be plate solved (see Platesolve Configuration) and `annotate.decorate.enabled` must be `true`.
  Without a plate solution nothing is drawn (the title, markers etc. are still created).
- `spacing: 0` (the default) chooses the spacing from the field of view, aiming at about 5 lines across the image.
  RA lines are placed at round steps of hours, minutes or seconds, Dec lines at round steps of degrees, arcminutes or arcseconds.
  A `spacing` greater than 0 (in degrees) is used exactly for the Dec lines. The RA lines use the round time step that is
  closest to the same angular distance at the declination of the image center, so the grid cells stay roughly square.
- The labels show only as much precision as the spacing needs, for example `5h35m` and `-5°30′`, or `5h35m20s` and `-5°00′20″` for a fine grid.
  Dec labels are on the left border and RA labels on the bottom border. In a rotated image, a line that does not reach
  that border is labelled at the border it does cross (right or top).
- Lines never wrap around the sky: parts of the sky that cannot be shown (more than 90° from the image center) are not drawn.
  This also works for images that contain a celestial pole or cross RA 0h.
- The scale bar is placed in the image corner given by `scaleBarPosition` and does not change the size of the image.
  With `scaleBarLength: 0` its length is a round angle (arcseconds, arcminutes or degrees) that covers about a fifth of the image width;
  a `scaleBarLength` greater than 0 (in degrees) is used exactly. The bar is omitted if it would cover more than 90% of the image width.
  The length is measured on the sky at the image center, so it does not depend on the rotation of the image.
- The colors follow `colorTheme` and `colors`, see [Annotation Colors](#annotation-colors).
- `annotate.decorate.grid: true` from older configurations still works and is the same as `coordinates.grid: true`.

### Tokens in annotation texts

`title`, `subtitle`, `text` and the `draw` texts accept all tokens of `output.outputName`, see [Output Configuration](configuration.md#output-configuration).
Three tokens describe the whole stack, calculated from every stacked frame (rejected frames do not count) and for a mosaic from all panels:

| Token | Stack | Text |
|---|---|---|
| `{integration}` | One exposure time | `68x180s = 3h24m` |
| | Two exposure times | `104x60s + 2x120s = 1h48m` |
| | More than two exposure times | `708x = 22h53m` |
| | The exposure time of any frame is unknown | `31x` |
| `{totalExposure}` | | `3h24m` (rounded to minutes from one hour; empty if any exposure time is unknown) |
| `{dateRange}` | One night, also past midnight | `2026-12-16` |
| | Several nights | `2023-10-11 - 2025-09-18` |

```yaml
annotate:
  decorate:
    title: "{targetName}"
    subtitle: "{integration}"
    text: "{dateRange}"
```

- **Do not use `{stackedCount}x{exposureTime}` for mixed exposures:** `{exposureTime}` is a part of the file name of the *first* frame only.
  The log has a warning if the frames have different exposure times and an annotation uses `{exposureTime}`.
- **Exposure time:** FITS `EXPTIME` or `EXPOSURE`, or else a part of the file name such as `180.0s` or `500ms`.
- **Nights:** frames that are more than 6 hours apart belong to different nights. A night has the date of its first frame.
  If the time of any frame is unknown, the first and the last date are used.
- **Changing only the texts:** run `kimage-astro-process process --from-stacked`. For a stack made before version 5.11.0 the values come from the names of the
  frames, and the last date can be one day late; run a normal `kimage-astro-process process` once to correct it.

Annotations show some values in a tidier form, the file names use the unchanged values:

| Token | File name | Annotation |
|---|---|---|
| `{exposureTime}` | `180.0s` | `180s` |
| `{temperature}` | `-10.1C` | `-10°C` |
| `{calibration}` | `bias,flat` | `bias, flat` |
| `{ra}` | `05h 35m 17.30s` | `05h35m17s` |
| `{dec}` | `-05° 23' 28.10"` | `-05°23'28"` |
