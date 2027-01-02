# Enhancement Steps

[Back to the README](../README.md)

The steps in `enhance.steps` are executed in the given order on the stacked image. To combine steps with branches, star separation or masks see
[Pipeline Variants](variants-and-sources.md#pipeline-variants).

## Order of the Steps

The stacked image is linear: its values are proportional to the recorded light, and it looks almost black. A stretch makes it visible, and after that the values
are no longer proportional to the light. Most steps work well only on one side of the stretch:

| Phase | Steps |
|---|---|
| Geometry | `compositeChannels` (if used, first), `rotate`, `crop`, `scale` |
| Linear image | `cosmeticCorrection`, `removeBackground`, `whitebalance` (`Stars` and `Catalog` after `removeBackground`), `deconvolve`, `remapChannels` with calculated signals |
| Stretch | `targetStretch`, or `linearPercentile`, `autoStretch`, `arcsinh`, `generalizedHyperbolicStretch`, `sigmoid`, combined with `highDynamicRange` |
| Stretched image | `removeGreenNoise`, `saturation`, `reduceNoise`, `tgvDenoise`, `sharpen`, `unsharpMask`, `combineLuminance`, `mergeWith` |

`extractStars` with StarNet++ needs a stretched image or `starnetStretch`, see [Star/Background Separation](variants-and-sources.md#starbackground-separation--extractstars).
Deconvolution assumes that the blur acts on linear light, so on a stretched image it creates dark rings more easily.

## Enhancement Configuration
```yaml
enhance:
  enhancedOutputDirectory: "astro-process/enhanced" # Output directory for enhanced images
  input: null                   # Named source to start from (null = "main", the stack of this run)
  branches: null                # If set, takes precedence over steps; each branch is an
                                # independent step sequence producing its own output file.
                                # Use {branchName} token to distinguish outputs. Each branch entry:
                                #   name: ""          # Branch name (used in cache path and {branchName})
                                #   outputName: null  # Override the {branchName} token value (literal string)
                                #   steps: []         # Enhance steps for this branch
                                #   branches: null    # Nested sub-branches; if non-empty this branch is a
                                #                     # parent node and writes no output itself
  measure:                      # Area for measuring percentiles (optional)
    enabled: false              # Whether to use specific measurement area
    x: 0                        # X coordinate of measurement rectangle
    y: 0                        # Y coordinate of measurement rectangle
    width: 0                    # Width of measurement rectangle
    height: 0                   # Height of measurement rectangle
  regionOfInterest:             # Save ROI for each step (optional)
    enabled: false              # Whether to save region of interest
    x: 0                        # X coordinate of ROI rectangle
    y: 0                        # Y coordinate of ROI rectangle
    width: 0                    # Width of ROI rectangle
    height: 0                   # Height of ROI rectangle
  histogram:                    # Histogram generation settings
    enabled: true               # Whether to generate histograms for each step
    histogramWidth: 1000        # Width of histogram images
    histogramHeight: 400        # Height of histogram images
    printPercentiles: false     # Whether to print percentile values
  steps:                        # Processing steps (executed in order)
    # Each step supports an optional "enabled" flag to skip it, at the same level as the step name:
    #   - enabled: false            # Temporarily disable this step without removing it
    #     sigmoid:
    #       midpoint: 0.01
    - enabled: false            # usually done earlier in calibration step
      debayer:
        cleanupBadPixels: true
        bayerPattern: "RGGB"
        interpolation: "RCD"    # Debayer algorithm: None, SuperPixel, SuperPixelHalf, Monochrome, Nearest, Bilinear, AHD, GLI, AMaZE, VNG, PPG, RCD
        badPixelMinSigma: 0.001 # Lower = more sensitive; reduce further for very dark narrowband
    # Rotation Step
    - rotate:
        angle: 0.0              # Rotation angle: 90, 180, 270, or any angle in degrees
    # Cropping Step
    - crop:
        x: 100                  # Left edge (0 or greater)
        y: 100                  # Top edge (0 or greater)
        width: -100             # Width (negative = image_width - x + width)
        height: -100            # Height (negative = image_height - y + height)
    # Scaling Step
    - scale:
        factor: 1.0             # Uniform scale factor (2.0 = double resolution, 0.5 = half)
        scaling: Bicubic        # Interpolation algorithm: Nearest, Bilinear, Bicubic
    # White Balance Step
    - whitebalance:
        type: "Local"           # Default: Global. Global, Local, Custom, Stars, Catalog (use Stars and Catalog after removeBackground and before stretching)
        fixPoints:              # Fix points for local white balance
          type: "FourCorners"   # Grid, FourCorners, EightCorners, Custom
          borderDistance: 100   # Distance from image border
          gridSize: 2           # Grid size (for Grid type)
          customPoints: []      # Custom point coordinates (for Custom type)
        localMedianRadius: 50   # Radius for local median calculation
        valueRangeMin: 0.0      # Minimum value range (only for Global type)
        valueRangeMax: 0.9      # Maximum value range (for Global; for Stars and Catalog: saturation limit, fraction of the channel maximum)
        customRed: 1.0          # Custom red multiplier (for Custom type)
        customGreen: 1.0        # Custom green multiplier (for Custom type)
        customBlue: 1.0         # Custom blue multiplier (for Custom type)
        minStars: 20            # Fewer usable stars: warning, image unchanged (for Stars and Catalog type, >= 1)
        starSigma: 10.0         # Star detection limit in multiples of the background noise (for Stars and Catalog type, > 0)
        starApertureRadius: 3   # Half size of the square in which a star is measured, 3 = 7x7 pixels (for Stars and Catalog type, 1-20)
        catalogMinMagnitude: 8.0  # Brightest Gaia G magnitude that is used (for Catalog type)
        catalogMaxMagnitude: 17.0 # Faintest Gaia G magnitude that is used (for Catalog type)
        catalogMatchRadius: 3.0   # Maximal distance in pixels to the catalog position (for Catalog type)
        catalogClippingSigma: 2.5 # Ignore stars with a color farther from the median (for Catalog type)
    # Background Removal Step
    - removeBackground:
        fixPoints:              # Fix points for background sampling
          type: "FourCorners"   # Grid, FourCorners, EightCorners, Custom
          borderDistance: 100   # Distance from border for corner points
          gridSize: 2           # Grid size (for Grid type)
          customPoints: []      # Custom points (for Custom type)
        medianRadius: 50        # Radius for median calculation at fix points
        power: 1.5              # Interpolation power (1.0-3.0)
        offset: 0.01            # Background offset value
    # Auto Stretch (if this is enabled then usually no other stretch step is needed)
    - autoStretch:
        shadowClipping: 2.8      # black point = median - k*noise
        targetBackground: 0.1    # where to place the background after stretch (0.05–0.3)
        perChannel: false        # false = same curve for all channels (keeps the color balance), true = one curve per channel
    # Linear Percentile Stretch
    - linearPercentile:
        minPercentile: 0.0001   # Minimum percentile (0.0001-0.01)
        maxPercentile: 0.9999   # Maximum percentile (0.95-0.9999)
      addToHighDynamicRange: true # Add this result to HDR processing
    # ArcSinh Stretch
    - arcsinh:
        beta: 5.0               # Stretch intensity (1.0-20.0); higher pulls up fainter detail
      addToHighDynamicRange: true # Add this result to HDR processing
    # Generalized Hyperbolic Stretch (GHS)
    - generalizedHyperbolicStretch:
        D: 5.0                  # Stretch intensity (1.0-20.0); higher boosts more
        b: 5.0                  # Shape parameter (0.0-20.0); 0=linear, higher=more aggressive transition
        SP: 0.1                 # Symmetry point — histogram value centered on the stretch (0.0-1.0)
        LP: 0.0                 # Shadow protection — pixels below this get only linear stretch (0.0-SP)
        HP: 1.0                 # Highlight protection — pixels above this get only linear stretch (SP-1.0)
      addToHighDynamicRange: true # Add this result to HDR processing
    # Sigmoid Stretch with highlight protection
    - sigmoid:
        midpoint: 0.01          # Midpoint of sigmoid curve (0.001-1.0, default 0.5)
        strength: 1.1           # Strength of sigmoid curve (0.1-5.0, default 1.0)
      highlightProtection:
        threshold: 0.5          # Luminance threshold above which pixels blend back to original (0.0-1.0)
      addToHighDynamicRange: true # Add this result to HDR processing
    # Blur Step
    - blur:
        strength: 0.1           # Blur strength (0.0-1.0)
    # Sharpen Step
    - sharpen:
        strength: 0.5           # Sharpen strength (0.0-2.0)
    # Unsharp Mask Step
    - unsharpMask:
        radius: 1               # Unsharp mask radius (1-10)
        strength: 1.0           # Unsharp mask strength (0.1-3.0)
    # Edge Detection Step
    - edge:
        algorithm: "Sobel"      # Sobel (default), Sobel3, Sobel5, Laplacian, EdgeStrong, EdgeCross, EdgeDiagonal, EdgeEnhancement
        strength: 1.0           # Multiplier applied to edge values (0.0-2.0)
    # Noise Reduction Step
    - reduceNoise:
        algorithm: "MultiScaleMedianOverAllChannels" # or "MultiScaleMedianOverGrayChannel"
        thresholding: "Soft"    # Hard, Soft, Sigmoid, SigmoidLike
        thresholds:             # Threshold levels (multiple levels supported)
          - 0.01
          - 0.001
    # TGV2 Denoising Step
    - tgvDenoise:
        lambda: 100.0           # Data fidelity weight; higher = less smoothing (1.0-1000.0)
        alpha0: 1.0             # Curvature/second-order TGV weight; higher = smoother ramps, less staircase (0.1-10.0)
        alpha1: 2.0             # Gradient/first-order TGV weight; higher = flatter regions, softer edges (0.1-10.0)
        iterations: 100         # Number of Chambolle-Pock iterations (20-500)
    # Deconvolution Step (Richardson-Lucy)
    - deconvolve:
        algorithm: "RichardsonLucy"  # Algorithm: RichardsonLucy, Wiener
        psfSigma: 1.0            # PSF sigma for Gaussian kernel (0.5-5.0)
        iterations: 5            # Number of iterations, only for RichardsonLucy (5-100)
        noiseLevel: 0.01         # Noise level (only for Wiener)
    # Cosmetic Correction Step (hot and cold pixels)
    - cosmeticCorrection:
        mode: Both               # Hot, Cold, Both
        sigmaThreshold: 5.0      # Outlier limit in standard deviations
        checkRadius: 2           # Currently has no effect
        fixRadius: 1             # Radius of the neighborhood whose average a pixel is compared with and replaced by
        minNetNoise: 0.01        # Lower limit of the noise estimate, avoids false detections in smooth areas
    # Channel Remap Step (OSC dual-narrowband: Ha on Red, Oiii on Blue → remap Oiii to Green and Blue)
    - remapChannels:
        red:                        # Output Red channel weights (default: identity — red: 1.0)
          red: 1.0                  # Weight from input Red   (0.0 = ignore, 1.0 = full)
          green: 0.0                # Weight from input Green
          blue: 0.0                 # Weight from input Blue
        green:                      # Output Green channel weights (default: identity — green: 1.0)
          red: 0.0
          green: 0.0
          blue: 1.0                 # Map input Blue (Oiii) to output Green
        blue:                       # Output Blue channel weights (default: identity — blue: 1.0)
          red: 0.0
          green: 0.0
          blue: 1.0                 # Map input Blue (Oiii) to output Blue
    # High Dynamic Range Step
    - highDynamicRange:
        saturationBlurRadius: 3 # Blur radius for saturation calculation
        contrastWeight: 0.2     # Weight for contrast (0.0-1.0)
        saturationWeight: 0.1   # Weight for saturation (0.0-1.0)
        exposureWeight: 1.0     # Weight for exposure (0.0-2.0)
```

## Available Enhancement Step Types

After every step the log shows the background level (median) and the highlights (99.9th percentile), both between 0 and 1.

The enhancement pipeline supports these step types (use exactly one per step):

- **`targetStretch`** - Stretch to a target background and highlight level, see [`targetStretch`](#targetstretch--stretch-to-a-target-background-and-highlight-level)
- **`debayer`** - Convert Bayer pattern to RGB (uses RCD by default)
- **`rotate`** - Rotate image by specified angle
- **`crop`** - Crop image to specified rectangle
- **`scale`** - Resize the image by a uniform scale factor. Parameters: `factor` (Double, default `1.0`; scale multiplier applied to both width and height — `2.0` doubles resolution, `0.5` halves it), `scaling` (interpolation algorithm, default `Bicubic`; valid values: `Nearest` | `Bilinear` | `Bicubic`)

  ```yaml
  # Minimal — scale to 50 % using default Bicubic interpolation
  - scale:
      factor: 0.5

  # Explicit algorithm selection
  - scale:
      factor: 2.0
      scaling: Bicubic   # Nearest | Bilinear | Bicubic
  ```

- **`whitebalance`** - Apply color correction

  Selected with `type`:
  - `Global` (default): makes the median of the whole image neutral, using the values between `valueRangeMin` and `valueRangeMax`.
  - `Local`: makes the median around the `fixPoints` neutral, usually the sky in the corners.
  - `Custom`: multiplies the channels by `customRed`, `customGreen` and `customBlue`.
  - `Stars`: makes the median star neutral. The light above the sky level is multiplied in every channel, the sky keeps its level and color.
  - `Catalog`: calibrates the star colors with the colors of the same stars in the Gaia DR3 catalog (needs a plate solved image and the catalog from the network or the cache, see below). Without plate solution, or without catalog stars, a warning is logged and the image is not changed.

  `Stars` needs a linear image without background gradients: use it after `removeBackground` and before the first stretch.

  ```yaml
  - removeBackground: { method: Polynomial, degree: 2 }
  - whitebalance:
      type: Stars
      minStars: 20           # at least this many usable stars are required (>= 1)
      starSigma: 10.0        # detection limit in multiples of the background noise (> 0); lower it to find fainter stars
      starApertureRadius: 3  # half size of the measured square (1-20), 3 = 7x7 pixels; raise it for large stars (oversampled or drizzled images)
      valueRangeMax: 0.9     # ignore stars with a pixel above this fraction of the channel maximum (saturated)
  - linearPercentile: { minPercentile: 0.0001, maxPercentile: 0.9999 }
  ```

  ![Without white balance, with type Global and with type Stars](images/enhance_whitebalance.jpg)
  *Galaxy M33 with the histograms of red, green and blue (white where all three overlap). Without white balance the three peaks are apart and the image is green. `Global` makes the sky neutral, but the galaxy stays greenish. `Stars` also corrects the galaxy.*

  The average star is assumed to be neutral: a hot star stays bluish and a cool star reddish, but the color of a field that is
  dominated by a young blue cluster or by stars reddened by dust is pulled towards neutral.
  Galaxies and nebulae are corrected with the same gains as the stars.

  At most the 2000 brightest stars are measured. These stars are ignored:
  - saturated stars (`valueRangeMax`), stars too close to the image border and stars without light in one of the channels
  - faint stars (`starSigma`), because of their noise
  - stars whose color is far from the median (more than 2.5 sigma), such as very red stars or blended objects

  The sky level is measured in the darkest quarter of the image, so that a large nebula is not mistaken for sky.
  Saturated star cores become white: the color fades out where all channels are above `valueRangeMax` times their maximum.

  With fewer than `minStars` usable stars, or without red, green and blue channels, a warning is logged and processing continues with the unchanged image.
  Lower `minStars` to calibrate with fewer stars at your own risk.

  The log shows the number of used stars, their median color and the applied gains (the smallest gain is always 1):

  ```
  Star colors: 262 stars, median R/G 1.039, B/G 0.511 -> gains red 1.000, green 1.039, blue 2.036
  ```

  To process several images identically, use the logged gains as `customRed`, `customGreen` and `customBlue` of the type `Custom`.
  `Custom` multiplies the whole value including the sky, which would color the sky. Remove the sky completely before with `offset: 0.0`
  (as below), or add another `removeBackground` after the `Custom` step:

  ```yaml
  - removeBackground: { method: Polynomial, degree: 2, offset: 0.0 }
  - whitebalance: { type: Custom, customRed: 1.0, customGreen: 1.039, customBlue: 2.036 }
  ```

  **`Catalog`** does not assume that the average star is neutral: it looks up the stars of the image in the Gaia DR3 catalog
  (VizieR `I/355/gaiadr3`), converts the catalog color BP-RP of each star into the colors that a typical RGB sensor should record,
  and fits the gains for red and blue (relative to green) that bring the measured star colors to these expected colors.
  A field full of blue or red stars therefore keeps its true colors. As with `Stars`, the light above the sky level is multiplied,
  the sky keeps its level and color, so use it on a linear image without background gradients (after `removeBackground`, before the first stretch).

  ```yaml
  - removeBackground: { method: Polynomial, degree: 2 }
  - whitebalance:
      type: Catalog
      minStars: 20                # at least this many matched stars are required (>= 1)
      catalogMinMagnitude: 8.0    # brightest Gaia G magnitude that is used (brighter stars are usually saturated)
      catalogMaxMagnitude: 17.0   # faintest Gaia G magnitude that is used (fainter stars are noisy)
      catalogMatchRadius: 3.0     # maximal distance in pixels between a detected star and its catalog position (> 0)
      catalogClippingSigma: 2.5   # matched stars whose color is farther than this many sigma from the median are ignored (> 0)
      starSigma: 10.0             # detection limit in multiples of the background noise (> 0)
      starApertureRadius: 3       # half size of the measured square (1-20), 3 = 7x7 pixels
      valueRangeMax: 0.9          # ignore stars with a pixel above this fraction of the channel maximum (saturated)
  - linearPercentile: { minPercentile: 0.0001, maxPercentile: 0.9999 }
  ```

  Requirements:
  - The image must be plate solved (see Platesolve Configuration). The plate solution follows `crop`, auto crop,
    `rotate` and `scale` as well; after another step that changes the image size a warning is logged and the image is not changed.
  - The catalog is downloaded from VizieR (network access) and stored in the cache `~/.kimage-astro-process/star-catalog/`;
    a second run of the same field reads the cache and needs no network.
  - The image needs red, green and blue channels.

  A detected star is only used if it has exactly one catalog star within `catalogMatchRadius`, no other catalog star inside the
  aperture ring (blended stars), a G magnitude between `catalogMinMagnitude` and `catalogMaxMagnitude` and a BP-RP color.
  Saturated stars (`valueRangeMax`) are ignored.

  If the catalog is not available (no network and no cache), there is no plate solution, or fewer than `minStars` stars can be matched,
  a warning with the reason is logged, the image is not changed and processing continues.

  The log shows the number of matched stars, how many were rejected and why, the color spread and the applied gains (the smallest gain is always 1):

  ```
  Catalog colors: 85 matched stars (rejected: 12 outside the magnitude range, 3 without color, 9 with a neighbor, 4 color outliers), spread R/G 0.052, B/G 0.071 -> gains red 1.000, green 1.021, blue 1.634
  ```

- **`removeGreenNoise`** - Remove the green cast and green noise of color cameras (SCNR, average neutral): green above the average of red and blue is reduced to that average. Parameter: `amount` (0.0–1.0, default 1.0). Apply after white balance, usually after stretching. Requires a color image. It also affects really green-dominated pixels, such as the OIII signal of some narrowband palettes.

  ![Recorded colors, synthetic SHO palette, and the palette after removeGreenNoise](images/enhance_palettes.jpg)
  *Eagle Nebula. `remapChannels` puts the red channel into red and green, which gives yellow-green. `removeGreenNoise` limits the green and leaves the typical gold.*
- **`saturation`** - Change the color saturation while keeping luminance and hue. Parameter: `factor` (0.0 = gray, 1.0 = unchanged, default 1.0; try 1.2–1.8). Colors that would clip are only saturated up to the limit. Apply after stretching. Requires a color image.

  ![Saturation factor 1.0, 1.5 and 3.0](images/enhance_saturation.jpg)
  *Eagle Nebula with an Ha + OIII filter. With `factor: 3.0` the red is clipped (the bar at the right end of the histogram) and details are lost.*

  ```yaml
  - removeGreenNoise: { amount: 1.0 }
  - saturation: { factor: 1.4 }
  ```

- **`removeBackground`** - Remove background gradients

  Two methods, selected with `method`:
  - `Interpolate` (default): interpolates smoothly between the `fixPoints` (inverse distance weighting, exact at each fix point), controlled by `power`: a lower `power` gives a smoother background, a higher `power` follows the nearest fix point more closely. With only the four corners the background is a smooth gradient; use `Polynomial` or more fix points for more complex gradients.
  - `Polynomial`: fits a smooth surface to a grid of sky samples, separately per channel. Samples that hit large stars or nebulae are excluded from the fit. Usually the better choice for light pollution gradients. Apply it to the linear image, before stretching.

    ```yaml
    - removeBackground:
        method: Polynomial
        degree: 2          # 1 = tilted plane, 2 = curved (default), up to 6; higher degrees can remove faint nebulosity
        sampleGrid: 16     # sample points horizontally and vertically
        medianRadius: 50   # radius of each sample box in pixels
        kappa: 2.0         # samples further than this many standard deviations from the surface are excluded
        offset: 0.01       # background brightness of the result
        # fixPoints:       # optional: place the samples yourself instead of the grid
        #   type: Custom
        #   customPoints: [ { x: 100, y: 100 }, ... ]
    ```

    An object that fills most of the frame cannot be told apart from the background: use custom sample points or a low degree.

    Choosing the `degree`:
    - `2` for nebulae that fill most of the frame; a higher degree subtracts parts of the nebula and creates false colors.
    - `4` for a compact target with a lot of empty sky, if degree 2 leaves a dark ring or bright corners (vignetting without matching flats).
      Check the corners of the result: if one of them gets a strong color or brightness, go back to `2`.
    - `6` with `sampleGrid: 24` and `kappa: 1.5` for a compact target (a galaxy, a planetary nebula, a globular cluster) with colored glows in the corners or along the edges that degree 2 and 4 leave. The denser grid and the stricter `kappa` keep stars and the target out of the fit, so the high degree follows the color gradients and not the object. Check that faint outer parts of the target are still there.

  ![The same image with a gradient, after degree 2 and after degree 4](images/enhance_removebackground.jpg)
  *Helix Nebula with the gradient of a bright sky. Degree 2 leaves a green glow on the left, degree 4 removes most of it. The brightness is stretched for display.*

- **`autoStretch`** - Automatic STF (Screen Transfer Function) stretch; estimates background and noise from the image, then applies a Midtone Transfer Function to bring the background to a target brightness

  See [Comparison of the Stretches](#comparison-of-the-stretches).

- **`linearPercentile`** - Linear histogram stretching

- **`arcsinh`** - Hyperbolic arcsine stretch; maps [0,1]→[0,1] via `asinh(β·x)/asinh(β)`, lifts faint nebulosity. Every channel is stretched on its own, so bright colors become less saturated

  See [Comparison of the Stretches](#comparison-of-the-stretches).

- **`generalizedHyperbolicStretch`** - Parametric stretch around the symmetry point `SP`. The formula differs from the Generalized Hyperbolic Stretch of Siril and PixInsight, so their parameter values cannot be used here. Uses `SP + asinh(D·sinh(b·(x−SP)))/b` internally, with linear extrapolation outside `[LP, HP]` to protect shadows and highlights. When `b=0`, degenerates to a linear stretch with gain `D`.

  See [Comparison of the Stretches](#comparison-of-the-stretches).

- **`sigmoid`** - S-curve contrast enhancement

  ![Curves of sigmoid for different midpoint and strength](images/enhance_curves_sigmoid.png)
  *Brightness before (horizontal) and after the step (vertical). Lower `midpoint` = brighter, higher `strength` = more contrast. With `strength: 1` and `midpoint: 0.5` nothing changes.*

- **`highlightProtection`** (optional modifier, combinable with any stretch step) — after the stretch is applied, pixels whose luminance exceeds `threshold` are linearly blended back toward the original: fully stretched at `threshold`, fully original at luminance 1.0. Prevents star-core blowout ("star whitening"). Parameter: `threshold` (0.0–1.0, default 0.5).
- **`blur`** - Apply Gaussian blur
- **`sharpen`** - Apply sharpening filter
- **`unsharpMask`** - Apply unsharp mask filter

  ![Original, sharpen, unsharpMask, deconvolution, too strong deconvolution and too strong unsharpMask](images/enhance_sharpening.jpg)
  *Eagle Nebula, 140 frames, enlarged. Top: original, `sharpen` with `strength: 0.5`, `unsharpMask` with `radius: 3`, `strength: 1`.
  Bottom: `deconvolve` with the defaults (`psfSigma: 1.0`, `iterations: 5`), then too strong with `1.5` and `20`: dark rings around the stars.
  Right: `unsharpMask` with `strength: 5` amplifies the noise and the edges.*

- **`reduceNoise`** - Multi-scale median-wavelet noise reduction

  See the comparison at `tgvDenoise`.

- **`tgvDenoise`** - TGV2 (Total Generalized Variation, order 2) denoising via the Chambolle-Pock primal-dual algorithm. Edge-preserving variational method that avoids the "plastic" look of wavelet approaches. Parameters: `lambda` (data fidelity; higher = less smoothing, default 100.0), `alpha0` (curvature weight; higher = smoother ramps, less staircase, default 1.0), `alpha1` (gradient weight; higher = flatter regions, softer edges, default 2.0), `iterations` (Chambolle-Pock iterations, default 100).

  ![Noisy image, after reduceNoise and after tgvDenoise](images/enhance_noise.jpg)
  *Eagle Nebula, only 9 frames, enlarged. `reduceNoise` with `thresholds: [0.06, 0.04, 0.02]`, `tgvDenoise` with `lambda: 5`. Both are much stronger than the defaults to make the effect visible: faint stars and fine details are softened too.*

- **`deconvolve`** - Richardson-Lucy or Wiener deconvolution to restore resolution. Dark rings around the stars mean that it is too strong:
  lower `psfSigma` and `iterations`. See the comparison at `unsharpMask`
- **`cosmeticCorrection`** - Remove hot/cold pixels
- **`highDynamicRange`** - Combine multiple enhancement results

  The steps marked with `addToHighDynamicRange: true` are the exposures; use at least 3-4 of them. They should start
  heavily under-exposed and end over-exposed. The right settings depend on the brightness of the image and of the object,
  so they can be calculated:
  ```yaml
  - highDynamicRange:
      skyTarget: 0.12         # Sky brightness of the result (0-1, measured in the darkest 5% of areas without stars)
      darkObjectTarget: 0.25  # Optional: brightness of the object (0.2% brightest areas without stars) in the first exposure
  ```
  With `darkObjectTarget` the `targetBackground` of the `autoStretch` among the exposures is calculated (the configured
  value is ignored), so that the first exposure shows the object well exposed and the rest dark. A faint object would need
  a bright stretch for this, so the sky of the first exposure is kept below half of the `skyTarget`.
  With `skyTarget` the `midpoint` of the `sigmoid` steps is calculated (the configured value is the upper limit): the
  sigmoids lift the dark first exposure step by step, until the sky of the combined result ends up on the `skyTarget`.
  The last exposures are over-exposed, which brings out the faint outer parts of the object.
  The chain is simulated on a reduced copy of the image and checked on the full image. The log shows the result, for example
  `HDR settings: autoStretch targetBackground 0.006, sigmoid midpoint 0.309`.
  Only `linearPercentile`, `autoStretch` and `sigmoid` steps are allowed between the exposures.

  Averaging exposures from dark to bright compresses the tones, so the combined result looks flat. With `finalSky` and
  `finalObject` the result is spread linearly so that its sky lands on `finalSky` and its object on `finalObject`
  (both are needed). Here the sky is the peak of the brightness histogram (ignoring stars), so a darker vignetted corner or
  noise below the sky does not move the black point; anything darker than the sky ends up black. `finalGamma` (default 1.0) changes the mid-tones in between without moving sky and object:
  above 1.0 gives more contrast. With `finalShoulder` (0.0–1.0, set to 0.6 in the workflow templates, off if absent) pixels brighter than the object are rolled
  off smoothly towards white instead of clipping, which keeps the structure in a bright core. The roll-off starts below
  `finalObject` by this fraction of the range between `finalSky` and `finalObject` (0.0 = starts at `finalObject`). This is independent of `skyTarget`, which only defines the brightness of the exposures.

  ![Orion Nebula with autoStretch and with highDynamicRange](images/enhance_hdr.jpg)
  *Orion Nebula. A single stretch burns out the core, the combined exposures keep its structure and the stars in it.*

  ![highDynamicRange with finalGamma 1.0, 1.35 and 2.0](images/enhance_finalgamma.jpg)
  *`finalGamma` with the same sky and object level: higher values darken the mid-tones and the faint outer parts.*

- **`extractStars`** - Separate stars and background via inpainting, process independently, recombine. Parameters: `factor` (star radius multiplier × FWHM, default 2.0), `softMaskBlurRadius` (feather radius, default 5), `inpaint` (background fill: `None` | `Annulus` | `Erosion` | `Polynomial` | `RBF` | `Telea`, default `Erosion`), `starImageAlgorithm` (star image creation: `Copy` | `Subtract` | `SoftMaskedMultiply` | `StarNet`, default `Subtract`; `StarNet` runs the external StarNet++ program, configured by `starnetExecutable` (default: `starnet++` on the PATH) and `starnetStride` (default 256)), `mergeAlgorithm` (branch merge: `LinearSoftBlend` | `AdditiveMerge` | `None`, default `AdditiveMerge`). `inpaint: None` uses the legacy copy-and-subtract method.

  See the [comparison with `removeStars`](variants-and-sources.md#starbackground-separation--extractstars).

- **`removeStars`** - Subtract detected stars to produce a starless background image. Parameters: `factor` (star radius multiplier × FWHM, default 1.0), `inpaint` (fill algorithm for holes: `None` | `Annulus` | `Erosion` | `Polynomial` | `RBF` | `Telea`, default `Erosion`)

  The holes of bright stars in a nebula can stay visible, see the [comparison with StarNet++](variants-and-sources.md#starbackground-separation--extractstars).
- **`decompose`** - Split into LRGB/RGB/HSB components, process each, recombine
- **`compositeChannels`** - Assemble named sources (R, G, B) into a single RGB image
- **`remapChannels`** - Apply a linear channel mix to an RGB image. Each output channel (`red`, `green`, `blue`) is a weighted sum whose sources are raw input channels and/or named signals; results are clamped to [0, 1]. Default weights form the identity matrix (safe/non-destructive pass-through).

  **Output channel weights** — each of `red`, `green`, `blue` is a map from source name to weight. Source names are raw channel names (`red`, `green`, `blue`) or declared signal names. Omitting a channel leaves it at its identity default.

  **`signals` block (optional)** — defines named intermediate values computed before output channels are mixed. Each signal entry has one of:
  - `from` — map from raw channel name (`red`, `green`, `blue`) to weight; the weighted sum is clamped to [0, 1] after the optional transform. `from:` and `expression:` are mutually exclusive.
  - `expression` (`String`) — a free-form mathematical formula evaluated per pixel. May reference raw channel names (`red`, `green`, `blue`) and any previously defined signal names (both `from:`-based and expression-based). Signals are evaluated in topologically sorted dependency order regardless of their declaration order in YAML, so an expression signal may reference another expression signal defined later in the file. A cycle between expression signals produces an `IllegalArgumentException` at pipeline start. Supported operators and functions:
    - Arithmetic: `+`, `-`, `*`, `/` with standard precedence; unary `-`; parentheses
    - Numeric literals: integer and decimal (e.g. `2`, `0.05`)
    - `sqrt(x)`, `pow(x, n)`, `abs(x)`, `exp(x)`, `log(x)`, `asinh(x)`
    - `clamp(v)` — clamps to [0, 1]; `clamp(v, lo, hi)` — clamps to [lo, hi]
    - `min(a, b, …)`, `max(a, b, …)` — per-pixel minimum / maximum across 2 or more values
    - `median(a, b, …)` — per-pixel median; even argument count averages the two middle values
    - `avg(a, b, …)` — per-pixel arithmetic mean across 2 or more values
    - **Image-wide aggregate forms** — when called with exactly one bare signal or channel name, these four functions operate over all pixels of that channel and return a single scalar reused for every output pixel:
      - `min(name)` — image-wide minimum; e.g. `ha - min(ha)` shifts the floor to zero
      - `max(name)` — image-wide maximum; e.g. `red / max(red)` normalizes to peak
      - `median(name)` — image-wide median; e.g. `ha - median(ha)` subtracts sky background
      - `avg(name)` — image-wide arithmetic mean
      - `p99(name)`, `p999(name)` — image-wide 99th / 99.9th percentile, a robust measure of how bright the signal gets; e.g. `median(ha) + (oiiiRaw - median(oiiiRaw)) * (p999(ha) - median(ha)) / (p999(oiiiRaw) - median(oiiiRaw))` matches the strength of `oiiiRaw` to `ha`
      - Combining them: `(ha - min(ha)) / (max(ha) - min(ha))` produces a full linear stretch
      - The argument must be a bare name — `max(red + green)` is rejected at pipeline start with a descriptive error
    - Division by zero, `sqrt` of a negative, or `log(0)` silently produces `0.0` (no crash)
    - An unknown function name or a reference to an undeclared signal name → `IllegalArgumentException` at pipeline start
  - `transform` (optional, for `from:`-based signals only) — applies a non-linear correction after the mix:
    - `type: power` — applies `value ^ gamma`; `gamma` defaults to `1.0` (identity). Use `gamma > 1` to darken a signal, `gamma < 1` to brighten it.
    - `type: linear` — applies `scale * value + offset`; `scale` defaults to `1.0`, `offset` defaults to `0.0`. Note: a negative `offset` will clip shadow detail to 0.
    - `type: sigmoid` — applies a logistic S-curve `1 / (1 + exp(-strength * (value - midpoint)))`; `midpoint` defaults to `0.5` (inflection point), `strength` defaults to `5.0` (steepness). Compresses extreme values while preserving midtone contrast.
    - `type: asinh` — applies a normalized arc-hyperbolic-sine stretch `asinh(scale * value) / asinh(scale)`; `scale` defaults to `1.0`. Higher scale = more aggressive shadow lift. Maps 0→0 and 1→1 regardless of scale.

  Use only letters, digits and `_` in signal names: a name with `-` cannot be used in an expression.

  Signal values are computed once per pixel and shared across all output channels that reference them. Signal names cannot appear in another signal's `from` map; use `expression:` for signal-to-signal references. Unknown source names in output weight maps or signal `from` maps produce an `IllegalArgumentException` at pipeline start.

  **Narrowband HOO with expression signal example** — extracts Ha from Red and Oiii from Green/Blue, then computes a synthetic ratio signal and routes everything into output channels:

  ```yaml
  enhance:
    steps:
      - remapChannels:
          signals:
            ha:
              from:
                red: 1.0
            oiii:
              from:
                green: 0.7
                blue: 0.3
            s_synthetic:
              expression: "ha * ha / (oiii + 0.05)"
          red:
            ha: 1.0
          green:
            s_synthetic: 1.0
          blue:
            oiii: 1.0
  ```

  The `+ 0.05` epsilon in the denominator guards against division by zero in dark sky regions where the Oiii signal is near 0. Without it, black pixels in the Oiii frame would produce `Infinity`, which is coerced to `0.0` — but the epsilon preserves the relative ratio shape across faint signal areas.

  **Normalization with aggregate functions** — use image-wide `min`/`max` to normalize a channel to [0, 1] without hard-coding values:

  ```yaml
  enhance:
    steps:
      - remapChannels:
          signals:
            ha:
              from:
                red: 1.0
            ha_norm:
              expression: "(ha - min(ha)) / (max(ha) - min(ha))"
          red:
            ha_norm: 1.0
          green:
            ha_norm: 0.5
          blue:
            ha_norm: 0.0
  ```

  `min(ha)` and `max(ha)` each scan all pixels of the `ha` signal once before the per-pixel loop begins, so every output pixel sees the same globally computed scalar. Aggregate functions work on computed (expression) signals too — `max(ha_norm)` would scan the fully-evaluated `ha_norm` matrix.

  > **Note:** Expression signals are most meaningful when the data is still linear (before stretching). Ratio formulas such as `ha / oiii` behave very differently on stretched vs. linear data — apply `remapChannels` early in the enhance step list, before any `sigmoid` or `autoStretch` step.
- **`mergeWith`** - Merge a named source (a `sources` entry or the stars stored by `extractStars.starsOutputName`) into the current image. `method`: `Hdr` (HDR-blend, default), `Screen` (`1-(1-a)(1-b)`, adds without clipping) or `Add` (sum, clipped at 1)
- **`combineLuminance`** - Use the luminance of a named source for the color image (LRGB, or H-alpha as luminance). Parameters: `image` (name of the source), `strength` (0.0-1.0, default 0.5), `matchBrightness` (default true), `saturation` (default 1.0)
- **`stackSources`** - Combine named sources using any stack algorithm, with optional `weights` for the average based algorithms
- **`maskedProcess`** - Apply different steps inside/outside a spatial mask
- **`quantize`** - Reduce image to a fixed number of intensity levels per channel (posterization)
- **`edge`** - Detect or enhance edges using configurable kernel filters

### `targetStretch` — Stretch to a Target Background and Highlight Level
Stretches a linear image in one step. The curve is calculated from the image, so the same settings give a similar
brightness for different targets. Use it instead of a chain of stretch and `sigmoid` steps.
```yaml
- targetStretch:
    look: Natural              # Natural     = dark sky (0.12), bright cores keep their detail (0.85)
                               # FaintDetail = brighter sky (0.22) and highlights (0.95): shows more faint
                               #               detail, but also more noise, and flattens the cores
    # targetBackground: 0.12   # Overrides the background of the look
    # targetHighlight: 0.85    # Overrides the highlight limit of the look
    shadowClipping: 2.8        # Values below median - shadowClipping x sigma become black
    highlightPercentile: 0.999 # Which percentile counts as highlight
```
The background reaches its target exactly. The highlights are only compressed if they would end up above their target.

### Comparison of the Stretches

![The linear image and the same image after the different stretches](images/enhance_stretches.jpg)
*Galaxy M33 after background removal and white balance, with histograms. Settings: `autoStretch` with `targetBackground: 0.1`, `arcsinh` with `beta: 500`,
`generalizedHyperbolicStretch` with `D: 100`, `b: 8`, `SP: 0`, `sigmoid` with `midpoint: 0.3`, `strength: 2`, `targetStretch` with `targetBackground: 0.12`, `targetHighlight: 0.9`.*

- `targetStretch` and `autoStretch` measure the image, so the same settings fit most images.
- `arcsinh` and `generalizedHyperbolicStretch` are fixed curves. They also lift the sky and do not set a black point, so the result is gray
  if the sky is not removed first, here with `linearPercentile` and `minPercentile: 0.02`. The right values depend on the brightness of the image.
- `sigmoid` adds contrast to an image that is already stretched.

![Curves of arcsinh and generalizedHyperbolicStretch](images/enhance_curves_stretch.png)
*Brightness before (horizontal) and after the step (vertical). The steeper the start of the curve, the more the faint parts are lifted.*

## Parameter Ranges and Tips

**Debayer Algorithms:**
- `None` / `Nearest` / `SuperPixel` / `SuperPixelHalf` — fast but low quality; useful for quick preview or alignment passes
- `Bilinear` — simple 4-neighbor average; fast, slight color blurring at edges
- `Monochrome` — converts Bayer mosaic to luminance only (no color separation)
- `AHD` — Adaptive Homogeneity-Directed; good quality, edge-aware
- `GLI` — Gradient-Limited Interpolation; similar to AHD with gradient-guided green channel
- `VNG` — Variable Number of Gradients; selects only low-gradient directions per pixel, reducing zipper artefacts at fine edges; good balance of quality and sharpness
- `PPG` — Patterned Pixel Grouping; uses hue-transit (ratio) correction for natural color transitions; works well for high-saturation subjects
- `AMaZE` — multi-pass Laplacian-corrected color-difference interpolation; high detail and color accuracy; slowest algorithm; can produce zipper artifacts in narrowband frames with near-zero Green signal
- `RCD` — Ratio Corrected Demosaicing; interpolates color ratios (R/G, B/G) instead of absolute differences; numerically stable when the Green channel contains near-zero signal, making it the recommended choice for dual-narrowband OSC captures; also delivers high-quality results on broadband RGB frames; **the default algorithm**

**Star Detection:**
- `starThreshold`: 0.1 (more stars, noisier) to 0.5 (fewer stars, cleaner)
- `maxStars`: 50 (faster) to 500 (more accurate alignment)
- `positionTolerance`: 1.0 (strict) to 10.0 (tolerant)

**Auto Stretch (autoStretch):**
- `shadowClipping`: 1.0 (bright background) to 5.0 (dark background) — multiplier for MAD-based noise estimate that sets the black point; default 2.8 matches PixInsight AutoSTF
- `targetBackground`: 0.05 (dark) to 0.3 (bright) — normalized value where the background lands after stretching; default 0.1
- `perChannel`: `false` (one curve for all channels, keeps the color balance) / `true` (one curve per channel, more aggressive and may shift colors). In both cases the curve is applied to every channel, so bright colors become less saturated: use `saturation` afterwards if needed

**Enhancement Values:**
- `minPercentile`: 0.0001 (conservative) to 0.01 (aggressive, clips more shadows)
- `maxPercentile`: 0.95 (aggressive, clips more highlights) to 0.9999 (conservative)
- `sigmoid.midpoint`: 0.001 (very bright) to 1.0 (very dark)
- `sigmoid.strength`: 0.1 (subtle) to 5.0 (extreme)

**Noise Reduction:**
- Use higher threshold values (0.1) for aggressive noise reduction
- Use lower threshold values (0.001) for subtle noise reduction
- Multiple threshold levels process different noise scales

**Cosmetic Correction:**
- `mode`: `Hot` (bright outliers), `Cold` (dark outliers), or `Both` (default)
- `sigmaThreshold`: 3.0 (aggressive) to 10.0 (conservative)
- `fixRadius`: 1 (3x3 area) to 3 (7x7 area)

**Deconvolution:**
- `psfSigma`: default 1.0. Raise it carefully for stars with a large FWHM: if it is too large, dark rings appear around the stars
- `iterations`: default 5, more iterations sharpen more, but also amplify noise and rings. `Wiener` does not use it
- Best results achieved after good calibration and stacking
- Too many iterations can introduce artifacts/noise amplification

**Quantize:**
- `levels`: 2 (binary) to 256 (full 8-bit, near-lossless); default 16 gives visible posterization; minimum 2

*Photos © Eric Obermühlner*
