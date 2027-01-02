# Configuration

[Back to the README](../README.md)

All settings of `kimage-astro-process.yaml`, except for the parts with their own page:
[sessions](multi-night.md#sessions-configuration), [mosaic](mosaic.md#mosaic-configuration), [enhance](enhancement-steps.md#enhancement-configuration),
[sources](variants-and-sources.md#named-sources--combine-existing-stacks) and [annotate](annotation.md#annotation-configuration).

The examples show typical values, which are not always the defaults: the default is given in the comment or text if it differs.
Run `kimage-astro-process config` to print all settings that are in effect, including the defaults.

## Top-Level Configuration
```yaml
version: "5.0.0"            # Version of kimage-astro-process this file was written for (see below)
quick: false                 # Enable quick mode (process limited images)
quickCount: 3               # Number of images to process in quick mode (of every session)
sessions: null               # Several nights with their own calibration frames (see multi-night.md)
mosaic:                      # Several panels stitched into one image, off by default (see mosaic.md)
  enabled: false
performance:
  threads: 0                # Frames processed at the same time (0 = automatic)
```

### Configuration Version

The program and its configuration share one [semantic version](https://semver.org) (`kimage-astro-process version` shows it).
All commands that read `kimage-astro-process.yaml` check its `version` first, and `init` checks the workflow template:

| `version` of the file | Result |
|---|---|
| Same major version, not newer than the program | Accepted |
| Older major version | Fails and prints all changes since that version |
| Newer major or minor version than the program | Fails, upgrade the program |
| Missing, or `1` | Treated as `1.0.0` |

If the check fails for an older file, review the printed changes, adapt the file if needed and set `version` to the
printed version. The check does not look at which settings the file uses, so some changes may not affect you.

The major version is increased if a key is removed, renamed or changes its meaning, or if a default value changes.
The changes of all versions are listed in `src/main/resources/version-history.yaml`.

## Performance Configuration
```yaml
performance:
  threads: 0                # 0 = automatic, 1 = one frame at a time, n = n frames at the same time
```

`threads` is the number of frames processed at the same time in the stages calibrate lights, normalize background (both
passes), align and in the star quality analysis (used by `stars`, frame rejection, frame weighting and `align.reference: Best`).
The master frames, the stacking and the enhancement steps are not affected. This includes the enhancement of every frame with `stack.perFrame`. The results are identical for every number of
threads. Range: `0` or greater.

- `0` (default, also if the section is missing) uses one thread per processor core, but never more than the memory allows.
- `1` processes one frame at a time (the behaviour before version 2.4.0).
- `n` requests `n` threads; this is also reduced if the memory is too small.

Every frame in flight needs several copies of the image in memory. The program estimates this from the size of the first
frame and the heap size (`Runtime.maxMemory()`). If the heap is too small the number of threads is reduced and the log
contains a line `WARNING: Processing frames with N threads (limited by memory, M wanted)`; the run never fails because of this decision.
The log states the number of threads and what limited it.

The installed start script sets no `-Xmx`, so the JVM default of a quarter of the physical memory applies.
Give the program more memory with the environment variable `JAVA_OPTS` (`KIMAGE_ASTRO_PROCESS_OPTS` works too), for example:
```sh
# Linux, macOS, Git Bash
JAVA_OPTS=-Xmx24g kimage-astro-process process
```
```powershell
# Windows PowerShell (stays set until the window is closed)
$env:JAVA_OPTS = "-Xmx24g"
kimage-astro-process process
```

## Target Configuration
```yaml
target:
  name: "M42"                   # Object name (used to look up RA/DEC from NGC catalog)
  ra: 83.82                     # Right ascension in degrees (optional, overrides name lookup)
  dec: -5.39                    # Declination in degrees (optional, overrides name lookup)
  angle: 0.0                    # Image rotation angle in degrees (optional)
  fov: 1.5                      # Field of view in degrees (optional)
```

## Platesolve Configuration
```yaml
platesolve:
  enabled: false                # Whether to run plate solving on the reference image
  platesolveType: "Astap"       # Solver type: Astap, Internal, Custom
  executable: "astap_cli"       # Path of the ASTAP program (default: astap_cli on the PATH)
```

### Solver Types
- **Astap**: Uses the external `astap_cli` tool (industry standard).
- **Internal**: A native Kotlin solver.
  - Automatically downloads star data from **Gaia DR3** via the VizieR API (CDS server first, the Harvard mirror if it fails).
  - Caches star catalog data locally in `~/.kimage-astro-process/star-catalog/`.
  - Requests only the brighter stars (Gaia G < 15) and searches in a radius of 0.75 * `target.fov` around the target position (2 degrees without `target.fov`): set `target.fov` to the field of view of the image in degrees.
  - Uses gnomonic projection and robust quad-based pattern matching.
- **Custom**: Not implemented, the run fails with an error.

Plate solving determines the sky coordinates (RA/DEC) of the image. When enabled, the WCS result
is used to automatically mark deep sky objects from the NGC catalog in annotated output images.

- The first input frame (the alignment reference) is solved. The target position (`target.ra`/`target.dec`
  in degrees, or looked up from `target.name`) is passed to ASTAP as search hint, `target.fov` as field of view (`-fov`).
- The solution is written to `astro-process/reference.wcs`. It is recomputed on every run; a solution from a previous
  run is never used, so if solving fails (or `platesolve.enabled` is `false`) no WCS is available.
- ASTAP solves a TIFF copy of the reference frame, so the result does not depend on the format of the input frames
  (ASTAP numbers the pixels differently for FITS and TIFF files). `astro-process/reference.wcs` is the raw solution
  of ASTAP; the WCS that the pipeline uses (stack metadata, annotated `.wcs` files) is converted to the pixel coordinates
  of the image: origin at the top left, pixels counted from 0, `y` increasing downwards.
- The WCS follows the geometry of the image: it is adjusted for drizzle (`stack.drizzle.scale`, `stack.drizzle.crop`)
  and for the `crop`, `rotate` and `scale` enhance steps, separately for every branch.
  If another enhance step changes the image size, or `enhance.input` selects another source, the WCS is dropped.
- When annotating, the adjusted WCS of each output is written next to the annotated image as `<outputName>.wcs`.
- The solved position (`RA`/`DEC`, or `CRVAL1`/`CRVAL2` for ASTAP) replaces the target position in the `{ra}` and `{dec}` tokens.

## Format Configuration
```yaml
format:
  inputImageExtension: "fit"    # Input file extension (fit, tif, jpg, png, etc.)
  outputImageExtension: "tif"   # Intermediate file extension
  inputDirectory: "."           # Directory containing the light frames, relative to the working directory
                                # (calibration directories and outputs stay relative to the working directory)
  minExposureSeconds: null      # Has no effect: frames are not selected by their exposure time
  maxExposureSeconds: null      # Has no effect
  dateFilenamePattern: null     # Where the observation date is in the file names, e.g. "dd.MM.yyyy" or "yyyyMMdd-HHmmss".
                                # yyyy, MM and dd are required, other letters (HH, mm, ss) match digits, 'T' quotes text.
                                # Tried first when the FITS DATE-OBS header has no date, then the built-in patterns
                                # yyyyMMdd-HHmmss (ASIAIR), yyyy-MM-dd (NINA) and yyyyMMdd.
  date: null                    # Observation date (yyyy-MM-dd) for the {date} token, used only if neither the FITS
                                # DATE-OBS header nor a date in the file name provides one
  filenameTokens:               # Extract metadata from filenames
    enabled: false              # Whether to parse filename tokens
    separator: "_"              # Character separating tokens in filenames
    names:                      # Token names in order of appearance
      - "targetType"            # e.g., "Light", "Dark", "Flat"
      - "targetName"            # e.g., "M42", "NGC7000"
      - "exposureTime"          # e.g., "300s", "120s"
      - "binLevel"              # e.g., "1x1", "2x2"
      - "camera"                # e.g., "ASI294MC", "Canon5D"
      - "iso"                   # e.g., "ISO800", "ISO1600"
      - "dateTime"              # e.g., "20240115", "2024-01-15"
      - "temperature"           # e.g., "-10C", "5C"
      - "sequenceNumber"        # e.g., "001", "042"
  debayer:                      # Debayering configuration
    enabled: true               # Whether to debayer raw camera files
    cleanupBadPixels: true      # Remove bad/hot pixels during debayering
    bayerPattern: "RGGB"        # Bayer pattern: RGGB, GRBG, GBRG, BGGR
    interpolation: "RCD"        # Debayer algorithm: None, SuperPixel, SuperPixelHalf, Monochrome, Nearest, Bilinear, AHD, GLI, AMaZE, VNG, PPG, RCD
    badPixelMinSigma: 0.001     # Minimum noise floor for hot-pixel detection (lower = more sensitive).
                                # Default 0.001 works for narrowband; increase to ~0.01 only if false
                                # positives appear in broadband images with very smooth backgrounds.
    badPixelGradientThresholdFactor: 10.0   # A pixel must deviate from neighbors by this many times
                                            # badPixelMinSigma to be a candidate bad pixel.
    badPixelSteepCountThresholdFactor: 0.75 # Fraction of neighbors that must show steep gradients
                                            # (protects against flagging bright stars as hot pixels).
```

### Filename tokens

If your image filenames contain structured information (like `M42_300s_ISO800_2024-01-15_001.fit`), you can extract this into tokens for use in output naming.

**Enable filename tokens and define the structure:**
```yaml
format:
  filenameTokens:
    enabled: true
    separator: "_"           # Character that separates tokens in your filenames
    names:                   # Token names in the same order as they appear in filenames
      - targetName           # M42
      - exposureTime         # 300s
      - iso                  # ISO800
      - dateTime             # 2024-01-15
      - sequenceNumber       # 001
```

**Use tokens in output naming:**
```yaml
output:
  outputName: "{targetName}_{date}_{stackedCount}x{exposureTime}_{iso}_processed"
  # This creates: M42_2024-01-15_15x300s_ISO800_processed.tif
```

**Common filename token patterns:**
- **Basic:** `target_exposure_iso_sequence` → `M42_300s_ISO800_001.fit`
- **Detailed:** `target_exp_bin_camera_iso_date_temp_seq` → `M42_300s_1x1_ASI294MC_ISO800_20240115_-10C_001.fit`
- **Simple:** `target_sequence` → `M42_001.fit`

**Troubleshooting tokens:**
- **Error "Wrong number of tokens":** Make sure your `names` list has exactly the same number of items as tokens in your filename when split by the separator
- **Missing separator:** If filenames use different separators (like `-` or `.`), update the `separator` field
- **Inconsistent filenames:** All image files must follow the same naming pattern

## Calibration Configuration
```yaml
calibrate:
  enabled: true                # Enable/disable frame calibration (bias/dark/flat/darkflat)
  inputImageExtension: "fit"    # Only used by the vignette command, process reads
                                # calibration frames with format.inputImageExtension
  debayer:                      # When to debayer relative to calibration
    enabled: false              # false = calibrate on the raw Bayer mosaic, then debayer the lights (recommended);
                                #         the flat is normalized separately for each of the 4 Bayer positions
                                # true  = debayer lights and masters first, then calibrate in RGB
                                # Ignored for mono data (format.debayer.enabled: false): masters are never debayered.
                                # Masters are debayered with the same settings as the lights (format.debayer:
                                # bayerPattern, interpolation, bad pixel cleanup).
  biasDirectory: "bias"         # Directory containing bias frames
  flatDirectory: "flat"         # Directory containing flat frames
  darkflatDirectory: "darkflat" # Directory containing dark flat frames
  darkDirectory: "dark"         # Directory containing dark frames
  searchParentDirectories: true # Search parent directories for calibration frames
  darkskip: false               # Skip dark subtraction from light frames (for short exposures)
  darkScalingFactor: 1.0        # Scale the dark current by (lightExp/darkExp) before subtraction.
                                # With a bias master only (dark - bias) is scaled; without bias the whole dark is scaled.
  pedestal: 0.01                # Offset added to the lights if a bias or dark is subtracted, so that the noise
                                # of a faint background is not clipped at 0 (set 0.0 to disable)
  blackLevel: null              # Constant offset of the camera (0.0 to < 1.0), used like a bias if there are no bias frames.
                                # Important if you use flats or vignette without bias or dark frames (see below)
  vignette:                     # Correct the darkening towards the corners without flats (ignored if there is a flat)
    enabled: false              # Measure the values with the command: kimage-astro-process vignette
    centerX: 0.5                # Center of the vignette relative to the image width (0.0 to 1.0, 0.5 = middle)
    centerY: 0.5                # Center of the vignette relative to the image height (0.0 to 1.0, 0.5 = middle)
    quadratic: 0.0              # Brightness = 1 + quadratic * r^2 + quartic * r^4, as measured by the command;
    quartic: 0.0                # r is the distance from the center, 1 = half of the image diagonal
    fromLights: false           # true = measure quadratic and quartic from the sky background of the light frames
                                # (no flat needed, enabled is implied), see "Vignette without flats from the lights"
  calibratedOutputDirectory: "astro-process/calibrated" # Output directory for calibrated images
  autoStretchPreview:            # Auto-stretched JPEG preview written next to each calibrated file
    enabled: false             # Set true to write a preview (default: false)
    shadowClipping: 2.8        # AutoSTF shadow-clipping factor (standard deviations below median)
    targetBackground: 0.1      # AutoSTF target background level (0.0–1.0)
    perChannel: false          # Apply AutoSTF per channel (true) or globally (false)
                               # Preview files are named: {stem}_preview.jpg
                               # The preview is rewritten whenever its image is rewritten
```

Calibration math (all master frames are median stacks):

- **Master flat** = `(flat − darkflat) / mean`, per channel. If there is no darkflat, the bias (or `blackLevel`) is subtracted instead (a darkflat already contains the bias, so both are never subtracted).
- **Calibrated light** = `(light − bias − (dark − bias) × darkScalingFactor) / masterFlat`. The master dark is assumed to contain the bias. Without a bias master this becomes `(light − dark × darkScalingFactor) / masterFlat`. With `darkskip: true` the dark term is omitted.
- Without a bias master, `blackLevel` is used in its place in all these formulas.
- With `vignette.enabled: true` and no flat, the light is divided by the radial curve instead of the master flat.
- Pixels where the master flat is zero or negative are left undivided. The result is clamped to [0, 1].

### Flats without bias frames

Cameras add a constant offset to every pixel. It is not light and therefore not darkened by the optics. If it is not
subtracted, dividing by a flat (or by `vignette`) makes the corners too bright, and usually coloured (for example purple).
A warning is printed in this case. Add bias frames, or set `calibrate.blackLevel` to the median of a bias frame taken with the
same camera, gain and offset, for example `0.0427` for an ASI533MC at gain 100 and offset 70. The `vignette` command prints
the value if it finds bias frames. (In a program that shows 16 bit values, divide the median by 65535.)

### Sessions without flats

The vignette of a telescope and camera hardly changes, so it can be measured once and used for sessions without flats:

1. In a directory with a `flat` and a `bias` directory (taken with the same telescope, reducer and camera), run
   `kimage-astro-process vignette`, or `kimage-astro-process vignette <flat directory>`. Like `kimage-astro-process process` it stores the master frames in
   these directories.
2. Copy the printed `calibrate` section into the `kimage-astro-process.yaml` of the session without flats:

   ```yaml
   calibrate:
     blackLevel: 0.0427
     vignette:
       enabled: true
       centerX: 0.5269
       centerY: 0.6575
       quadratic: -0.2523
       quartic: 0.0708
   ```

3. If the session was already processed, delete its `astro-process` directory: finished frames are not calibrated again
   when these settings change.

- Matching flats are better: the curve does not correct dust, and it is the same for all colours.
- The values are only valid for the same telescope, reducer, camera and camera orientation in the drawtube. The command warns
  if the flat is not radial or if its colours darken differently.
- Light pollution and moonlight are not vignetting: keep a `removeBackground` step.

### Vignette without flats from the lights

With `calibrate.vignette.fromLights: true` the vignette is measured from the light frames themselves, no flat frames and no
`vignette` command are needed:

```yaml
calibrate:
  blackLevel: 0.0427            # Recommended: the constant offset of the camera, see "Flats without bias frames"
  vignette:
    fromLights: true
```

- **Measurement:** the sky background of at most 24 evenly spaced light frames is fitted with a tilted plane (the light pollution
  gradient) times the radial curve around the center of the image. Stars, nebulae and clouds are brighter or darker than that model
  and are ignored. The median of the frames is used, rounded to 3 digits. The log shows the values, the brightness of the
  corners and the `spread` between the frames.
- **Mosaic:** the lights of all panels are measured together, so that all panels get the same correction and match at their edges.
- **Limits:** the center of the vignette is the center of the image (use the `vignette` command with flats if the optics are decentered),
  dust shadows are not corrected, and a large nebula or a bright glow around the center of most frames looks like vignetting. If
  the log warns about a large spread, or the corners look wrong, measure with flats.
- A flat frame still has priority. If the measured values change, the calibrated frames and everything after them are calibrated again.

## Background Correction Configuration
Runs on calibrated frames before alignment. Combines level equalization across frames and per-frame gradient removal.
```yaml
normalizeBackground:
  enabled: true                 # Enable/disable the entire background correction stage
  normalize:                    # Equalize background levels across all frames
    enabled: true               # Enable/disable level equalization
    offset: 0.01                # Target background offset after normalization
  neutralize:                   # Color-neutralize each frame's background before stacking
    enabled: false              # Enable/disable per-frame channel equalization (opt-in)
    offset: 0.01                # Target background level after neutralization
                                # Subtracts per-channel median so R/G/B backgrounds match.
                                # For spatial gradient removal use the RemoveBackground enhance step.
  outputDirectory: "astro-process/normalized" # Output directory for corrected frames
```

## Alignment Configuration
```yaml
align:
  reference: First              # Alignment reference frame: First (first input frame) or Best (sharpest stars)
  referenceFile: null           # Name of the reference frame (e.g. "light_0005", extension optional), overrides reference
                                # With sessions: "<session>_light_0005", or "light_0005" if only one session has it
  reject:                       # Reject bad frames before alignment, limits relative to the median of all frames
                                # (with sessions: star count and SNR relative to the median of the session)
    enabled: true
    maxFwhmRatio: 1.8           # Reject if FWHM > ratio x median FWHM (soft: seeing, focus, dew)
    minRoundnessRatio: 0.8      # Reject if roundness < ratio x median roundness (trailed: wind, tracking)
    minStarCountRatio: 0.5      # Reject if star count < ratio x median star count (clouds, haze, twilight)
    minSnrRatio: 0.5            # Reject if star SNR < ratio x median SNR (dimmed by clouds, bright sky); 0 = off
  starThreshold: 0.2            # Star detection threshold (0.1-0.5, lower = more stars)
                                # Images are automatically pre-stretched before star detection,
                                # so narrowband images do not need a lower starThreshold
  maxStars: 100                 # Maximum stars to use for alignment (50-500)
  positionTolerance: 2.0        # Pixel tolerance for star position matching (1.0-10.0)
  resampling: Lanczos3          # Interpolation used to resample the aligned frames: Bilinear, Bicubic or Lanczos3
                                # Lanczos3 (default) and Bicubic keep stars sharper than Bilinear, which softens them,
                                # most noticeable with undersampled data (short focal length, large pixels).
                                # Both are clamped to the 4 nearest pixels, so bright stars get no dark rings.
  starSeparation: 10.0          # Maximum radius (pixels) to merge duplicate detections of one star (saturated stars)
  maxScaleDeviation: 0.01       # Frames whose scale differs more than 1% from the reference are not aligned
                                # (increase it for nights with a slightly different focal length)
  minMatchFraction: 0.3         # Reject frames where fewer than 30% of the stars match the reference
  alignedOutputDirectory: "astro-process/aligned" # Output directory for aligned images
  autoStretchPreview:            # Auto-stretched JPEG preview written next to each aligned file
    enabled: false             # Set true to write a preview (default: false)
    shadowClipping: 2.8        # AutoSTF shadow-clipping factor (standard deviations below median)
    targetBackground: 0.1      # AutoSTF target background level (0.0–1.0)
    perChannel: false          # Apply AutoSTF per channel (true) or globally (false)
                               # Preview files are named: {stem}_preview.jpg
                               # The preview is rewritten whenever its image is rewritten
```

All frames are aligned to the reference frame, so it defines the geometry of the stacked image, and it is the frame
that is plate solved. With `reference: Best` the star quality of all frames is analyzed (see `kimage-astro-process stars` command) and the
frame with the best score (round and sharp stars) is used, considering only frames with at least half the star count of
the frame with the most stars (fewer stars usually means clouds or haze).
The selected reference is remembered in `astro-process/aligned/reference.txt`; if the reference changes, all frames are aligned again.

With `reject.enabled` (the default) the star quality of every frame is analyzed and frames outside the limits are not
aligned and not stacked; a frame named in `referenceFile` is never rejected. With `reference: First` the first accepted
frame is the reference, with `reference: Best` the best accepted frame.
With `sessions` the star count and SNR limits apply to each session, see [Frame Rejection](frame-quality.md#frame-rejection).
Nothing is rejected with fewer than 3 frames in total, if the frames have too few measurable stars to judge (median below 10),
or if every frame would be rejected.
The star quality is cached in `astro-process/aligned/frame-quality.tsv` (reanalyzed if a frame changes) and the accepted
frames are remembered in `astro-process/aligned/frames.txt`; if the accepted frames change, the stack is recomputed.

Frames that cannot be aligned (too few matching stars, e.g. clouds) are not stacked. They are remembered in
`astro-process/aligned/failed.txt`, so later runs skip them instead of trying again. They are tried again if `starThreshold`,
`maxStars` or `positionTolerance` change, if the reference frame changes, if the frame itself is recreated, or if you delete
`failed.txt`.

Saturated stars often produce several detections each. They are merged before alignment (`starSeparation`), otherwise the
duplicates give wrong alignments a high score. After aligning, the fraction of stars that match the reference
is checked: frames below `minMatchFraction` are rejected (and not stacked) instead of being stacked misaligned.
A meridian flip (rotation by 180 degrees) is aligned normally; rotation and scale are only reported.
`astro-process/aligned/alignment-report.tsv` lists for every frame the status (`reference`, `aligned`, `rejected`, `failed`,
`skipped`), the matched stars, the match fraction, rotation, scale, translation and the reason for a rejection.
The sky, star quality and weight of every frame are in `frame-conditions.tsv`, see [Conditions Report](frame-quality.md#conditions-report).
The alignment settings and algorithm version are remembered in `astro-process/aligned/alignment-settings.txt`;
if they change (or after a program update changes the alignment algorithm) all frames are aligned again.

## Stacking Configuration
```yaml
stack:
  stackedOutputDirectory: "astro-process/stacked" # Output directory for stacked images
  algorithm: "Median"           # Stacking algorithm:
                                # Median, Average, Max, Min
                                # SigmaClipMedian, SigmaClipAverage
                                # SigmaWinsorizeMedian, SigmaWinsorizeAverage
                                # WinsorizedSigmaClipMedian, WinsorizedSigmaClipAverage
                                # SigmaClipWeightedMedian, SmartMax
                                # Drizzle (see below)
  weighting: None               # How much each frame contributes to the stacked image:
                                #   None    – all frames are equal
                                #   Noise   – inverse variance of the background noise
                                #   Fwhm    – inverse square of the star size (favors sharp frames)
                                #   Quality – sharpness and roundness divided by noise, squared
                                # Requires a mean based algorithm: Average, SigmaClipAverage,
                                # SigmaWinsorizeAverage, WinsorizedSigmaClipAverage or Drizzle.
                                # Median based algorithms are rejected with an error.
                                # With matchFrames.scale, Noise and Quality also consider the light that a frame
                                # lost by haze or a shorter exposure time (see below). Without it, they do not.
  matchFrames:                  # Match the frames to the reference frame while stacking (see below)
    scale: false                # Set true to scale every color to the brightness of the reference
    gradient: false             # Set true to match the background gradient to the reference
    minStars: 10                # Usable stars needed to measure the brightness of a frame
  perFrame: false               # Skip stacking; process each aligned frame individually
                                # Use with {frameIndex} token for timelapse/animation output
                                # (enhance.branches are ignored)
  kappa: 2.0                    # Sigma-clip / winsorize rejection threshold in standard deviations
                                # (used by all SigmaClip*, SigmaWinsorize*, WinsorizedSigmaClip*, SmartMax)
                                # Lower = more aggressive rejection (try 1.5–3.0)
                                # WinsorizedSigmaClip* and SmartMax measure the standard deviation robustly, so that
                                # outliers do not widen the limit, and remove the values beyond it
  iterations: 10                # Number of sigma-clip iterations (3–10 is usually enough)
                                # (used by SigmaClip*, not by WinsorizedSigmaClip* and SmartMax)
  precision: Float              # Pixel storage precision during stacking:
                                #   Float  – 32-bit float (~7 significant digits); half the disk usage
                                #   Double – 64-bit double (~15 significant digits); twice the disk usage, rarely useful
  tempDir: null                 # Directory for memory-mapped temp files (null = system temp dir)
                                # Set this if your system temp partition is small (e.g. a ramdisk)
  maxDiskSpaceBytes: max        # Maximum bytes allowed for mmap temp files (max = no limit).
                                # The pipeline calculates the exact requirement upfront:
                                #   numImages × numChannels × numPixels × bytesPerElement
                                # When the requirement exceeds this limit, stacking automatically
                                # falls back to tile-based processing: images are loaded in full
                                # for each strip of pixels, the temp file holds only one strip.
                                # Smaller limit = more strips = every image is read more often.
                                # 0 = one strip per row: minimal disk usage, but extremely slow.
                                # Example values:
                                #   500000000 or 500MB
                                #   2GB  (units kB, MB, GB, TB or KiB, MiB, GiB, TiB)
  autoStretchPreview:            # Auto-stretched JPEG preview written next to each stacked file
    enabled: false             # Set true to write a preview (default: false; the init templates enable it for stack)
    shadowClipping: 2.8        # AutoSTF shadow-clipping factor (standard deviations below median)
    targetBackground: 0.1      # AutoSTF target background level (0.0–1.0)
    perChannel: false          # Apply AutoSTF per channel (true) or globally (false)
                               # Preview files are named: {stem}_preview.jpg
                               # The preview is rewritten whenever its image is rewritten
  autoCrop:                     # Remove the ragged borders left by alignment
    enabled: false              # Set true to activate
    minCoverage: 1.0            # Fraction of frames that must cover each pixel (0.0-1.0]:
                                #   1.0 = only pixels present in all frames
                                #   lower values keep more of the image, with more noise at the borders
                                # Crops to the largest rectangle that satisfies this. Only the input of the
                                # enhance steps is cropped, the stacked files keep the full frame.
                                # Coordinates in enhance (measure, regionOfInterest, crop, custom points)
                                # then refer to the cropped image. The platesolve result follows the crop.
                                # Not used in perFrame mode.
  drizzle:                      # Used only when algorithm: Drizzle
    scale: 2.0                  # Output grid scale factor (1.0 = native, 2.0 = double resolution)
    pixfrac: 0.7                # Drop size as fraction of input pixel side (0.0–1.0]
    kernel: Square              # Kernel shape: Square (top-hat, flux-conserving) or Gaussian
    rejection: None             # Bad-pixel rejection: None, SigmaClip, or Winsorize
    kappa: 2.0                  # Rejection threshold in standard deviations (SigmaClip/Winsorize)
    iterations: 5               # Sigma-clip iterations (SigmaClip only; 3–5 is usually enough)
                                # Drizzle temp files use the same tempDir as the stack config above.
    crop:                       # Drizzle only a sub-region (reference-frame coords, before scaling)
      enabled: false            # Set true to activate
      x: 0                     # Left edge of crop window
      y: 0                     # Top edge of crop window
      width: 0                 # Width of crop window
      height: 0                # Height of crop window
```

**Matching the brightness of the frames (`matchFrames.scale`):**

Haze, thin clouds and a low altitude make the stars and the target fainter, and blue light more than red light. Without
matching, outlier rejection compares bright and faint frames: it removes good data or misses satellite trails.
With `scale: true` every frame gets the brightness of the reference frame before it is stacked:

- The brightness of up to 200 isolated, unsaturated stars of the reference is measured at the same positions in every
  aligned frame. The median of the ratios is the scale of a color. The log shows it for every frame, e.g.
  `Brightness of light_0042 relative to the reference: Red 0.744, Green 0.694, Blue 0.617 (179 stars)`.
- The remaining difference of the background level is removed as well. For a different background *gradient* see
  `matchFrames.gradient` below.
- Clipped star cores keep their value.
- A frame with fewer than `minStars` usable stars is still stacked, with the median scale of its session (all frames without
  `sessions`), and a warning names it. If no frame of the session can be measured, the scale 1 is used.
  If the reference has too few stars, a warning is logged and no frame is matched.
- No additional images are written, only a small file `<frame>.match` next to each aligned frame.

The stack takes over the brightness and the colors of the reference, so choose a clear frame with `align.referenceFile` or
`align.reference: Best`.
Use it together with an algorithm that rejects outliers, e.g. `SigmaClipAverage` or `WinsorizedSigmaClipAverage`.
If the stars of a frame are much larger than in the reference, a small part of their light is not measured and the frame
is scaled a few percent too bright.

Scaling a hazy frame also amplifies its noise. Use `weighting: Noise` (or `Quality`), so that such a frame contributes only
as much as it deserves: with `scale: true` these weights are multiplied by the squared *transparency*, the measured
brightness of the green (or gray) channel relative to the reference. A frame with half the light and the same noise gets a
quarter of the weight. `Fwhm` and `None` do not use the transparency. The log shows it with the weight of every frame, e.g.
`Weight light_0042.tif : 0.482 (transparency 0.694)`, with `estimated` if the frame has too few stars and got the median of
its session.

Frames of different exposure times can be stacked in the same way: a frame with a third of the exposure time is scaled to
the brightness of the reference and gets a lower weight. Put different exposure times into separate
[sessions](multi-night.md#different-exposure-times), otherwise the short exposures may be rejected.

**Matching the background gradient of the frames (`matchFrames.gradient`):**

The sky gradient of light pollution or the moon turns and changes while the target moves over the sky. Outlier rejection then
compares frames with a different background, and a complicated mix of all gradients remains in the stack.
With `gradient: true` the *difference* between the background of a frame and of the reference is removed, for every color:

- The background is compared in small tiles, and a tilted plane is fitted to the differences. Tiles that do not fit (clouds,
  reflections) and pixels outside of the aligned frame are ignored. The log shows the plane of every frame, e.g.
  `Gradient of light_0042 relative to the reference (left to right / top to bottom): Red 0.00412 / -0.00120, ...`.
- Nebulae are preserved, even if they fill most of the frame, because they are in both frames.
- The gradient of the reference remains in the stack. It has a simple shape: remove it with the `removeBackground` enhance step.
  Choose a reference with a weak gradient (high altitude, no moon) with `align.referenceFile`.
- Differences that are not a plane, e.g. of a wrong flat or a glow in one corner, remain.

`gradient` and `scale` are independent. With `scale: false` the stars and nebulae keep the brightness that they have in each
frame. Their brightness is still measured (`minStars` applies, too), to compare the background correctly. In hazy sessions use
both: with `gradient` alone, the gradient that a hazy frame shares with the reference is weakened together with its light.

If the gradients are strong, the dark side of a frame can be clipped to black when `normalizeBackground` lowers all frames to the
same level. This cannot be repaired later: increase `normalizeBackground.normalize.offset` (e.g. to `0.05`) and delete the
directory `astro-process/normalized`.

`matchFrames` works in the same way with every `algorithm`, also with `Drizzle`: the frames are measured after they were aligned,
and the correction is applied to the unaligned frames that are drizzled. It has no effect with `perFrame: true`.

**Stacking precision notes:**
- `precision: Float` (default) — 32-bit floats in the stacking buffer. The frames are also held as 32-bit floats, so this is enough for all input formats.
- `precision: Double` — 64-bit doubles, twice the disk space. It does not add precision to the frames.
- The precision of the files between the stages depends on `format.outputImageExtension`: `tif` stores 16-bit integers, `fits` stores 32-bit floats and needs about twice the disk space.

**Memory and disk management:**

Stacking requires holding all pixel values for all frames simultaneously. The default approach memory-maps temporary files to disk (avoiding JVM heap exhaustion), but this requires `numImages × numChannels × numPixels × bytesPerElement` bytes of temp space.

For a typical 50-frame stack of 24 MP images:
- Float precision: 50 × 3 × 24,000,000 × 4 bytes ≈ 14 GB of temp space
- Double precision: 50 × 3 × 24,000,000 × 8 bytes ≈ 29 GB of temp space

When the calculated requirement exceeds `maxDiskSpaceBytes`, the pipeline automatically switches to **tile-based processing**: the image is divided into horizontal strips sized to fit within `maxDiskSpaceBytes`, and each image is loaded from disk once per strip. This trades disk space for additional I/O time.

Set `tempDir` to a path on a partition with sufficient space when the system temp directory is too small.

**Drizzle notes:**
- Requires dithered frames (sub-pixel offsets between exposures) to be effective
- `scale: 2.0` doubles linear dimensions — a 24 MP sensor produces a ~96 MP result
- `pixfrac: 0.7` is a good starting point; lower values increase resolution but raise noise
- `kernel: Square` is recommended for most astrophotography (exact flux conservation)
- `kernel: Gaussian` produces smoother blending, useful when rotation between frames is significant
- `rejection: SigmaClip` with `kappa: 2.0` rejects hot pixels and cosmic rays; use `Winsorize` for a softer clamp
- `rejection: None` (default) is equivalent to classic one-pass drizzle with no outlier removal
- In sessions with haze or changing sky gradients use `matchFrames` (see above), so that `rejection` compares frames of the same brightness
- Drizzle's two-pass mmap temp files use the same `tempDir` set at the stack level

## Drizzle Stacking (Advanced)

Drizzle recovers resolution that is lost to coarse sampling (small stars, large pixels) when your frames have sub-pixel dithering between exposures. It cannot recover detail that the seeing or the optics have blurred. Instead of stacking pre-aligned images on a shared grid, each input pixel is forward-projected onto a supersampled output grid, distributing its flux proportionally across the output pixels it overlaps.

Enable drizzle by setting `algorithm: Drizzle` in the `stack` block:

```yaml
stack:
  algorithm: Drizzle
  drizzle:
    scale: 2.0          # Output grid scale (1× = native, 2× = double resolution)
    pixfrac: 0.7        # Drop size as a fraction of input pixel (0.0–1.0)
    kernel: Square      # Kernel shape: Square (top-hat) or Gaussian
    rejection: SigmaClip  # Bad-pixel rejection: None, SigmaClip, or Winsorize
    kappa: 2.0          # Rejection threshold in standard deviations (used by SigmaClip/Winsorize)
    iterations: 5       # Number of sigma-clip iterations (SigmaClip only)
    crop:               # Optional: drizzle only a sub-region of the output (reference-frame coords)
      enabled: true
      x: 100            # Left edge of the crop window in reference-frame pixels
      y: 100            # Top edge
      width: 800        # Width of the crop window
      height: 600       # Height of the crop window
```

**When to use it:**
- Your imaging session used dithering between frames (random sub-pixel offsets)
- You want a higher-resolution result than individual frames provide
- Your target has fine detail that is being lost to aliasing

**When NOT to use it:**
- Frames were not dithered — with identical offsets, drizzle offers no benefit over Median
- You have very few frames — at least 5–10 dithered frames are recommended

**Parameter guidance:**
- `scale: 2.0` — the most common choice; doubles linear resolution, quadruples file size
- `pixfrac: 0.7` — balances resolution gain against noise: lower values sharpen but increase noise, higher values blur slightly but lower noise
- `kernel: Square` — conserves flux exactly and is preferred for photometric work; `Gaussian` produces smoother blending

**Bad-pixel rejection:**

Without rejection (`rejection: None`, the default), every input pixel contributes to the output — hot pixels and cosmic rays from any single frame will bleed into the result. Enable rejection when your frames may contain outliers:

- `rejection: SigmaClip` — iteratively clips values more than `kappa` standard deviations from the per-pixel median; recommended for most sessions
- `rejection: Winsorize` — clamps outliers to the sigma boundary rather than removing them; preserves more data but is less aggressive
- `kappa: 2.0` — lower values reject more aggressively (try 1.5–2.5); higher values are more lenient
- `iterations: 5` — more iterations refine the clip boundary but rarely change results beyond 3–5

**Cropping the drizzle output:**

Use `crop` to drizzle only a sub-region instead of the full frame — useful for focusing on a specific object, reducing memory use, or avoiding noisy edges. Coordinates are in reference-frame pixels (the aligned coordinate system, before scale is applied). The output image size will be `width × scale` by `height × scale`.

> **Note:** Drizzle is only effective when frames are dithered. Without dithering, use Median or a sigma-clipping algorithm instead.

## Output Configuration
```yaml
output:
  outputName: "{firstInput}_{calibration}_{stackedCount}x"
  # Token-based output naming. Always-available tokens:
  # {parentDir}    - Name of the working directory
  # {firstInput}   - First input filename (without extension)
  # {inputCount}   - Number of input files processed
  # {stackedCount} - Number of successfully stacked files
  # {calibration}  - Calibration types used (e.g., "bias,flat,dark")
  # {branchName}   - Current branch name (only set when enhance.branches is used)
  # {frameIndex}   - 1-based frame number (only set when stack.perFrame is true)
  # {date}         - Observation date (yyyy-MM-dd) of the first input frame: FITS DATE-OBS, or else a date in
  #                  the file name (format.dateFilenamePattern, then yyyyMMdd-HHmmss, yyyy-MM-dd, yyyyMMdd),
  #                  or else format.date; empty if none exists
  # {processDate}  - Date (yyyy-MM-dd) of the processing run
  # {integration}  - Stacked frames, exposure time and total: "68x180s = 3h24m", "104x60s + 2x120s = 1h48m",
  #                  "708x = 22h53m" for more than two different exposure times, "31x" if an exposure is unknown
  # {totalExposure} - Total exposure time of the stacked frames, e.g. "3h24m" (empty if an exposure is unknown)
  # {dateRange}    - First and last night of the stacked frames, e.g. "2023-10-11 - 2025-09-18", or one date
  # {ra}, {dec}    - Position from the plate solution, or else from target (only set if known)
  # Custom tokens (e.g. {targetName}, {exposureTime}, {iso}) are only available
  # when filenameTokens.enabled is true and the token name is listed under
  # format.filenameTokens.names. Tokens without a value are replaced by an empty text.
  outputImageExtensions:        # List of output formats to generate
    - "tif"                     # TIFF format (best quality, large files)
    - "jpg"                     # JPEG format (smaller files, some quality loss)
    - "png"                     # PNG format (lossless, good for web)
  outputDirectory: "astro-process/output" # Final output directory
  galleryBranches: []           # Branches that are copied to the gallery (empty = use gallery.branches, see Gallery)
```
