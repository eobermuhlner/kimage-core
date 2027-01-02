# Pipeline Variants

[Back to the README](../README.md)

The enhancement stage supports several advanced branching patterns that go beyond the single linear pipeline.

## Variant Processing — Compare Enhancement Settings

Run multiple enhancement configurations on the same stack and produce a separate output for each.

![Six branches of the osc-broadband workflow](images/readme_variants.jpg)
*Six of the branches that `osc-broadband` creates from one stack (M16, 149 x 60 s, configuration version 5.2.0).*

```yaml
enhance:
  branches:
    - name: "soft"
      steps:
        - sigmoid: { midpoint: 0.3, strength: 0.8 }
    - name: "aggressive"
      steps:
        - sigmoid: { midpoint: 0.2, strength: 1.5 }
        - sharpen: { strength: 0.4 }

output:
  outputName: "{firstInput}_{branchName}"   # {branchName} is filled per branch
```

Each branch writes its own output files. The `{branchName}` token inserts the branch name into the filename.

Any `steps` defined at the `enhance` level run once as a shared prefix before the branches diverge — useful for common preparation steps (noise reduction, background extraction, crop) that would otherwise be duplicated in every branch:

```yaml
enhance:
  steps:
    - reduceNoise: { thresholds: [0.001] } # runs once, shared by all branches
  branches:
    - name: "soft"
      steps:
        - sigmoid: { midpoint: 0.3, strength: 0.8 }
    - name: "aggressive"
      steps:
        - sigmoid: { midpoint: 0.2, strength: 1.5 }
```

The shared prefix result is cached under `astro-process/enhanced/common/`; each branch's steps are cached under their own subdirectory.

## Nested Branches — Shared Color Mapping with Multiple Stretches

A branch can contain its own `branches` list, letting you share a common processing step across related variants without repeating YAML. Output files are written only at the leaf branches; intermediate parent branches produce no output.

```mermaid
flowchart LR
    stack[Stacked image] --> hoo["HOO: remapChannels (runs once)"]
    hoo --> soft["Soft: sigmoid"] --> f1([HOO_Soft])
    hoo --> hard["Hard: sigmoid"] --> f2([HOO_Hard])
```

```yaml
enhance:
  branches:
    - name: "HOO"
      steps:
        - remapChannels:          # color mapping runs once for all children
            signals:
              ha:   { from: { red: 1.0 } }
              oiii: { from: { green: 0.7, blue: 0.3 } }
            red:  { ha: 1.0 }
            green: { oiii: 1.0 }
            blue:  { oiii: 1.0 }
      branches:
        - name: "Soft"
          steps:
            - sigmoid: { midpoint: 0.35, strength: 0.9 }
        - name: "Hard"
          steps:
            - sigmoid: { midpoint: 0.25, strength: 1.4 }

output:
  outputName: "{firstInput}_{branchName}"
```

`{branchName}` is automatically built by joining ancestor and leaf names with `_`, so the two output files above are named `…_HOO_Soft` and `…_HOO_Hard`. Cache directories mirror the nesting: `astro-process/enhanced/HOO/Soft/` and `astro-process/enhanced/HOO/Hard/`.

Nesting can go as deep as needed. A branch with an empty `branches` list is treated as a leaf.

### `outputName` — Override the `{branchName}` Token

Set `outputName` on any branch to control the `{branchName}` token value instead of using the auto-joined names:

```yaml
enhance:
  branches:
    - name: "HOO"
      outputName: "Palette"       # overrides the join prefix for all descendants
      steps:
        - remapChannels: { green: { blue: 1.0 } }
      branches:
        - name: "Soft"            # {branchName} → "Palette_Soft"
          steps: [ { sigmoid: { midpoint: 0.35 } } ]
        - name: "Hard"            # {branchName} → "Palette_Hard"
          steps: [ { sigmoid: { midpoint: 0.25 } } ]
```

Resolution rules (evaluated at each leaf, innermost wins):
1. Leaf has `outputName` → use it directly.
2. An ancestor has `outputName` → `"<ancestorOutputName>_<names from that ancestor down to the leaf>"`.
3. No `outputName` anywhere → join all ancestor and leaf names with `_` (default behavior).

`outputName` on a non-leaf branch has no direct effect on output (non-leaves never write output), but it sets the prefix for all descendant leaves that do not override it.

---

## Per-Frame Mode — Timelapse / Animation

Skip stacking and process each aligned frame individually to produce a numbered image sequence. Only `enhance.steps` are used, `enhance.branches` are ignored.

```yaml
stack:
  perFrame: true

enhance:
  steps:
    - linearPercentile: { minPercentile: 0.0001, maxPercentile: 0.9999 }
    - sigmoid: { midpoint: 0.35, strength: 1.0 }

output:
  outputName: "frame_{frameIndex}"    # {frameIndex} is the 1-based frame number
  outputImageExtensions: ["png"]
```

---

## Star/Background Separation — `extractStars`

Separate stars from background nebulosity, process each independently, then recombine with soft masking.

A stretch that is strong enough for a faint nebula also makes the stars bright and large. Separated, the nebula gets the strong stretch and the stars a gentle one:

![Without separation, starless image, star image and the recombined image](images/readme_star_separation.jpg)
*Eagle Nebula (M16), 149 x 60 s broadband, version 5.5.0, stars separated with StarNet++ (`starImageAlgorithm: StarNet`).
1: stars and nebula stretched together. 2: starless image (`backgroundBranch`) with the same stretch settings. 3: star image (`starsBranch`) with a gentle stretch.
4: 2 and 3 recombined: the stars are smaller and the structure of the nebula is visible. Configuration: [tools/readme/starless.yaml](../tools/readme/starless.yaml).*

```mermaid
flowchart LR
    image[Image] --> split{{extractStars}}
    split -->|stars| stars["starsBranch: gentle stretch"]
    split -->|starless| background["backgroundBranch: strong stretch"]
    stars --> merge{{"mergeAlgorithm"}}
    background --> merge
    merge --> result[Recombined image]
```

The background is reconstructed by inpainting star regions, giving a hole-free background image. The stars branch receives the inpainted-background-subtracted signal — pure star excess with no nebulosity contribution. Set `inpaint: None` to fall back to the legacy copy-and-subtract method.

```yaml
enhance:
  steps:
    - linearPercentile: { minPercentile: 0.0001, maxPercentile: 0.9999 }
    - extractStars:
        starMaskAlgorithm: FwhmEllipse           # Star mask algorithm (see table below)
        factor: 2.0                              # FwhmEllipse / GaussianPsfFit: radius multiplier × FWHM
        softMaskBlurRadius: 5                    # Gaussian feather radius applied to all mask algorithms
        inpaint: Erosion                         # Background fill: None | Annulus | Erosion | Polynomial | RBF | Telea
        starImageAlgorithm: Subtract             # Star image creation: Copy | Subtract | SoftMaskedMultiply | StarNet
        mergeAlgorithm: AdditiveMerge            # Branch merge: LinearSoftBlend | AdditiveMerge | None
        starThreshold: 0.1                       # Lower = more stars (FwhmEllipse / GaussianPsfFit / RegionGrowing)
        channel: Gray                            # Channel for star detection / mask computation
        # Algorithm-specific parameters (only the relevant ones take effect):
        diskRadius: 10                           # WhiteTopHat: morphological disk radius in pixels
        blurRadius: 20                           # GaussianBlurDiff: blur radius for background estimation
        dogRadius1: 2                            # DifferenceOfGaussians: small (star-scale) blur radius
        dogRadius2: 10                           # DifferenceOfGaussians: large (background-scale) blur radius
        maskThreshold: 0.05                      # WhiteTopHat / GaussianBlurDiff / DoG: pixel threshold after subtraction
        windowRadius: 10                         # AdaptiveLocalThreshold: local median window radius
        kappa: 1.5                               # AdaptiveLocalThreshold: pixel must exceed kappa × local median
        percentile: 0.98                         # LuminancePercentile: top-N% brightest pixels are masked
        growthFactor: 0.5                        # RegionGrowing: grow while pixel > background + factor×(peak−background)
        starsBranch:
          steps:
            - reduceNoise: { thresholds: [0.00005] }
        backgroundBranch:
          steps:
            - reduceNoise: { thresholds: [0.0005] }
            - removeBackground: {}
    - sigmoid: { midpoint: 0.3, strength: 1.2 }
```

**`starMaskAlgorithm` options** (the mask is only used with `mergeAlgorithm: LinearSoftBlend` or `starImageAlgorithm: SoftMaskedMultiply`, so it has no effect with the defaults):

| Value | Needs `findStars` | Description |
|---|---|---|
| `FwhmEllipse` | Yes | FWHM-based ellipses per star (default; original behavior). Params: `factor`, `starThreshold`, `channel` |
| `WhiteTopHat` | No | Morphological white top-hat: `original − open(original, disk)`. Params: `diskRadius`, `maskThreshold` |
| `GaussianBlurDiff` | No | Subtract a heavily blurred version and threshold: `original − blur(original, blurRadius)`. Params: `blurRadius`, `maskThreshold` |
| `DifferenceOfGaussians` | No | Scale-selective: `blur(img, dogRadius1) − blur(img, dogRadius2)`. Params: `dogRadius1`, `dogRadius2`, `maskThreshold` |
| `RegionGrowing` | Yes | BFS outward from each star peak until pixel drops below background fraction. Params: `growthFactor`, `starThreshold`, `channel` |
| `GaussianPsfFit` | Yes | 2D brightness-weighted moment fit per star for accurate PSF sigma; draws ellipses with fitted FWHM. Params: `factor`, `starThreshold`, `channel` |
| `AdaptiveLocalThreshold` | No | Per-pixel: flag if value exceeds `kappa × localMedian`. Params: `windowRadius`, `kappa` |
| `LuminancePercentile` | No | Mask pixels above the Kth percentile of the channel histogram. Params: `percentile` |

**`starImageAlgorithm` options:**

| Value | Description |
|---|---|
| `Copy` | Legacy method: copy star pixels only (hard edges, zero elsewhere) |
| `Subtract` | Subtract inpainted background from original (default) |
| `SoftMaskedMultiply` | Multiply original by soft star mask (feathered edges) |
| `StarNet` | Remove the stars with the external [StarNet++](https://www.starnetastro.com/) program: the background is the starless image, the star image is `original − starless`. Needs no star mask or `findStars`. Params: `starnetExecutable`, `starnetStride` |

**Using StarNet++:** install the StarNet++ command line version (v2, 16 bit TIFF, needs a CPU with AVX) and make `starnet++` available on the `PATH`, or set `starnetExecutable` to the full path of the executable (for example `C:/Apps/StarNetv2CLI_Win/starnet++.exe`). StarNet++ loads its network weights from the directory of its executable, so `kimage` starts it there. The run fails at the start (before calibrating) with an error if a step needs StarNet++ and it is not found. StarNet++ works best on a stretched (non-linear) image: either place `extractStars` after the stretch, or use it on linear data with `starnetStretch` (see below). `starnetStride` (default 256) is the tile stride; a smaller value is slower but reduces tile seams.

**StarNet++ on linear data:** StarNet++ removes too much from a linear image (dark rings and holes in the star cores). Set `starnetStretch` (for example `0.25`) to stretch the image temporarily so that its median becomes that value; the stretch is undone on the starless result, so the split stays linear and `star image = original − starless` is exact. An image that is already brighter than that is not stretched. Default: no stretch. `starMaskAlgorithm` is only used if `mergeAlgorithm` is `LinearSoftBlend`.

```yaml
    - extractStars:
        starImageAlgorithm: StarNet
        # starnetExecutable: C:/Apps/StarNetv2CLI_Win/starnet++.exe   # optional, default: starnet++ on the PATH
        starsBranch:
          steps:
            - saturation: { factor: 0.5 }
```

**Same stars on every palette, and starless outputs.** `extractStars` can run once in the common steps and keep the stars aside: with `mergeAlgorithm: None` it returns only the processed starless image, and `starsOutputName` stores the processed stars under a name. The branches then work on the starless image only (so palette formulas never touch the stars), and a `mergeWith` step puts the stars back at the end. Nested branches give both a starless and a with-stars output of every palette. StarNet++ runs once. The stars are also written to `astro-process/enhanced/registry/<name>`, so a resumed run finds them again.

```yaml
enhance:
  steps:
    - removeBackground: { method: Polynomial, degree: 2 }   # linear steps first
    - extractStars:
        starImageAlgorithm: StarNet
        starnetStretch: 0.25               # StarNet++ needs a stretched image, the result is linear again
        mergeAlgorithm: None               # return the starless image
        starsOutputName: stars
        starsBranch:
          steps:
            - arcsinh: { beta: 1500 }      # gentle stretch: small stars, not overblown
            - saturation: { factor: 0.3 } # dual-band star colors carry little information, desaturate them
        backgroundBranch:
          steps:
            - targetStretch: { targetBackground: 0.15, targetHighlight: 0.9 }
            - reduceNoise: { thresholds: [0.03, 0.01, 0.003] }
  branches:
    - name: HOO
      steps:
        - remapChannels: { red: { red: 1.0 }, green: { green: 0.5, blue: 0.5 }, blue: { green: 0.5, blue: 0.5 } }
      branches:
        - name: starless                    # output: HOO_starless
          outputName: HOO_starless
        - name: stars                       # output: HOO
          outputName: HOO
          steps:
            - mergeWith: { image: stars, method: Screen }
```

**`mergeAlgorithm` options:**

| Value | Description |
|---|---|
| `LinearSoftBlend` | Blend branches using soft star mask |
| `AdditiveMerge` | Add processed background + stars (default; no mask needed, faster) |
| `None` | Do not merge: the step returns the processed background (the starless image) only. Use it with `starsOutputName` to put the stars back later |

The stars are detected in the image that the step receives, with the `starThreshold` and `channel` of the step.

---

## Star Removal — `removeStars`

Remove stars entirely to produce a starless image, useful for processing nebulosity independently or creating starless outputs.

![Original, result of removeStars and result of StarNet++](images/readme_star_removal.jpg)
*Center of M16. Middle: `removeStars` with `factor: 2.0` and `inpaint: Telea` needs no other program, but faint stars and spots at the bright stars remain.
Right: `extractStars` with `starImageAlgorithm: StarNet` needs StarNet++ and gives the cleaner result, above all in front of a nebula and in dense star fields.*

If rings remain around the bright stars, raise `factor` (for example to 2.0). `removeStars` can take many minutes on a large image with very many stars.

```yaml
enhance:
  steps:
    - removeStars:
        factor: 1.0           # Star ellipse radius multiplier × FWHM (default 1.0)
        inpaint: Erosion       # Fill algorithm for star holes (default: Erosion)
    - sigmoid: { midpoint: 0.3, strength: 1.2 }
```

The stars are detected in the image that the step receives, with `align.starThreshold`. All detected stars are removed, except detections that are more than 8 times larger than the median star, more than 2 times larger without being among the brightest, or more than 2:1 elongated: these are usually parts of nebulae or galaxies. An extremely bright star can remain for the same reason, and so can the dense core of a star cluster.

**`inpaint` algorithms:**

| Value | Description | Quality | Speed |
|---|---|---|---|
| `None` | Leave star holes as black | — | Fastest |
| `Annulus` | Fill with median of a thin ring just outside the star ellipse | Good | Fast |
| `Erosion` | BFS inward from boundary, averaging known neighbors each layer (default) | Good | Fast |
| `Polynomial` | Fit a 2-D plane through the annulus boundary samples | Very good | Fast |
| `RBF` | Thin-plate spline through boundary samples | Very good | Moderate |
| `Telea` | Fast-marching fill with distance-weighted gradient propagation | Excellent | Moderate |

**Recommendation:** `Erosion` for a fast general-purpose fill; `Polynomial` for stars on smooth sky backgrounds; `Telea` for best quality over structured backgrounds (nebulosity, gradients).

---

## Per-Channel / LRGB Processing — `decompose`

Decompose the image into components, process each independently, then recombine.

```yaml
enhance:
  steps:
    - decompose:
        mode: LRGB        # LRGB | RGB | HSB
        luminance:
          steps:
            - reduceNoise: { thresholds: [0.0002] }
            - sharpen: { strength: 0.3 }
        color:
          steps:
            - whitebalance: { type: Global }
    - sigmoid: { midpoint: 0.4, strength: 1.0 }
```

| Mode | Branches | Sub-image | Recombine |
|------|----------|-----------|-----------|
| `LRGB` | `luminance` (gray), `color` (RGB) | Perceived brightness (gray with the same CIE lightness); full RGB | Lightness of the luminance branch, hue of the color branch (CIE L\*a\*b\*) |
| `RGB` | `red`, `green`, `blue` | Single-channel gray | `MatrixImage(r,g,b)` |
| `HSB` | `hue`, `saturation`, `brightness` | Single-channel gray | HSB → RGB conversion |

A null branch (omitted key) means pass-through — that component is unchanged.

To take the luminance from another stack (a luminance filter, or H-alpha) use [`combineLuminance`](#luminance-from-another-stack--combineluminance).

---

## Luminance from Another Stack — `combineLuminance`

Use the luminance of a [named source](#named-sources--combine-existing-stacks) for the color image: classic LRGB with a luminance filter, or the
H-alpha image of a narrowband stack to bring out the structures of an emission nebula.

```yaml
sources:
  - name: "ha"                  # astro-process/ha/stacked, aligned to this stack, same size, stretched, without stars

enhance:
  steps:
    - targetStretch: { look: Natural }
    - combineLuminance:
        image: "ha"
        strength: 0.5           # 0.0 = luminance of the image itself, 1.0 = only the source (default 0.5)
        matchBrightness: true   # Give the source the brightness distribution of the image first (default true)
        saturation: 1.15        # Color strength (default 1.0 = unchanged)
```

- **How it works:** the lightness is replaced in the CIE L\*a\*b\* color space, the hue is kept. The color becomes stronger
  or weaker together with the lightness. Colors that cannot be displayed get less saturated instead of being clipped.
- **Order:** use it on the stretched image, and best without stars: remove them with `extractStars`, and add the color
  stars with `mergeWith` afterwards. Narrowband stars have another brightness and halos.
- **`strength`:** for a luminance filter use `1.0`. For H-alpha use about `0.3` to `0.6`: it shows nothing of blue
  reflection nebulae and OIII, they become dark with `1.0`.
- **`matchBrightness`:** with `true` the source may be linear or stretched in another way, only the order of its values is
  used. With `false` the source must already be stretched like the image.
- The source is not changed by the enhance steps of this run. An RGB source is used with its perceived brightness, so
  prepare an H-alpha source as gray image (for a dual-band stack with `remapChannels`, all three outputs from `red`).

---

## Masked/Regional Processing — `maskedProcess`

Apply different enhancement steps inside and outside a spatial mask, then blend.

```yaml
enhance:
  steps:
    - maskedProcess:
        mask:
          source: Luminance     # Stars | Luminance | File
          threshold: 0.3        # Luminance: pixel cutoff (0–1)
          blur: 10              # Stars, Luminance: feather radius in pixels
          factor: 2.0           # Stars: ellipse radius multiplier × FWHM
        insideMask:
          steps:
            - reduceNoise: { thresholds: [0.0001] }
        outsideMask:
          steps:
            - reduceNoise: { thresholds: [0.0008] }
            - removeBackground: {}
```

| Mask source | How the mask is built |
|-------------|----------------------|
| `Stars` | Ellipses (`factor` × FWHM) around the detected stars (`align.starThreshold`, without detections that are too large or elongated), Gaussian-feathered |
| `Luminance` | Pixels above `threshold` → 1, below → 0; Gaussian-feathered |
| `File` | Load grayscale PNG from `maskFile` path (pixel values = weight) |
| `Platesolve` | **Not implemented yet:** the mask of the object `objectName` is always empty, so only `outsideMask` has an effect |

---

## Mono Camera — Combine the Filters

The frames of a mono camera are stacked separately for every filter, and the finished stacks are combined into one color image:

1. Use one directory per filter (`R/`, `G/`, `B/`) and run `kimage-astro-process init mono-rgb` and `kimage-astro-process process` in each of them.
2. Align the G and B stacks to the R stack with another program. They need the same size and framing.
   Use the linear images in `astro-process/stacked/`, not the finished images in `astro-process/output/`.
3. In the directory `R/` put the aligned stacks into `astro-process/G/stacked/` and `astro-process/B/stacked/`, and change `kimage-astro-process.yaml`:
   add `sources`, and make `compositeChannels` the **first** enhance step, before `rotate` and `crop`:

   ```yaml
   sources:
     - name: "G"
     - name: "B"

   enhance:
     steps:
       - compositeChannels: { red: "main", green: "G", blue: "B" }
       # ... the other steps of the workflow
   ```

4. Delete `astro-process/enhanced` and run `kimage-astro-process process --from-stacked` in `R/`.

True narrowband images (SHO, HOO) from separate Ha, OIII and SII filters work in the same way, see the next section, also for the rules for the files.

---

## Named Sources — Combine Existing Stacks

Enhance steps can combine the stacked image of this run with other stacked images, for example of another filter. Declare each of
them as a named source and put its image into `astro-process/<name>/stacked/`:

- **The stacks must already exist.** A source is only loaded. It is never calibrated, aligned or stacked: only its `name` is used,
  the settings `format`, `calibrate`, `align` and `stack` of a source have no effect. Process every source on its own first, in a
  separate directory.
- **The stacks are not aligned to each other.** The images need the same size and framing as the stack of this run, otherwise stars
  and nebulae are doubled. Align them with another program before you copy them.
- The image must have the extension `format.outputImageExtension` (default `tif`) and be the only one in the directory. Do not
  copy the `_stacked-max_` image.
- The stack of the frames of this run has the name `main`, so it needs no entry in `sources`.
- If a source has no stacked image, a warning names the source and the expected directory. A step that uses this source then
  stops the run; an `enhance.input` that is not available is replaced by `main`.
- If you replace the image of a source later, delete `astro-process/enhanced`, otherwise the finished steps are reused.
- Sources are not available with `stack.perFrame: true`.

For several nights of the same target use [`sessions`](multi-night.md#several-nights-of-one-target) instead: it calibrates, aligns and stacks
the frames of all nights together.

**Narrowband Palette Synthesis**

Here the frames of this run are the Ha frames, and the finished OIII and SII stacks are in `astro-process/OIII/stacked/` and
`astro-process/SII/stacked/`:
```yaml
sources:
  - name: "OIII"
  - name: "SII"

enhance:
  branches:
    - name: "SHO"
      steps:
        - compositeChannels: { red: "SII", green: "main", blue: "OIII" }
        - sigmoid: { midpoint: 0.3, strength: 1.2 }
    - name: "HOO"
      steps:
        - compositeChannels: { red: "main", green: "OIII", blue: "OIII" }
        - sigmoid: { midpoint: 0.3, strength: 1.0 }

output:
  outputName: "{firstInput}_{branchName}"
```

`compositeChannels` picks the luminance (BT.709) from RGB sources or uses the Gray channel directly from monochrome sources.

**OSC Dual-Narrowband (Ha+Oiii)**

For One-Shot Color cameras with dual-narrowband filters, Ha is recorded on the Red channel and Oiii on Blue. Use `remapChannels` to route Oiii into both Green and Blue for a standard HOO composite. Omitting a channel's config block leaves it at its identity default (Red passes through unchanged):

```yaml
enhance:
  steps:
    - remapChannels:
        green:
          blue: 1.0   # Oiii (input Blue) → output Green
        blue:
          blue: 1.0   # Oiii (input Blue) → output Blue
    - sigmoid:
        midpoint: 0.3
        strength: 1.0
```

For more control, use the `signals` block to define named intermediate values with optional per-signal transforms. This HOO palette example extracts Ha from Red and blends Green+Blue into Oiii, then applies a `power` transform to the Oiii signal to compensate for non-linear sensitivity differences before routing into both output channels:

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
            transform:
              type: power
              gamma: 1.2
        red:
          ha: 1.0
        green:
          oiii: 0.8
          ha: 0.2
        blue:
          oiii: 1.0
    - sigmoid:
        midpoint: 0.3
        strength: 1.0
```

Signal values are clamped to [0, 1] after the transform; output channel values are clamped again after mixing. `remapChannels` is most effective before stretching, while channel data is still linear.

**Balance Ha and OIII before stretching.** On most OSC cameras Ha is several times stronger than OIII. If the weaker signal is not scaled up, the HOO result is a red image with noisy cyan stars, and a stretch that is bright enough for the OIII clips the Ha core. The `osc-narrowband-ha-oiii` workflow therefore matches the OIII signal to Ha on the linear data (background and bright pixels), stretches once with `targetStretch` and derives the other palettes (`Ha`, `Oiii`, `Sii ...`, `SHO ...`) from the balanced and stretched image:

```yaml
enhance:
  steps:
    - removeBackground: { method: Polynomial, degree: 2 }
    - remapChannels:
        signals:
          ha:      { from: { red: 1.0 } }
          oiiiRaw: { from: { green: 0.7, blue: 0.3 } }
          oiii:
            expression: "median(ha) + (oiiiRaw - median(oiiiRaw)) * (p999(ha) - median(ha)) / (p999(oiiiRaw) - median(oiiiRaw))"
        red:   { ha: 1.0 }
        green: { oiii: 1.0 }
        blue:  { oiii: 1.0 }
    - targetStretch: { look: Natural, targetBackground: 0.15, targetHighlight: 0.9 }
    - saturation: { factor: 2.0 }
```

**Exposure-Bracket HDR**

The frames of this run are the long exposures, and the finished stack of the short exposures is in `astro-process/short/stacked/`:
```yaml
sources:
  - name: "short"

enhance:
  steps:
    - mergeWith: { image: "short", method: Hdr }
    - sigmoid: { midpoint: 0.3, strength: 1.0 }
```

Frames are not selected by their exposure time: `minExposureSeconds` and `maxExposureSeconds` have no effect. Put the frames of
different exposure times into separate directories. To stack them all into one image instead of an HDR blend, see
[Different exposure times](multi-night.md#different-exposure-times).

**Several Nights**

List the nights as `sessions`, then all frames are aligned to one reference, and [frame weighting](configuration.md#stacking-configuration) and
outlier rejection work across all nights:
```yaml
sessions:
  - name: "night1"
    directory: "night1"
  - name: "night2"
    directory: "night2"
```

If only the finished stack of another night is left, average it with the stack of this run, for example weighted by the number of
frames. It must already be aligned to the stack of this run, and outliers that remain in it are not rejected:
```yaml
sources:
  - name: "night1"

enhance:
  steps:
    - stackSources:
        images: ["main", "night1"]
        algorithm: Average
        weights: [60, 40]
    - sigmoid: { midpoint: 0.3, strength: 1.0 }
```

`stackSources` uses any existing stacking algorithm. The optional `weights` (one per image, only their ratio matters) work with `Average`, `SigmaClipAverage`, `SigmaWinsorizeAverage` and `WinsorizedSigmaClipAverage`; with other algorithms they are ignored with a warning. If `outputName` is set, the result is also stored in the registry under that name for later reference by other steps.
