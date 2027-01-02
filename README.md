# kimage Astro Image Processing

Automated astrophotography processing: calibrate, align, stack, and enhance your images with one command.

![Helix Nebula processed with kimage-astro-process](docs/images/readme_hero.jpg)
*Helix Nebula (NGC 7293), 148 x 120 s, colour camera. Workflow `osc-broadband` (configuration version 5.2.0), branch `SynLRGB_Full`, cropped.*

From a single frame to the finished image:

![One frame, the stack of 149 frames and the enhanced image](docs/images/readme_stages.jpg)
*Eagle Nebula (M16), 149 x 60 s, same crop of each stage. Left: one calibrated frame. Middle: all frames stacked. Right: the enhanced result.
The first two are linear images, brightened with the same stretch for display: the difference between them is the noise removed by stacking.*

*Photos © Eric Obermühlner*

## Contents

- **Start here:** [Quick Start](#-quick-start) · [Choosing a Workflow](#choosing-a-workflow) · [Organizing Your Files](#organizing-your-files) · [How It Works](#how-it-works)
- **Adjust and fix:** [Common Settings](#common-settings) · [Common Issues & Solutions](#common-issues--solutions) · [Checking Your Frames](#checking-your-frames)
- **Commands:** [Overview](#commands) · [`init`](#init-command) · [`archive`](#archive-command)
- **Going further:** [Several Nights of One Target](#several-nights-of-one-target) · [Drizzle Stacking](#drizzle-stacking-advanced) · [Pipeline Variants](#pipeline-variants) · [Advanced Features](#advanced-features)
- **Look up:** [Complete Configuration Reference](#complete-configuration-reference) (collapsed, open it at the end of this page)

## 🚀 Quick Start

### Prerequisites
- Java 17 or later
- Astrophotography images in FITS or TIFF format (PNG and JPEG work too, with less quality).
  Camera raw files (CR2, NEF, ARW, ...) cannot be read: convert them to FITS or TIFF first.
- Free disk space for the intermediate files, much more than the images themselves need
  (see [Performance Issues](#performance-issues) if disk space or memory is short)
- Optional: calibration frames (bias, dark, flat)
- Optional: [ASTAP](https://www.hnsky.org/astap.htm) to find the sky position and mark objects in the annotated images
- Optional: [StarNet++](https://www.starnetastro.com/) for the `*-starnet` workflows

### Install
1. Download the `.zip` or `.tar` file of the [latest release](https://github.com/eobermuhlner/kimage-core/releases/latest) and unpack it.
2. Add the `bin` directory of the unpacked program to your `PATH`.
3. Open a new terminal and check the installation:
   ```sh
   kimage-astro-process version
   ```

<details>
<summary>Build from source instead</summary>

Needs a JDK 17:
```sh
git clone https://github.com/eobermuhlner/kimage-core.git
cd kimage-core
./gradlew installDist       # Windows: .\gradlew installDist
```
The program is created in `build/install/kimage-astro-process`, add its `bin` directory to your `PATH`.

</details>

### Get Your First Result

Put the light frames of one target into a directory, with the calibration frames in the subdirectories `bias`, `dark`, `flat`
and `darkflat` if you have them (see [Organizing Your Files](#organizing-your-files)). Then run:

```sh
# 1. Navigate to your image directory
cd /path/to/your/images

# 2. Create the configuration (scans the directory automatically)
kimage-astro-process init osc-broadband

# 3. Process your images
kimage-astro-process process
```

`osc-broadband` is for colour cameras without narrowband filter. For other cameras and filters see [Choosing a Workflow](#choosing-a-workflow).

`init` prints what it found:
```
Smart init detected:
  Light frames : 42 *.fit in '.'
  Debayer      : enabled (pattern: RGGB)
  Calibration  : bias='bias', dark='dark', flat='flat', darkflat='darkflat'
  Target       : M42
Created kimage-astro-process.yaml
```
Check the summary and correct `kimage-astro-process.yaml` if something is wrong. The calibration line shows the directory names
that will be used, also if they do not exist: a missing or empty directory is skipped. Calibration frames must have the same file extension as the light frames,
a directory with only other files stops the run with an error.

### Try It with a Few Images First
Processing all frames can take hours. For a first test set quick mode in `kimage-astro-process.yaml`:
```yaml
quick: true
quickCount: 3
```
The result is noisy, but shows that everything works. Set `quick: false` again for the full run.

### Find Your Images

| Directory | Content |
|---|---|
| `astro-process/output/` | The finished images |
| `astro-process/annotated/` | The finished images with title and frame, if the workflow creates them |
| `astro-process/stacked/` | The stacked image before the enhancement |

Most workflows write several versions of the image with different colours, the name of the version is part of the file name.
With `osc-broadband` look at `RGB` first, it has the unchanged colours. Delete the `branches` that you do not need from the configuration.

### Change the Look
1. Edit the `enhance` section of `kimage-astro-process.yaml`, for example the [brightness](#final-image-brightness).
2. **Delete the directory `astro-process/enhanced`.** Otherwise the old results are used again and your change has no effect.
3. Run `kimage-astro-process process` again. Only the enhancement is repeated, not the calibration, alignment and stacking.

### Terms

| Term | Meaning |
|---|---|
| Light frame | A photo of the target |
| Bias, dark, flat, darkflat | Calibration frames that remove sensor noise, hot pixels, dust shadows and vignetting |
| OSC | One-shot colour camera, its sensor records all colours at once |
| Debayer | Calculate the full colours from the raw pixels of a colour sensor |
| Narrowband, Ha, OIII, SII | Filters for the light of single gases (hydrogen, oxygen, sulfur) |
| HOO, SHO | Colour palettes that map these gases to red, green and blue |
| Stretch | Brighten a dark linear image so that faint details become visible |
| FWHM | Size of the stars in pixels, smaller is sharper |
| Plate solving | Find the sky position of an image from its stars |

## Choosing a Workflow

**Step 1 — What camera type?**
- **OSC (one-shot colour)** — single sensor capturing R, G, B via a Bayer filter → use any `osc-*` workflow
- **Mono** — single-channel sensor → use `mono-rgb`, once for every filter. The program does not separate frames by filter: R, G and B frames in one
  directory are stacked into one gray image. See [Mono Camera — Combine the Filters](#mono-camera--combine-the-filters)

**Step 2 — What kind of target?**

| If you are shooting… | Use |
|---|---|
| Galaxies, star clusters, emission nebulae under dark skies | `osc-broadband` ← default |
| Emission nebulae with a dual-band Ha + OIII filter (HOO palette) | `osc-narrowband-ha-oiii` |
| A dual-band filter, and you want a synthetic SHO-style palette (see the note below) | `osc-narrowband-ha-oiii-sii` |
| The same HOO palette, StarNet++ installed, want small stars and starless outputs | `osc-narrowband-ha-oiii-starnet` |
| The same SHO-style palette, StarNet++ installed, want small stars and starless outputs | `osc-narrowband-ha-oiii-sii-starnet` |
| A small/compact target, dithered frames, and you want 2× resolution via drizzle | `osc-small-object` |
| Any target where you want to process stars and nebulosity independently | `starless` |

**SHO with a color camera is synthetic:** Ha and SII are both recorded by the red pixels and cannot be separated. The `osc-narrowband-ha-oiii-sii` workflows
use the red channel for both, so red and green of the palette start with the same data. For a true SHO image stack the
frames of every filter separately and combine them, see [Named Sources](#named-sources--combine-existing-stacks).

**Not sure?** Start with `osc-broadband` — it handles most targets well. Switch any time by rerunning `kimage-astro-process init <name> --force`.

### Workflow Templates

These workflow templates are built in (`kimage-astro-process init` lists them too):

| Workflow name | Best for |
|---|---|
| `osc-broadband` | OSC camera, broadband RGB targets (galaxies, nebulae) — **default** |
| `osc-narrowband-ha-oiii` | OSC camera, two-band narrowband (HOO palette) |
| `osc-narrowband-ha-oiii-sii` | OSC camera, synthetic SHO-style palette (SII and Ha are both taken from the red channel) |
| `osc-narrowband-ha-oiii-starnet` | Like `osc-narrowband-ha-oiii`, but the stars are separated with StarNet++ (must be installed): small neutral stars, a stretch tuned to the nebula only, and a starless HOO output |
| `osc-narrowband-ha-oiii-sii-starnet` | Like `osc-narrowband-ha-oiii-sii`, but the stars are separated with StarNet++ (must be installed): small neutral stars on a stretch tuned to the nebula only, and a starless SHO output |
| `osc-small-object` | OSC camera, small objects — includes crop and 2× drizzle, needs dithered frames |
| `starless` | Separate star/nebulosity processing with recombination |
| `mono-rgb` | Mono camera (one filter per run), or frames that are already debayered |

Templates are extracted to a per-user directory on first use so you can inspect and copy them.

## Organizing Your Files

Use one directory per target and run all commands in it:
```
your-project/                   working directory: run init and process here
├── *.fit                       # Light frames (or in a light/ subdirectory)
├── bias/*.fit                  # Bias frames (optional)
├── dark/*.fit                  # Dark frames (optional)
├── darkflat/*.fit              # Dark flat frames (optional)
├── flat/*.fit                  # Flat frames (optional)
└── kimage-astro-process.yaml   # Configuration file (created by init)
```

Calibration directories that several targets share can also be above the working directory, the nearest one wins:
```
<session>/
├── bias/  dark/  darkflat/  flat/
├── <target 1>/                 working directory of the first target
└── <target 2>/                 working directory of the second target
```

`process` searches all parent directories for the configured names, `init` looks for other spellings only up to two levels up.
Check the log for the directories that were used, so that an unrelated `dark` or `flat` directory further up is not taken by mistake.
Set `calibrate.searchParentDirectories: false` to use only the working directory.

**Use matching calibration frames.** The program does not check them:
- Dark frames: same camera, gain, offset, temperature and exposure time as the light frames.
- Bias frames: same camera, gain and offset.
- Flat frames: same telescope, camera orientation, focus and filter. Darkflat frames: same exposure time, gain and offset as the flat frames.

**Delete the master after changing calibration frames.** The stacked masters are stored next to the calibration frames (`master_dark_bayer.tif`, `master_flat_bayer.tif`, ...)
and always reused. New, removed or replaced calibration frames have no effect until you delete the `master_*` file in that directory. The light frames are then calibrated again automatically.

`init` also recognises these common variants automatically:
- Light frames in a `light/` or `lights/` subdirectory (any capitalisation)
- Folders with several image formats: only the most frequent format counts as light frames (thumbnails ending in `_thn`, like the `*_thn.jpg` of ASIAIR, and a few stray images are ignored); with as many files of two formats FITS wins over `tif`, `png` and `jpg`. Camera raw files are also detected, but cannot be processed: convert them first
- Calibration directories named `biases/`, `darks/`, `flats/`, `darkflats/`, `dark_flat/`, `dark_flats/` (case-insensitive)

Anything else (dated folders such as `2024-08-10 Flat`, `Flat_OFF`) is not guessed: set `calibrate.*Directory` in the configuration yourself.

## How It Works

The software automatically handles these steps:
1. **Calibration** - Subtracts bias and dark current; divides by the normalized (darkflat- or bias-subtracted) flat, or by a measured vignette curve
2. **Alignment** - Uses star positions to align all images
3. **Stacking** - Combines aligned images (reduces noise)
4. **Enhancement** - Applies contrast stretching, noise reduction, color balance

With `mosaic.enabled` the steps 1 to 3 run for every panel on its own, then the panels are placed on the sky and stitched into one image
before the enhancement, see [Mosaic Configuration](#mosaic-configuration).

## Common Settings

The settings you are most likely to change:

### Input/Output Formats
```yaml
format:
  inputImageExtension: "fit"    # Your image format (fit, tif, jpg, etc.)
  inputDirectory: "."           # Where your light frames are located, relative to the working directory
```

### Output Formats
```yaml
output:
  outputImageExtensions:      # Choose your output formats
    - "tif"                   # Best quality
    - "jpg"                   # For sharing
    - "png"                   # For web use
```

### Enhancement Steps
Enhancement uses a flexible step-by-step approach. Common steps include:

- **rotate** - Rotate the image
- **crop** - Remove unwanted edges
- **scale** - Resize the image by a uniform scale factor
- **whitebalance** - Color correction
- **autoStretch** - Automatic stretch with a midtones transfer function (STF)
- **edge** - Edge detection/enhancement (Sobel, Laplacian, etc.)
- **linearPercentile** - Histogram stretching
- **arcsinh** - Hyperbolic arcsine stretch
- **generalizedHyperbolicStretch** - Parametric stretch around a chosen brightness
- **sigmoid** - S-curve contrast enhancement
- **reduceNoise** - Noise reduction (multi-scale median wavelet)
- **tgvDenoise** - TGV2 denoising (Total Generalized Variation, edge-preserving)
- **deconvolve** - Richardson-Lucy deconvolution (restores resolution)
- **highDynamicRange** - HDR processing

The workflows contain a complete list of steps, see [The Default Pipeline](#the-default-pipeline--osc-broadband).

### Calibration Frames
```yaml
calibrate:
  biasDirectory: "bias"         # Bias frames location
  darkDirectory: "dark"         # Dark frames location
  flatDirectory: "flat"         # Flat frames location
```

### Alignment Quality
```yaml
align:
  starThreshold: 0.2            # Lower = more stars detected (0.1-0.5)
  maxStars: 100                 # More stars = better alignment
  positionTolerance: 2.0        # Pixel tolerance for alignment
  resampling: Lanczos3          # Bilinear, Bicubic or Lanczos3 (sharpest stars)
```

### Frame Rejection
Frames with clouds, bad seeing, focus drift, wind or tracking errors are rejected before alignment (enabled by default).
The limits are relative to the median of the frames, so they adapt to the optics, seeing and sampling:
```yaml
align:
  reject:
    enabled: true
    maxFwhmRatio: 1.8           # Reject frames with FWHM > 1.8 x median FWHM (soft stars)
    minRoundnessRatio: 0.8      # Reject frames with roundness < 0.8 x median roundness (trailed stars)
    minStarCountRatio: 0.5      # Reject frames with fewer than 50% of the median star count (clouds, haze)
    minSnrRatio: 0.5            # Reject frames with a star SNR below 50% of the median SNR (clouds, haze, bright sky)
```
Run `kimage-astro-process stars` to see which frames would be rejected and why.
During `kimage-astro-process process` the log lists all frames sorted by score, each rated `pass` or `REJECTED: <reason>`.
The calibrated preview image of a rejected frame is renamed to `<name>_preview_REJECTED.jpg`
(and back to `<name>_preview.jpg` if a later run accepts it), so the rejected frames can be checked visually
in `astro-process/calibrated/` by sorting or searching for `REJECTED`.
Only put frames of the same target, filter and exposure time into one session, otherwise a whole group may be rejected
(e.g. the short exposures for having fewer stars). See [Different exposure times](#different-exposure-times).

With [sessions](#sessions-configuration) the limits are compared with different medians:
- **Star count and SNR** with the median of the session of the frame. They depend on the sky of the night, so a moonlit night
  is not rejected because another night was darker, and a cloudy frame is compared with the other frames of its night.
- **FWHM and roundness** with the median of all frames, because soft or trailed stars blur the stacked image.
  A whole night with much softer stars can be rejected; increase `maxFwhmRatio` to keep it.
- The frames of a session with fewer than 3 frames are always compared with the median of all frames.

The reason states the median that was used, e.g. `SNR 8.0 < 50% of median SNR 20.0 of session night2` or
`FWHM 6.10 > 1.80 x median FWHM 3.00 of all frames`.

## Common Issues & Solutions

### Image Format Problems

**Problem: Using TIFF files instead of FITS**
```yaml
format:
  inputImageExtension: "tif"
```

**Problem: Want different output formats**
```yaml
output:
  outputImageExtensions:
    - "tif"    # Highest quality for further processing
    - "jpg"    # For sharing/web
```

### Filename Token Problems

**Problem: Want to extract metadata from filenames for organized output**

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

### Alignment Issues

**Problem: No stars detected for alignment**
- Lower the `starThreshold` (try 0.1)
- Check if images need debayering first
- Make sure images aren't completely over/under exposed

**Problem: Images don't align properly**
```yaml
align:
  starThreshold: 0.1         # Detect more stars
  maxStars: 200              # Use more stars for alignment
  positionTolerance: 5.0     # Allow more tolerance
```
- Also check the stacked `max` file for elongated/streaky stars

### Final Image Brightness

How to change the brightness depends on the stretch that your configuration uses.

**`highDynamicRange` with `skyTarget` and `finalSky`** (`osc-broadband`, `osc-small-object`, `mono-rgb` and the `osc-narrowband-ha-oiii-sii` workflows):
the settings of the exposures are calculated, so changing `autoStretch.targetBackground` has no effect. Change these values of the existing step instead:
```yaml
  - highDynamicRange:
      skyTarget: 0.12           # brightness of the exposures, higher shows more of the faint outer parts
      darkObjectTarget: 0.25
      finalSky: 0.02            # raise for a brighter sky
      finalObject: 0.85         # raise for brighter objects
      finalGamma: 1.35          # lower for brighter mid-tones, raise for darker ones
```

**`targetStretch`** (the `osc-narrowband-ha-oiii` workflows): raise `targetBackground` for a brighter sky, lower `targetHighlight` if bright cores are blown out.

**`autoStretch` without `skyTarget`** (`starless` and own configurations): `targetBackground` is where the sky background lands
on a 0–1 scale. The typical range is 0.05 (dark) to 0.3 (bright), the default is 0.1. Following `sigmoid` steps change the brightness further.

Delete `astro-process/enhanced` before running `kimage-astro-process process` again.

### Performance Issues

**Problem: Processing too slow**

- Enable quick mode: `quick: true, quickCount: 3`
- Reduce `maxStars` to 50
- Calibration, background normalization, alignment and the star quality analysis process several frames at the same time.
  Check the line `Processing frames with N threads (...)` in the log: if it says `limited by memory` give the program
  more memory (see below) to use more cores. If the disk is slow, more threads do not help.

**Problem: `WARNING: Processing frames with N threads (limited by memory, M wanted)`**

Every frame in flight needs several copies of the image in memory (alignment needs the most, 24 copies counted: 17 measured plus headroom for the garbage collector, because the
star finding auto stretch boxes every pixel). The default heap of the JVM is a quarter of the physical memory. Raise it with
the environment variable `JAVA_OPTS` of the start script (`KIMAGE_ASTRO_PROCESS_OPTS` works too):
```sh
# Linux, macOS, Git Bash
JAVA_OPTS=-Xmx24g kimage-astro-process process
```
```powershell
# Windows PowerShell (stays set until the window is closed)
$env:JAVA_OPTS = "-Xmx24g"
kimage-astro-process process
```
Use `performance.threads: 1` to go back to one frame at a time if the machine runs out of memory anyway.
The enhancement of `stack.perFrame` (one enhancement per aligned frame) is not parallelised, only the calibrate, normalize and align stages before it.

**Problem: Stacking runs out of disk space in system temp**

Stacking writes memory-mapped temp files. For large frame counts, these can be tens of gigabytes. Redirect them to a drive with more space:
```yaml
stack:
  tempDir: "/data/tmp"          # Linux/macOS — drizzle also uses this path
  # tempDir: "D:/tmp"           # Windows
```

**Problem: Not enough disk space for the temporary files**

Limit their size. The image is then stacked in strips, and every frame is read again for every strip, which is slower:
```yaml
stack:
  maxDiskSpaceBytes: 4GB        # or 4000000000
```
Use the largest limit that fits. Small limits are extremely slow: `maxDiskSpaceBytes: 0` stacks row by row, so 50 frames with 3000 rows
are read 150,000 times. It still writes one small temporary file per row.

**Problem: Changed settings have no effect, or processing steps must be redone**

Delete the directory of the first stage to redo, then run `kimage-astro-process process` again:

| To redo everything from | Delete |
|---|---|
| Enhancement (most common) | `astro-process/enhanced` |
| Stacking | `astro-process/stacked` |
| Alignment | `astro-process/aligned` |

The software automatically skips steps where output files already exist, so deleting specific directories forces those steps to be redone with your new settings.

**What a later run repeats**

- **New or changed frames:** a frame is calibrated, normalized or aligned again if its file is missing or older than the file
  of the previous stage. So after adding frames only the new frames are processed, and then the stack is repeated. To calibrate
  one frame again, delete its file in `astro-process/calibrated`. A changed *input* file is not detected.
- **Reference frame:** if the reference changes, all frames are aligned again. With `align.reference: Best`, or if a new
  frame sorts before the first one, adding frames can change it. Set `align.referenceFile` to avoid this.
- **Master frames:** if a bias, dark, darkflat or flat master is newer than the calibrated frames, they are all processed again.
  With `sessions` only the frames of the sessions that use this master are processed again.
- **Background level:** the common level is kept in `astro-process/normalized/minBackground.yaml` and also used for frames that
  are added later. If you delete it, it is determined again and all frames are normalized again.
- **Stack settings:** if `stack.algorithm`, `weighting`, `matchFrames`, `kappa`, `iterations`, `precision` or `drizzle` change, the stack is
  repeated from the existing aligned frames. The settings and frames of the stack are stored in
  `astro-process/stacked/stack-settings.txt`. A stack of an older version without this file is reused,
  except if `matchFrames` is enabled.
- **Brightness of the frames:** with `stack.matchFrames` the measurement of a frame is stored in `astro-process/aligned/<frame>.match`.
  It is repeated only if the frame, the reference frame or a setting of `matchFrames` changed.
- **Interrupted runs:** start `kimage-astro-process process` again, it continues with the frames that are not finished.
- Changed `calibrate` and `normalizeBackground` settings are not detected: delete the directory of the stage.

## Checking Your Frames

### Quality Assessment & Tips

**Evaluate your images before processing:**
```sh
kimage-astro-process stars
```
The frames are listed sorted by descending score, with the rating `pass` or `REJECTED: <reason>`. Example:
```
 1. light001 : score 0.2761, FWHM 3.28 px, roundness 0.91, 5148 stars, SNR 454.0  pass
 2. light042 : score 0.1200, FWHM 6.50 px, roundness 0.80, 6012 stars, SNR 380.0  REJECTED: FWHM 6.50 > 1.80 x median FWHM 3.46
```
With `sessions` the frames of all sessions are ranked together. The name can be used for `align.referenceFile`, followed by the session:
```
 1. night1_light001  session night1 : score 0.2761, FWHM 3.28 px, roundness 0.91, 5148 stars, SNR 454.0  pass
```
The star quality is measured on the linear data (the green pixels if `format.debayer` is enabled).
- **FWHM**: median full width at half maximum of the 100 brightest isolated, unsaturated stars, in pixels (lower = sharper)
- **roundness**: median ratio of minor to major star axis (1.0 = round, lower = elongated by tracking errors or wind)
- **stars**: number of stars at least 5 sigma above the background (drops with clouds, haze or bright sky)
- **SNR**, **background**, **noise**: median star signal to noise ratio, background level and background noise
- **score**: roundness / FWHM (higher is better)

The best frame is logged after the list; `align.reference: Best` uses the same selection for the alignment reference.
Note that the score only measures sharpness and roundness: frames rejected because of clouds or haze (low SNR or star count) can still have a good score.

**Best Practices:**
- **Use Good Calibration Frames** - Quality bias, dark, and flat frames make a huge difference; never use flats without bias frames or `calibrate.blackLevel`
- **Quick Mode for Testing** - Set `quick: true` to process just 3 images while experimenting
- **Check the Max File** - The stacked `max` file in `astro-process/stacked/` reveals alignment problems - look for elongated or streaky stars
- **Default Settings Work Well** - The included enhancement pipeline handles most cases automatically
- **Inspect Progress** - Each processing step saves intermediate files you can examine

### Conditions Report

Every `kimage-astro-process process` run writes `astro-process/aligned/frame-conditions.tsv`, a table (tab separated, opens in any spreadsheet) with one
row for every input frame, also for the frames that are not stacked. With `quick: true` it only contains the processed frames.

| Column | Meaning |
|---|---|
| `session` | Name of the session, empty without `sessions` |
| `frame` | Name of the frame in all stages |
| `observationTime` | `DATE-OBS` of the original FITS file, empty for other formats |
| `background` | Sky brightness (0 to 1, the green or gray channel) of the calibrated frame, before `normalizeBackground` |
| `noise`, `fwhm`, `roundness`, `starCount`, `snr` | Star quality, see [Quality Assessment & Tips](#quality-assessment--tips) |
| `transparency` | Brightness of the stars relative to the reference frame, only with `stack.matchFrames`. `(estimated)` marks a frame with too few stars, which got the median of its session |
| `weight` | Weight in the stack, the mean is 1. Empty if the frame is not stacked, and with `stack.perFrame` |
| `status` | `reference`, `aligned`, `rejected` (by `align.reject`) or `failed` (could not be aligned) |
| `reason` | Why the frame is not stacked |

The columns from `background` to `snr` are empty if the configuration does not need the star quality: `align.reject.enabled: false`,
`stack.weighting: None` and no `align.reference: Best`.

The log shows a summary for each session, with the median transparency of the measured frames:
```
Session night1: 41 of 45 frames used, 3 rejected, 1 not aligned, median transparency 0.962, 71.8% of the total weight
Session night2: 38 of 38 frames used, 0 rejected, 0 not aligned, median transparency 0.683, 28.2% of the total weight
```

How to read it (sorted by `observationTime`):
- **`transparency` drops, `background` rises:** thin clouds or haze that are lit by the moon or the city.
- **`transparency` drops slowly, `background` rises slowly:** the target sinks into thicker air.
- **`background` rises, `transparency` stays the same:** moonlight or dawn. The noise rises, and `stack.weighting: Noise` lowers the weight.
- **`fwhm` rises:** the focus drifts or the seeing gets worse. **`roundness` drops:** wind or tracking errors.
- **A night with a small share of the weight** contributes little to the stack, but it does no harm if it is weighted.
- **The reference has a `transparency` far below most others** (values above 1): choose a clearer frame with `align.referenceFile`.

`background` and `noise` of frames with a different exposure time or gain cannot be compared directly.

## Commands

| Command | Purpose |
|---------|---------|
| `init [<workflow-name>] [--force] [--list]` | Create a tailored configuration file from a workflow (without a workflow name: list the workflows) |
| `process [--from-stacked [<name>]] [--gallery <dir>]` | Run the complete processing pipeline, or start from the stacked result (see below); copy the final images to a gallery directory (see [Gallery](#gallery)) |
| `config` | Show current configuration |
| `version` | Show the version of the program |
| `stars` | Analyze star quality and focus of all light frames (of all sessions) |
| `vignette [<flat directory>]` | Measure the vignette of the flat frames and print it as configuration for sessions without flats (see [Sessions without flats](#sessions-without-flats)) |
| `archive [--dry-run] [--yes] [--force] [--no-intermediates] [--no-originals]` | Free disk space of a finished target: delete intermediate frames and compress the original FITS frames |

All commands are run as `kimage-astro-process <command>`. Running `kimage-astro-process` without a
command is the same as `kimage-astro-process process`, so `process` can be left out for a plain run. Options need the command
name: `kimage-astro-process --from-stacked` does not work, use `kimage-astro-process process --from-stacked`.
If there is no `kimage-astro-process.yaml` in the current directory, all commands except `init`, `version` and `archive`
use the bundled `osc-broadband` workflow (without the detection of `init`).

### Starting from the stacked result

The stacked image is the best result to keep: calibrating, aligning and stacking take hours, while the enhance steps
(stretch, colours, HDR, ...) are what you experiment with.

```sh
kimage-astro-process process --from-stacked               # the only stacked result
kimage-astro-process process --from-stacked <name>        # name of the stacked image or of its .json file
```

`--from-stacked` skips calibrate, normalize, align and stack, reads the stacked image and runs the enhance, output and
annotate steps with the **current** `kimage-astro-process.yaml`. It needs neither the calibrated, normalized or aligned frames
(deleted by `archive`) nor the original frames, and it does not run the plate solver again.

Next to each stacked image the stack step writes `<stacked name>.json` with everything that the later steps need:
the frame count and input count, the tokens of the output names (first input, file name tokens such as `targetName`/`iso`,
`calibration`, the solved position and `wcs.*`), the plate solve of the reference frame, the size of the reference frame and the
auto crop rectangle (with the `minCoverage` it was computed with), and the names of the stacked and rejected frames.
Keep this file together with the stacked image.

- Finished enhance steps are read from `astro-process/enhanced`. After changing the `enhance` settings delete this directory
  first, otherwise the old results are used.
- A plain `kimage-astro-process process` always works from the original frames and recreates a missing `.json` of an existing stacked image
  (this is also how to create it for a stack made by an earlier version).
- If several stacked results exist, `--from-stacked` refuses until you name one.
- Changing `align`, `stack` or `calibrate` settings has no effect with `--from-stacked`: to reprocess everything (for example
  after updating the program), delete `astro-process/stacked` and `astro-process/enhanced` and run a plain `kimage-astro-process process`.
- Changing `stack.autoCrop.minCoverage` is not applied: the stored crop rectangle is used (a warning is logged).
- It does not work with `stack.perFrame`, which has no stacked result.

### Gallery

To browse the results of all sessions in one place, `kimage-astro-process process` can copy the final images into a central gallery directory.
It is configured once per user in `~/.kimage-astro-process/config.yaml` (not in the session's `kimage-astro-process.yaml`):

```yaml
gallery:
  directory: "E:/Astro/Gallery"   # empty (the default) disables the gallery
  extensions: [jpg, png]          # image types that are copied (default)
```

`--gallery <dir>` overrides `gallery.directory` for one run.

With `enhance.branches` every branch writes its own image, which fills the gallery with all variants.
Select the ones to keep by branch name (the `{branchName}` of the output), once for all sessions in the global
configuration and optionally per session:

```yaml
# ~/.kimage-astro-process/config.yaml
gallery:
  directory: "E:/Astro/Gallery"
  branches: [RGB, HOO]          # default for all sessions, empty or missing = all branches
```
```yaml
# kimage-astro-process.yaml of one session
output:
  galleryBranches: [SynLRGB_Full]   # replaces gallery.branches for this session (empty = use the global list)
```

- The names are compared exactly, ignoring case (`RGB` does not select `SynLRGB_Full`). For nested branches use the
  joined name that appears in the file name (`Parent_Child`), or the `outputName` of the branch if it has one.
- One list can serve several workflows: names that a session does not have are ignored.
- If none of the names exists in a session, all of its images are copied and a warning names the branches that were found.
  Sessions without `enhance.branches` are always copied.
- Only the images written by the current run are selected, so reruns after changing a branch list pick the new selection;
  the images of branches that were copied earlier stay in the gallery.
- An image that you delete from the gallery is not copied again, not even when the session is processed again
  (`kimage-astro-process process --from-stacked` after tuning a step). To get it back, delete its line in `.gallery-index.properties`.

- At the end of every `kimage-astro-process process` run (also when all stages were skipped because their outputs exist) the images in
  `annotate.annotatedOutputDirectory` are copied into the gallery directory, flat, without subdirectories.
  If the session has no annotated images (`annotate.enabled: false`), the images in `output.outputDirectory` are copied instead.
- The additional themes of `annotate.decorate.colorThemes` (`M42_RGB_Paper.jpg`) are not copied.
- Only files with one of the `extensions` are copied (no TIFF/FITS by default, and no `.wcs` files).
- A rerun overwrites the copies of the same session when the image changed.
- If another session already put a file with the same name into the gallery, the copy gets the name of the session directory
  as suffix (`M42_night2.jpg`). The gallery remembers the source of each file in `.gallery-index.properties`; do not delete it,
  otherwise the next run adds suffixed duplicates and the images that you deleted come back.
- A problem with the gallery (missing drive, no permission) only logs a warning, it never fails the processing.

### Log files

`kimage-astro-process process` writes everything it prints to the console also to a log file
`astro-process/logs/kimage-astro-process_yyyyMMdd-HHmmss.log`.
Every line in the file starts with a timestamp (`yyyy-MM-dd HH:mm:ss.SSS`).
Errors that abort processing are logged with their stack trace.
Each run creates a new file; old log files are never deleted automatically.

The stages that process many frames (calibrate lights, normalize background, align) work on several frames at the same
time (see [Performance Configuration](#performance-configuration)). To keep the log readable, all lines of one frame are
written together as one block that starts with a marker line `--- <frame file name> ---` and is written when the frame is
finished, so blocks of different frames never interleave. The order of the blocks is the order in which the frames finish,
not the file name order. The line `Processing frames with N threads (...)` at the start of each stage tells how many frames
run at the same time and why (`requested`, `limited by cores` or `limited by memory`).
With `performance.threads: 1` the frames are processed one after the other and the log has the old structure without
block markers. The normalize stage writes two blocks per frame (minimum background pass and normalization), because the
two passes run one after the other over all frames.

## `init` Command

`kimage-astro-process init` selects a workflow template, applies smart detection of your directory's files, and writes `kimage-astro-process.yaml`.

### `init` Flags

| Flag | Effect |
|---|---|
| *(no arguments)* | Same as `--list`: lists the workflow templates and the usage, and writes nothing |
| `<workflow-name>` | Generates a config based on the named template with smart detection applied (e.g. `kimage-astro-process init mono-rgb`) |
| `--list` | Lists all available workflow templates and their descriptions, then exits without writing any config |
| `--force` | Overwrites an existing `kimage-astro-process.yaml` (without this flag, `kimage-astro-process init <workflow-name>` refuses to overwrite) |

Examples:
```sh
kimage-astro-process init                        # list available workflows and usage (writes nothing)
kimage-astro-process init osc-broadband          # broadband template + smart detection
kimage-astro-process init osc-narrowband-ha-oiii # narrowband HOO template
kimage-astro-process init mono-rgb               # mono camera template
kimage-astro-process init --list                 # same as init without arguments
kimage-astro-process init osc-broadband --force  # regenerate config, overwriting any existing one
```

### What `init` Detects

`init` inspects your working directory before writing `kimage-astro-process.yaml`:

| What | How it's detected | Result in config |
|---|---|---|
| **Input file extension** | Counts image files by extension; picks the most common | `format.inputImageExtension` |
| **Light frame subdirectory** | Looks for a `light/` or `lights/` folder (any case) | `format.inputDirectory` |
| **Calibration directories** | Checks for `bias/biases/`, `dark/darks/`, `flat/flats/`, `darkflat/darkflats/dark_flat/` (case-insensitive) in the working directory and, if not found there, in its two parent directories | `calibrate.*Directory` |
| **Bayer pattern** | Reads `BAYERPAT` FITS header from the first light frame | `format.debayer.bayerPattern` |
| **Debayer on/off** | Disabled for TIFF/PNG/JPEG (already RGB); disabled for 3-channel FITS | `format.debayer.enabled` |
| **Target name** | Reads `OBJECT` FITS header from the first light frame | `annotate.decorate.title` |
| **File name tokens** | All light frames have ASIAIR names (`Light_M 42_180.0s_Bin1_533MC_gain100_20261217-002810_144deg_-10.0C_0001`, rotation optional) | `format.filenameTokens.enabled`, `names` |

The recognized directories are described in [Organizing Your Files](#organizing-your-files).

With other file names the tokens stay disabled and `output.outputName` becomes `{firstInput}_{date}_{stackedCount}x_{calibration}` (followed by `_{branchName}` if the workflow has branches).

**Dual-band filter hint.** `init` cannot read the filter from the files, so it also looks at the stars of the first light frame (debayered, not calibrated). With a dual-band (Ha/OIII) filter, blue and green record the same line, so the blue/green ratio is almost the same for every star while the red/green ratio still changes from star to star. Broadband stars change both. If the stars look like that and you chose a workflow that is not a narrowband one, `init` prints a hint to use `init osc-narrowband-ha-oiii --force` instead. It is only a hint, `init` never switches the workflow by itself, and it can be wrong (it needs at least 30 usable stars). Any problem reading the frame is ignored.

Calibration is never explicitly disabled — the pipeline skips any calibration stage whose directory does not exist. If `init` writes a non-default directory name (e.g. `darkDirectory: darks`), it found that directory on disk; otherwise it writes the default name and the stage is silently skipped when that directory is absent.

If the detection is wrong, just edit `kimage-astro-process.yaml` before running `kimage-astro-process process`. If `kimage-astro-process process` finds no light frames (wrong `format.inputImageExtension` or `format.inputDirectory`, or `init` run in the wrong directory) it stops with an error message and exit code 1.

### Custom Workflows

Workflow templates are plain YAML files stored in a per-user directory. Running `kimage-astro-process init --list` prints the path; the default locations are:

| OS | Path |
|---|---|
| Windows | `%APPDATA%\kimage-astro-process\workflows\` |
| Linux / macOS | `~/.config/kimage-astro-process/workflows/` |

Bundled templates are installed there on first use. After an upgrade, `init` updates the copies you have not edited and keeps the ones you changed (delete a file to get the current version).

To create your own workflow:
1. Copy a bundled template as a starting point (e.g. `cp osc-broadband.yaml my-workflow.yaml`)
2. Edit the YAML — any valid `kimage-astro-process.yaml` is a valid workflow file
3. Use it with `init`: `kimage-astro-process init my-workflow`

The required fields are `description:` (shown by `--list`) and `version:` (see [Configuration Version](#configuration-version)). Every setting that is missing gets the default value of the program (see the [reference](#complete-configuration-reference)), not the value of `osc-broadband`: for example there are no enhancement steps and no annotated images by default.

`init` enters the detected values by replacing text of the bundled templates (such as `inputImageExtension: fit` or `bayerPattern: RGGB`). Keep these lines if you want the detection to work with your workflow. A minimal custom workflow, to which the detection does not apply:

```yaml
description: "My custom workflow"
version: "5.0.0"
enhance:
  steps:
    - autoStretch:
        targetBackground: 0.2
    - sigmoid: { midpoint: 0.4, strength: 1.2 }
    - reduceNoise:
        thresholding: Soft
        thresholds: [0.01, 0.001]
```

### The Default Pipeline — `osc-broadband`

Running `kimage-astro-process init osc-broadband` writes this pipeline (plus calibrate/align/stack sections filled in by smart detection). The enhancement steps are annotated below — these are the sections you will most often customise. The listing is shortened: only the first output branch is shown.

```yaml
description: "OSC camera, broadband RGB targets (galaxies, nebulae)"
version: "5.0.0"

quick: false                    # Set to true for testing (processes quickCount frames only)
quickCount: 3

format:
  debayer:
    enabled: true               # Convert Bayer mosaic to RGB
    bayerPattern: RGGB          # Your sensor pattern: RGGB, GRBG, GBRG, BGGR
  inputImageExtension: fit      # Input format (fit, tif, jpg, png, …); gzip compressed files (*.fit.gz) are read like *.fit
  outputImageExtension: tif     # Intermediate format (tif recommended)
  filenameTokens:               # Extract metadata from structured filenames
    enabled: false              # Set true if filenames encode target/exposure/etc.
    separator: "_"
    names: [targetType, targetName, exposureTime, binLevel, camera, iso, dateTime, temperature, sequenceNumber]

stack:
  autoStretchPreview:
    enabled: true               # JPEG preview of the stacked image

enhance:
  steps:

  # Step 1 — Rotate: correct camera orientation before processing
  - rotate:
      angle: 0                  # degrees; 90/180/270 for cardinal flips

  # Step 2 — Crop: remove stacking-edge artefacts and vignetting borders
  - crop:
      x: 100                    # pixels from left
      y: 100                    # pixels from top
      width: -100               # negative = this many pixels from the right edge (here 100 on both sides)
      height: -100

  # Background — flatten vignetting and gradients (a low degree does not eat extended nebulae)
  - removeBackground:
      method: Polynomial
      degree: 2

  # Step 3 — White balance: make the median star neutral, before stretching
  - whitebalance:
      type: Stars               # Stars (neutral stars), Catalog (Gaia colors), Local (sample corners), Global (whole image) or Custom
      minStars: 20              # fewer usable stars: warning, image unchanged

  # Step 4 — Linear percentile stretch: lift the black point gently
  - linearPercentile:
      minPercentile: 0.0001     # very conservative — preserves faint detail
      maxPercentile: 0.9999
    addToHighDynamicRange: true # snapshot this result for HDR combination later

  # Step 5 — autoStretch: adaptive non-linear stretch (STF)
  - autoStretch:
      shadowClipping: 2.8       # black point = median − (2.8 × noise); raise for dark skies
      targetBackground: 0.005   # start under-exposed (calculated from darkObjectTarget below)
      perChannel: false         # false = the same curve for all channels (keeps the colour balance); true = one curve per channel
    addToHighDynamicRange: true

  # Steps 6–11 — Sigmoid ×6: lift the under-exposed first exposure step by step
  # midpoint 0.4 = upper limit (calculated from skyTarget below); strength 1.0 = neutral contrast
  - sigmoid: { midpoint: 0.4, strength: 1.0 }
    addToHighDynamicRange: true
  - sigmoid: { midpoint: 0.4, strength: 1.0 }
    addToHighDynamicRange: true
  - sigmoid: { midpoint: 0.4, strength: 1.0 }
    addToHighDynamicRange: true
  - sigmoid: { midpoint: 0.4, strength: 1.0 }
    addToHighDynamicRange: true
  - sigmoid: { midpoint: 0.4, strength: 1.0 }
    addToHighDynamicRange: true
  - sigmoid: { midpoint: 0.4, strength: 1.0 }
    addToHighDynamicRange: true

  # Step 12 — HDR combination: merge all addToHighDynamicRange snapshots
  # Recovers highlight/shadow detail lost during stretching
  - highDynamicRange:
      contrastWeight: 0.2       # how much to favour the high-contrast snapshot
      saturationWeight: 0.1     # how much to boost colour saturation
      exposureWeight: 1.0       # how much to favour the best-exposed snapshot
      skyTarget: 0.12           # calculate the sigmoid midpoint so that the sky ends up here
      darkObjectTarget: 0.25    # calculate the autoStretch so that the object in the first (darkest) exposure has this brightness
      finalSky: 0.02            # spread the result so that the sky ends up here (nearly black)
      finalObject: 0.85         # ... and the object here, using the full range
      finalGamma: 1.35          # darken the mid-tones (1.0 = linear spread, higher = more contrast)
      finalShoulder: 0.6        # roll the highlights off smoothly instead of clipping (0.0 = from the object level)

  # Saturation — averaging the exposures reduces the colour
  - saturation:
      factor: 1.3               # colour saturation (1.0 = unchanged)

  # Noise reduction: wavelet-based multi-scale denoise
  - reduceNoise:
      thresholding: Soft        # Soft preserves detail better than Hard
      thresholds: [0.01, 0.001] # one threshold per scale, from fine to coarse structures

  # Every branch writes its own output file with a different colour treatment
  branches:
    - name: "RGB"               # the colours unchanged
      steps:
        - remapChannels:
            red: { red: 1.0 }
            green: { green: 1.0 }
            blue: { blue: 1.0 }
    # ... more branches, delete the ones you do not need

annotate:
  enabled: true                 # Annotated copies with title, subtitle and a frame (markers and grid need platesolve)
  decorate:
    enabled: true
    title: "{targetName}"
    subtitle: "{integration}"

output:
  outputName: "{targetName}_{date}_{stackedCount}x{exposureTime}_{iso}_{calibration}_{branchName}"
  outputImageExtensions: [tif, jpg, png]
```

## `archive` Command

`kimage-astro-process archive` frees disk space for a finished target. Run it in the target's working directory (it reads `kimage-astro-process.yaml`
and fails with an error and a non-zero exit status if the file does not exist). It does two things, both by default:

1. **Deletes the regenerable intermediate frames** in the configured `calibrate.calibratedOutputDirectory`,
   `normalizeBackground.outputDirectory` and `align.alignedOutputDirectory`.
2. **Compresses the original FITS frames in place** (`*.fit`/`*.fits` become `*.fit.gz`/`*.fits.gz`) in the configured
   `format.inputDirectory` and the `calibrate` bias, dark, flat and darkflat directories. With
   [sessions](#sessions-configuration) also in these directories of every session.

```sh
kimage-astro-process archive --dry-run   # show what would be done, change nothing
kimage-astro-process archive             # show the plan, ask for confirmation, then archive
kimage-astro-process archive --yes       # no confirmation (for scripts)
```

| Flag | Effect |
|---|---|
| `--dry-run` | Lists what would be deleted and compressed and the bytes it would free ("would free"). Changes nothing and asks no confirmation. The numbers equal those of a real run |
| `--yes` | Skips the confirmation prompt |
| `--force` | Deletes the intermediates even if the final-result guard refuses |
| `--no-intermediates` | Does not delete the intermediate directories (only compress originals) |
| `--no-originals` | Does not compress the original frames (only delete intermediates) |

Without `--yes` the plan is shown and one line is read from standard input; only `y` or `yes` (any case) proceeds.
Any other answer, or no standard input, aborts without changes and with a non-zero exit status.

### What is deleted and what is kept

- **Deleted:** image frames and their preview files (and `*.transform` and `*.match` files) in the calibrated, normalized and aligned directories;
  empty directories are removed afterwards.
- **Kept:** stacked (with its `.json` metadata), enhanced, annotated and output results, the reference plate solve, calibration masters,
  `stars.yaml` (and any other non-image file, e.g. `frame-quality.tsv` and the [conditions report](#conditions-report)) in the aligned directory.
- **Compressed:** only FITS files directly inside the configured frame directories. TIFF, PNG, JPEG, camera raw files,
  files that are already `.gz` and files in subdirectories are left unchanged.

After archiving, `kimage-astro-process process --from-stacked` re-runs the enhance steps from the kept stacked result (see [Starting from the stacked result](#starting-from-the-stacked-result)); a plain `kimage-astro-process process` recalibrates, aligns and stacks again from the original frames.

Compressed frames are read directly by the pipeline like uncompressed ones (see `inputImageExtension` and gzip input support),
so no restore step is needed.

### Safety guarantees

- Each `.gz` is written under a temporary name (`*.gz.tmp`), re-read and compared byte for byte with the original,
  and only then renamed; the original is deleted last. A failed file keeps its original, is named in the report,
  and the other files are still processed. A stale `*.gz.tmp` from an interrupted run is overwritten.
- Only directories whose canonical path lies strictly inside the working directory are touched. Calibration directories in
  parent directories (shared with other targets), absolute paths outside, and symbolic links leaving the working directory
  are never modified. This also applies to a session outside the working directory. The report names these directories
  (`SKIPPED: ...`); this is not an error. Directories configured as `.` or `..` are never deleted.
- Original frames are never deleted without a verified compressed copy: if an output directory is the same as a directory with
  original light or calibration frames, contains one or is inside one, nothing is deleted from it and the report names it
  (`SKIPPED: ...`). Only the working directory itself may be the input directory and contain the output directories.
- Guard: intermediates are deleted only if the configured output directory contains a file and the configured stacked
  directory contains a file. Otherwise the message states what is missing and the intermediates are kept; the originals are
  still compressed. Use `--force` to bypass the guard.
- Missing directories are skipped. Running the command twice is harmless (the second run reports zero files).

### Report and exit status

One line per action with file count and bytes freed (compression: original minus compressed size), followed by a total.
The exit status is 0 on success (including nothing to do) and non-zero on a missing configuration file, a refused guard,
a declined confirmation, or any failed file.

## Several Nights of One Target
List the nights in `sessions` to stack them into one image. Every night is calibrated with its own calibration frames, then all
frames are aligned to one reference and stacked together:

```
M42/                              working directory: run process here
├── kimage-astro-process.yaml
├── dark/*.fit                    # Shared by the nights that have no own dark directory
├── 2026-12-01/
│   ├── *.fit                     # Light frames of the first night
│   └── flat/*.fit                # Flat frames of the first night
└── 2026-12-05/
    ├── *.fit                     # Light frames of the second night
    └── flat/*.fit                # Flat frames of the second night
```

```yaml
sessions:
  - name: "night1"
    directory: "2026-12-01"
  - name: "night2"
    directory: "2026-12-05"

align:
  referenceFile: "night1_Light_0001"   # Recommended: keeps the framing when you add a night
```
`kimage-astro-process stars` lists the frames of all nights before a long run, and `quick: true` tests the configuration with a few frames of every night.

After the run, the log shows how much every night contributed, see [Conditions Report](#conditions-report).

See [Sessions Configuration](#sessions-configuration) for all settings.

### Different exposure times

Put frames of different exposure times into separate directories and list each as its own session, also if they are from the
same night. Every session then uses darks of its own exposure time, and [frame rejection](#frame-rejection) compares the star
count and SNR of the short exposures with each other. In one common session they would be rejected for having fewer stars than the
long exposures. A session needs at least 3 frames for this, smaller sessions are compared with all frames.

```yaml
sessions:
  - name: "long"
    directory: "180s"
  - name: "short"
    directory: "60s"

align:
  referenceFile: "long_Light_0001"     # The stack gets the brightness of this frame

stack:
  algorithm: SigmaClipAverage
  weighting: Noise              # Short exposures count less
  matchFrames: { scale: true }  # Scale the short exposures to the brightness of the reference
```
Do not stack different exposure times without `matchFrames.scale`: their stars and nebulae have a different brightness. See
[Stacking Configuration](#stacking-configuration).

### Recommended settings for long runs

The default algorithm is the median. It cannot use weights, so for more than about 20 frames an average with outlier rejection is
better, but only together with `matchFrames.scale`: without matching, the rejection takes the clear frames of a cloudy night or the
long exposures for outliers. In a test with real nights this caused noisy star edges and colored speckles.

```yaml
sessions:
  - name: "night1"
    directory: "2026-12-01"
  - name: "night2"
    directory: "2026-12-05"

align:
  referenceFile: "night1_Light_0001"      # A clear frame with a weak gradient, see the `kimage-astro-process stars` command

stack:
  algorithm: WinsorizedSigmaClipAverage
  weighting: Noise
  matchFrames: { scale: true, gradient: true }
  tempDir: "D:/tmp"                       # A fast drive with enough space
  maxDiskSpaceBytes: 8000000000           # 8 GB: the image is stacked in strips
  autoCrop:
    enabled: true                         # Removes the borders that not all nights cover
```

- **Pinned reference:** run `kimage-astro-process stars` first and set a good frame as `referenceFile`. With `reference: Best` a new night can change the
  reference, and then all frames are aligned again.
- **Test first:** a run with `quick: true` shows in `alignment-report.tsv` if every night can be aligned.
- **Temporary space:** 500 color frames of 24 megapixels need about 144 GB, 500 frames of 9 megapixels about 54 GB. With
  `maxDiskSpaceBytes` the frames are read several times instead. On a hard disk choose a limit that fits into the free memory:
  larger temporary files can take many times longer.
- **Space for the frames:** a frame of 9 megapixels needs about 160 MB for its calibrated, normalized and aligned image. Use
  [`archive`](#archive-command) when the target is finished.
- **Different focal length:** a reducer that sits a few millimetres differently changes the pixel scale. If all frames of a night fail with
  `no transformation found`, set `align.maxScaleDeviation: 0.03` (2 % difference in a test with real nights). All frames are then aligned again.
- **Limits of the matching**, measured with real nights:
  - The stack takes over the brightness and the gradient of the reference. `matchFrames.gradient` removes what differs from the
    reference, so with a reference that has a strong gradient the stack can have a stronger (but simple) gradient than without it.
    Choose a reference with a weak gradient, or remove the gradient in the `enhance` steps.
  - Only a plane is corrected. Different vignetting (nights with and without flats) and curved glow remain.
  - Nebulas and galaxies do not match exactly, because stars in clouds and in bad seeing lose light outside of the measured circle.
    Nebulas differed from the reference by 0.3 to 6 % (most with many clouded frames), the small galaxy M104 by 6 to 12 %.
  - Compared with the same average without matching and weights, some values were up to 1 % worse: the roundness of the stars (2 of 6 sets),
    the star size and the signal to noise ratio of the target (M104). The signal to noise ratio of the stars was 4 to 102 % better.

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

## Pipeline Variants

The enhancement stage supports several advanced branching patterns that go beyond the single linear pipeline.

### Variant Processing — Compare Enhancement Settings

Run multiple enhancement configurations on the same stack and produce a separate output for each.

![Six branches of the osc-broadband workflow](docs/images/readme_variants.jpg)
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

### Nested Branches — Shared Colour Mapping with Multiple Stretches

A branch can contain its own `branches` list, letting you share a common processing step across related variants without repeating YAML. Output files are written only at the leaf branches; intermediate parent branches produce no output.

```yaml
enhance:
  branches:
    - name: "HOO"
      steps:
        - remapChannels:          # colour mapping runs once for all children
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

#### `outputName` — Override the `{branchName}` Token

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
3. No `outputName` anywhere → join all ancestor and leaf names with `_` (default behaviour).

`outputName` on a non-leaf branch has no direct effect on output (non-leaves never write output), but it sets the prefix for all descendant leaves that do not override it.

---

### Per-Frame Mode — Timelapse / Animation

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

### Star/Background Separation — `extractStars`

Separate stars from background nebulosity, process each independently, then recombine with soft masking.

A stretch that is strong enough for a faint nebula also makes the stars bright and large. Separated, the nebula gets the strong stretch and the stars a gentle one:

![Without separation, starless image, star image and the recombined image](docs/images/readme_star_separation.jpg)
*Eagle Nebula (M16), 149 x 60 s broadband, version 5.5.0, stars separated with StarNet++ (`starImageAlgorithm: StarNet`).
1: stars and nebula stretched together. 2: starless image (`backgroundBranch`) with the same stretch settings. 3: star image (`starsBranch`) with a gentle stretch.
4: 2 and 3 recombined: the stars are smaller and the structure of the nebula is visible. Configuration: [tools/readme/starless.yaml](tools/readme/starless.yaml).*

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
| `FwhmEllipse` | Yes | FWHM-based ellipses per star (default; original behaviour). Params: `factor`, `starThreshold`, `channel` |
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
            - saturation: { factor: 0.3 } # dual-band star colours carry little information, desaturate them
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

### Star Removal — `removeStars`

Remove stars entirely to produce a starless image, useful for processing nebulosity independently or creating starless outputs.

![Original, result of removeStars and result of StarNet++](docs/images/readme_star_removal.jpg)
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
| `Erosion` | BFS inward from boundary, averaging known neighbours each layer (default) | Good | Fast |
| `Polynomial` | Fit a 2-D plane through the annulus boundary samples | Very good | Fast |
| `RBF` | Thin-plate spline through boundary samples | Very good | Moderate |
| `Telea` | Fast-marching fill with distance-weighted gradient propagation | Excellent | Moderate |

**Recommendation:** `Erosion` for a fast general-purpose fill; `Polynomial` for stars on smooth sky backgrounds; `Telea` for best quality over structured backgrounds (nebulosity, gradients).

---

### Per-Channel / LRGB Processing — `decompose`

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

### Luminance from Another Stack — `combineLuminance`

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

### Masked/Regional Processing — `maskedProcess`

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

### Mono Camera — Combine the Filters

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

### Named Sources — Combine Existing Stacks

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

For several nights of the same target use [`sessions`](#several-nights-of-one-target) instead: it calibrates, aligns and stacks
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
[Different exposure times](#different-exposure-times).

**Several Nights**

List the nights as `sessions`, then all frames are aligned to one reference, and [frame weighting](#stacking-configuration) and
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

---

## Advanced Features

For power users, the software also supports:
- **Custom Enhancement Steps** - Build your own processing pipeline
- **Pipeline Variants** - Branches, per-frame, star/background separation, per-channel
- **Several Nights** - Stack the frames of several nights, each with its own calibration frames
- **Named Sources** - Combine finished stacks: narrowband synthesis, HDR exposure blending
- **Annotation System** - Add titles, markers, and graphics to final images
- **Token-Based Naming** - Extract metadata from filenames for organized outputs
- **HDR Processing** - Combine multiple enhancement steps for maximum detail
- **Background Removal** - Remove gradients and light pollution
- **Plate Solving** - Automatically determine sky coordinates using ASTAP and mark NGC objects
- **Stacking Algorithms** - Choose from Median, SigmaClip, Winsorize, SmartMax, and more
- **Drizzle Stacking** - Recover resolution beyond the native pixel scale from dithered frames

<details>
<summary><b>Complete configuration reference</b>: all settings, mosaics, plate solving, annotation and every enhancement step (click to open)</summary>

## Complete Configuration Reference

The examples show typical values, which are not always the defaults: the default is given in the comment or text if it differs.
Run `kimage-astro-process config` to print all settings that are in effect, including the defaults.

### Top-Level Configuration
```yaml
version: "5.0.0"            # Version of kimage-astro-process this file was written for (see below)
quick: false                 # Enable quick mode (process limited images)
quickCount: 3               # Number of images to process in quick mode (of every session)
sessions: null               # Several nights with their own calibration frames (see Sessions Configuration)
mosaic:                      # Several panels stitched into one image, off by default (see Mosaic Configuration)
  enabled: false
performance:
  threads: 0                # Frames processed at the same time (0 = automatic)
```

#### Configuration Version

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

### Performance Configuration
```yaml
performance:
  threads: 0                # 0 = automatic, 1 = one frame at a time, n = n frames at the same time
```

`threads` is the number of frames processed at the same time in the stages calibrate lights, normalize background (both
passes), align and in the star quality analysis (used by `stars`, frame rejection, frame weighting and `align.reference: Best`).
The master frames, the stacking and the enhancement steps are not affected. The results are identical for every number of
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

### Target Configuration
```yaml
target:
  name: "M42"                   # Object name (used to look up RA/DEC from NGC catalog)
  ra: 83.82                     # Right ascension in degrees (optional, overrides name lookup)
  dec: -5.39                    # Declination in degrees (optional, overrides name lookup)
  angle: 0.0                    # Image rotation angle in degrees (optional)
  fov: 1.5                      # Field of view in degrees (optional)
```

### Platesolve Configuration
```yaml
platesolve:
  enabled: false                # Whether to run plate solving on the reference image
  platesolveType: "Astap"       # Solver type: Astap, Internal, Custom
  executable: "astap_cli"       # Path of the ASTAP program (default: astap_cli on the PATH)
```

#### Solver Types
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

### Format Configuration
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

### Sessions Configuration
Several nights of the same target, each with its own calibration frames. Without `sessions` the frames in the working directory
are one session.
```yaml
sessions:                       # null = no sessions (default)
  - name: "night1"              # Unique name, used as prefix of the file names of its frames
    directory: "2026-12-01"     # Relative to the working directory, or absolute
  - name: "night2"
    directory: "D:/Astro/2026-12-05"
    calibrate:                  # Optional: calibration settings of this session only,
                                # values that are not set come from the top level calibrate section
      flatDirectory: "none"     # Also: biasDirectory, darkDirectory, darkflatDirectory,
                                # darkskip, darkScalingFactor, blackLevel
      vignette:                 # Replaces the whole top level vignette section
        enabled: true
        quadratic: -0.2523
        quartic: 0.0708
```

- **Directories:** `format.inputDirectory` and the calibration directories are searched inside the directory of the session. With
  `calibrate.searchParentDirectories: true` (the default) calibration frames that several nights share can be in a parent
  directory; the nearest directory wins. The `astro-process` directory is still created in the working directory, but as without
  sessions the master frames are stored next to the calibration frames.
- **Vignette instead of flats:** a flat is always preferred to `vignette`, also a flat found in a parent directory. In this case set
  `flatDirectory` of the session to a name that does not exist, for example `"none"`.
- **Frame names:** every file of a frame in `astro-process` is named `<session>_<original name>`, so nights may contain equal file
  names. `align.referenceFile` accepts this name, or the original name if only one session has a frame with this name (otherwise the
  run stops before anything is calibrated and lists the candidates). `{firstInput}`, the file name tokens and the name of the stacked image use
  the original name of the first frame of the first session. `{calibration}` lists everything that is used by any session.
  `{integration}`, `{totalExposure}` and `{dateRange}` cover the frames of all sessions, see [Tokens in annotation texts](#tokens-in-annotation-texts).
- **Adding a night:** add it at the end of the list and set `align.referenceFile`. Then only the new frames are calibrated and
  aligned, and the stack is repeated. A new master frame affects only the frames of the sessions that use it.
- **Adding `sessions` to a target that was already processed** renames its frames, so they are processed again. The old files without
  prefix in `astro-process/calibrated`, `normalized` and `aligned` are not used anymore and can be deleted.
- **Errors:** the run stops before anything is calibrated if a directory is missing or has no light frames, or if a name is used
  twice or contains characters that are not allowed in file names.
- **Commands:** `kimage-astro-process stars` lists the frames of all sessions with their session, `quick` processes `quickCount` frames of every session,
  and [`archive`](#archive-command) compresses the light and calibration frames of all sessions inside the working directory.
- **Rejected frames:** star count and SNR are compared with the median of the night, FWHM and roundness with the median of all
  nights, see [Frame Rejection](#frame-rejection).
- The nights can be rotated against each other (camera, meridian flip), but must have nearly the same pixel scale: more than 1 % difference needs a larger `align.maxScaleDeviation`.

### Mosaic Configuration
Several panels of a larger field are calibrated, aligned and stacked on their own, then placed on the sky and stitched into one
image, which then goes through `enhance`, `annotate` and `output`. Mosaics are off by default.

See [Known limitations of mosaics](#known-limitations-of-mosaics) before you rely on the result.

**Prerequisites:** one subdirectory per panel with its light frames, a working plate solver
([ASTAP](https://www.hnsky.org/astap.htm) with a star database, `platesolve.enabled: true`, see the `platesolve` section), and the same
telescope, camera and orientation for all panels. At least 3 frames per panel are recommended, and overlapping edges of about 10 % or more.
```yaml
mosaic:
  enabled: false                # true = every panel is stacked on its own and the panels are stitched
  panels: null                  # null = every subdirectory of format.inputDirectory with light frames (sorted by name);
                                # otherwise a list of panels with name and directory, like sessions
  onUnsolvedPanel: Skip         # Skip = warn and stitch the other panels, Abort = stop with an error naming the panel
  normalizeScale: true          # Match the brightness scale (gain) of the panels in the overlaps
  matchBackground: Plane        # None, Offset (constant) or Plane (tilted plane) per panel, fitted in the overlaps
  outputScale: 1.0              # Pixel scale of the stitched image relative to the panels, above 0 and at most 1
  resampling: Lanczos3          # Bilinear, Bicubic or Lanczos3 (sharpest) when the panels are placed on the canvas
```

Put the frames of every panel into its own subdirectory, the calibration frames are found in the panel directory or its parents:

```
M8/                               working directory: run process here
├── kimage-astro-process.yaml
├── dark/*.fit                    # Shared by all panels
├── panel1/*.fit
├── panel2/*.fit
└── panel3/*.fit
```

```yaml
mosaic:
  enabled: true
```

Explicit panels control the names and the order, they have the same shape as a [session](#sessions-configuration), and a half-size
result is useful for a large field:

```yaml
mosaic:
  enabled: true
  panels:
    - name: "west"
      directory: "2026-12-01"
    - name: "east"
      directory: "2026-12-05"
  outputScale: 0.5
  matchBackground: Offset
```

- **Workflow:** every panel is calibrated, aligned and stacked into `astro-process/panels/<name>/{calibrated,aligned,stacked}`
  (FITS). Each panel is placed on the sky with the plate solver (`platesolve.enabled: true`), the RA/DEC of the first light frame of the
  panel is used as search hint. There is no usable fallback without a plate solve: the stacked panel files do not contain a WCS, and a
  panel that was never solved cannot be placed. The panels are reprojected on one north-up canvas,
  their overlaps are matched in scale and background, and blended with weights that fall toward the panel edges.
  The result is `mosaic_stacked_<N>.fits` in `stack.stackedOutputDirectory`, with a TAN WCS so that `annotate` lines up.
- **Panels that cannot be placed:** `onUnsolvedPanel: Skip` stitches the others, and `Abort` stops without a stitched image. If no
  panel can be placed, the run fails.
- **Frames per panel:** a panel often has only 3 frames. Then rejection has too little data: prefer `stack.algorithm: Median` or `Average`
  over sigma clipping.
- **Matching:** `normalizeScale` and `matchBackground` are fitted globally on the overlaps (stars are ignored) with one anchor panel
  near the canvas centre kept fixed. Panels without overlap are not corrected. Use `None` and `false` if the panels are already
  matched.
- **Large mosaics:** the stitch runs in bands of rows and loads the panels of one band at a time. `outputScale` selects the pixel scale of the
  canvas directly. The stitched image needs 12 bytes per pixel for every copy of the image that the enhance steps hold (the working image and one per
  `addToHighDynamicRange` exposure, with 8 exposures about 120 bytes per pixel). A canvas that does not fit fails at the start with its size and the
  remedy: lower `mosaic.outputScale` or raise `-Xmx`. The `highDynamicRange` step combines the exposures in a temporary file
  (`-Djava.io.tmpdir`) if they would take more than a quarter of the memory. A rotated grid of panels needs a
  larger canvas than the number of panels suggests (40 panels of 3008 x 3008 pixels: 20588 x 24604 at `outputScale: 1.0`).
  The stretch steps estimate their statistics from at most 16 million sampled pixels, so that a huge image does not need a copy of all values.
- **Vignette without flats:** the panels of a mosaic often have no flats, see
  [Vignette without flats from the lights](#vignette-without-flats-from-the-lights): the correction is measured on all panels together.
- **Report:** `mosaic-report.tsv` next to the stitched image lists for every panel the placement source and confidence, offset on
  the canvas, pixel scale, overlap residual after matching, and the reason of skipped panels.
- **Reruns:** an unchanged rerun does not process any panel (no calibration check, no plate solve) and does not stitch again. The panel
  stores a fingerprint of its settings up to the stack and of its light and calibration files in `panel-settings.txt`; a new frame
  restacks only its panel and then stitches again. Changing a `mosaic`, `enhance`, `annotate` or `output` setting stitches or enhances
  again without restacking the panels. Delete `panel-settings.txt` of a panel to process it again.
- **Placement is kept:** the plate solution of a panel is stored with its stacked image. A panel that is processed again without a solve
  (`platesolve.enabled: false`, or a failed solve) keeps the placement of the same frames.
- **Uncovered areas are black:** the pixels outside the panels and the holes of panels that could not be placed are exactly black in the
  enhanced result and in the output, whatever the `enhance` steps do. The stitch saves a coverage mask next to the stitched image
  (`mosaic_coverage_<N>.fits`, 1 = covered, 0 = uncovered; the name does not start with `mosaic_stacked_`, so it is not taken for a
  stitched image). Before the first `enhance` step the uncovered area is filled with smooth sky, so that filters, star detection and the
  stretches see no hard edge; after the last step it is set back to black. The steps `linearPercentile`, `autoStretch`, `targetStretch`,
  `removeBackground`, the measuring white balance types and `highDynamicRange` measure only the covered area, and the geometry steps
  (`crop`, `rotate`, `scale`) transform the mask together with the image. A band of 2 pixels along the edge of the covered area is
  also set to black, to hide the seam of the outermost pixels.
- **Older stitched images:** a stitched image without a mask file (stitched before version 5.8.0) is still enhanced correctly: pixels that
  are exactly 0 in all channels are taken as uncovered, and no new stitch is needed. Only `mosaic_stacked_<N>` files get this fallback,
  other files given to `kimage-astro-process process --from-stacked` are treated as before. The log says where the mask came from
  ("The coverage mask was loaded from ..." or "... was derived from black pixels ..."). The enhanced results in `astro-process/enhanced`
  do not notice a change of the mask source: delete that directory to enhance an old mosaic again.
- **Restrictions:** `mosaic` cannot be combined with `sessions` or `stack.perFrame`. A panel is one directory, several nights of a panel are not supported yet.
- **Output name:** the output files are named after the first frame of the first panel and the total number of frames (`..._98x_...`), set
  `output.outputName` to name the mosaic.

#### Commands with mosaics

| Command | With `mosaic.enabled: true` |
|---------|-----------------------------|
| `kimage-astro-process process` | Works. A rerun skips unchanged panels, see **Reruns**. |
| `kimage-astro-process process --from-stacked` | Works on the stitched image `mosaic_stacked_<N>` and runs only `enhance`, `annotate` and `output`. |
| `kimage-astro-process process` with `quick: true` | Every panel uses its first `quickCount` frames, all panels are still stacked and stitched. |
| `vignette` | Works as before: it measures the flats. The frames of the panels are measured with `calibrate.vignette.fromLights`. |
| `kimage-astro-process stars` | **Not supported:** it looks for frames in `format.inputDirectory` itself, finds none and prints an empty list. |
| `kimage-astro-process archive` | **Not supported:** it does not look into the panel directories and frees nothing. Archive the panels by hand. |

#### Known limitations of mosaics

- **Bad panels are stitched like the others:** a panel with trailed stars or clouds is neither rejected nor weighted down. Look at the
  previews `astro-process/panels/<name>/stacked/*_preview.jpg` and list only the good panels in `mosaic.panels`.
- **Gradients between the panels** (different night time, light pollution, no flats) are only matched with a constant or a plane in
  the overlaps (`matchBackground`). The result can still show broad bands. Flats, or `calibrate.vignette.fromLights` for a camera with
  a real vignette, reduce this; on an ASI533MC it measured only 1 % corner darkening.
- **Memory:** huge canvases need a lower `outputScale` (see **Large mosaics**).

#### Troubleshooting mosaics

- **A panel is skipped ("cannot be placed on the sky"):** look at `mosaic-report.tsv`, then at the panel directory. If all frames of the
  panel failed to align (`astro-process/panels/<name>/aligned/failed.txt`), only the reference frame is stacked, which is often too
  noisy or trailed to be plate solved. Frames taken in twilight, through clouds or with trailed stars are the usual reason. Add frames,
  remove the panel, or loosen the `align` settings. Delete `panel-settings.txt` of the panel to process it again.
- **No panel can be placed:** check that `platesolve.enabled` is `true` and that ASTAP finds its star database (run `astap_cli` on a
  frame). With `platesolve.enabled: false` only an earlier solve of the same frames is used.
- **"The mosaic canvas ... needs about ... MB":** lower `mosaic.outputScale` (0.5 halves the width and height, so a quarter of the pixels), or reduce the
  number of `addToHighDynamicRange` exposures, or raise `-Xmx` (`JAVA_OPTS`).
- **The rerun processes a panel again:** a changed setting up to the stack, a new or changed frame, or a new program version changes
  its fingerprint. The log says which panels are skipped.

#### Example and run times

A real test: 40 panels (6 x 7 grid minus two) of 3 x 120 s frames, a 3008 x 3008 colour camera at 368 mm (2.1 arcsec per pixel, 1.75 degrees per panel),
no calibration frames. The first run (calibrate, align, platesolve, stack) took about 3 to 4 hours, mostly alignment and plate solving
of 40 panels. 36 panels could be placed. The stitch at `outputScale: 0.5` (10294 x 12302 pixels) took about 20 minutes; the enhance steps for a
workflow with 8 HDR exposures at `outputScale: 0.35` (about 7200 x 8600 pixels) another 15 to 20 minutes. A rerun without changes skips all panels in seconds.

### Calibration Configuration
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

#### Flats without bias frames

Cameras add a constant offset to every pixel. It is not light and therefore not darkened by the optics. If it is not
subtracted, dividing by a flat (or by `vignette`) makes the corners too bright, and usually coloured (for example purple).
A warning is printed in this case. Add bias frames, or set `calibrate.blackLevel` to the median of a bias frame taken with the
same camera, gain and offset, for example `0.0427` for an ASI533MC at gain 100 and offset 70. The `vignette` command prints
the value if it finds bias frames. (In a program that shows 16 bit values, divide the median by 65535.)

#### Sessions without flats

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

#### Vignette without flats from the lights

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

### Background Correction Configuration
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

### Alignment Configuration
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
With `sessions` the star count and SNR limits apply to each session, see [Frame Rejection](#frame-rejection).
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
The sky, star quality and weight of every frame are in `frame-conditions.tsv`, see [Conditions Report](#conditions-report).
The alignment settings and algorithm version are remembered in `astro-process/aligned/alignment-settings.txt`;
if they change (or after a program update changes the alignment algorithm) all frames are aligned again.

### Stacking Configuration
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
[sessions](#different-exposure-times), otherwise the short exposures may be rejected.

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

### Enhancement Configuration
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
        SP: 0.1                 # Symmetry point — histogram value centred on the stretch (0.0-1.0)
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
        psfSigma: 1.5            # PSF sigma for Gaussian kernel (0.5-5.0)
        iterations: 20           # Number of iterations (5-100)
        noiseLevel: 0.01         # Noise level (only for Wiener)
    # Cosmetic Correction Step (hot and cold pixels)
    - cosmeticCorrection:
        mode: Both               # Hot, Cold, Both
        sigmaThreshold: 5.0      # Outlier limit in standard deviations
        checkRadius: 2           # Currently has no effect
        fixRadius: 1             # Radius of the neighbourhood whose average a pixel is compared with and replaced by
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

### Annotation Configuration

The workflow templates annotate every image with the title (`{targetName}`), the exposure (`{integration}`, for example `68x180s = 3h24m`) and a frame.
The object markers, the RA/Dec grid and the scale bar need a plate solution: for image sets with small targets or several
identifiable objects (galaxy fields, clusters) uncomment the `platesolve` section and the `coordinates` and `platesolveMarkers`
blocks of the `annotate` section in the generated configuration (needs ASTAP). For a single large target the plain annotation is enough.

<img src="docs/images/readme_annotated.jpg" width="600" alt="Annotated image of Markarian's Chain with coordinate grid, object markers, scale bar and object close-ups">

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

### Deep Sky Object Catalog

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

### Annotation Colors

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
- The **first** theme is the normal annotated image: it has the normal file name (`M42_RGB.jpg`), uses `colors` and is copied to the [Gallery](#gallery).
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

### Coordinate Grid, Ticks, Labels and Scale Bar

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

#### Tokens in annotation texts

`title`, `subtitle`, `text` and the `draw` texts accept all tokens of `output.outputName`, see [Output Configuration](#output-configuration).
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

### Output Configuration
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

### Available Enhancement Step Types

After every step the log shows the background level (median) and the highlights (99.9th percentile), both between 0 and 1.

#### `targetStretch` — Stretch to a Target Background and Highlight Level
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

The enhancement pipeline supports these step types (use exactly one per step):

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
  Star colours: 262 stars, median R/G 1.039, B/G 0.511 -> gains red 1.000, green 1.039, blue 2.036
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
  Catalog colours: 85 matched stars (rejected: 12 outside the magnitude range, 3 without color, 9 with a neighbour, 4 color outliers), spread R/G 0.052, B/G 0.071 -> gains red 1.000, green 1.021, blue 1.634
  ```

- **`removeGreenNoise`** - Remove the green cast and green noise of color cameras (SCNR, average neutral): green above the average of red and blue is reduced to that average. Parameter: `amount` (0.0–1.0, default 1.0). Apply after white balance, usually after stretching. Requires a color image. It also affects really green-dominated pixels, such as the OIII signal of some narrowband palettes.
- **`saturation`** - Change the color saturation while keeping luminance and hue. Parameter: `factor` (0.0 = gray, 1.0 = unchanged, default 1.0; try 1.2–1.8). Colors that would clip are only saturated up to the limit. Apply after stretching. Requires a color image.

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
    - `2` for nebulae that fill most of the frame; a higher degree subtracts parts of the nebula and creates false colours.
    - `4` for a compact target with a lot of empty sky, if degree 2 leaves a dark ring or bright corners (vignetting without matching flats).
      Check the corners of the result: if one of them gets a strong colour or brightness, go back to `2`.
    - `6` with `sampleGrid: 24` and `kappa: 1.5` for a compact target (a galaxy, a planetary nebula, a globular cluster) with coloured glows in the corners or along the edges that degree 2 and 4 leave. The denser grid and the stricter `kappa` keep stars and the target out of the fit, so the high degree follows the colour gradients and not the object. Check that faint outer parts of the target are still there.


  ![before](docs/images/enhance_removebackground_before.png) → ![after](docs/images/enhance_removebackground_after.png)

- **`autoStretch`** - Automatic STF (Screen Transfer Function) stretch; estimates background and noise from the image, then applies a Midtone Transfer Function to bring the background to a target brightness

  ![before](docs/images/enhance_linear_baseline.png) → ![after](docs/images/enhance_autostretch_after.png)

- **`linearPercentile`** - Linear histogram stretching

  ![before](docs/images/enhance_linear_baseline.png) → ![after](docs/images/enhance_linearpercentile_after.png)

- **`arcsinh`** - Hyperbolic arcsine stretch; maps [0,1]→[0,1] via `asinh(β·x)/asinh(β)`, lifts faint nebulosity. Every channel is stretched on its own, so bright colours become less saturated

  ![before](docs/images/enhance_linear_baseline.png) → ![after](docs/images/enhance_arcsinh_after.png)

- **`generalizedHyperbolicStretch`** - Parametric stretch around the symmetry point `SP`. The formula differs from the Generalized Hyperbolic Stretch of Siril and PixInsight, so their parameter values cannot be used here. Uses `SP + asinh(D·sinh(b·(x−SP)))/b` internally, with linear extrapolation outside `[LP, HP]` to protect shadows and highlights. When `b=0`, degenerates to a linear stretch with gain `D`.

  ![before](docs/images/enhance_linear_baseline.png) → ![after](docs/images/enhance_generalizedhyperbolicstretch_after.png)

- **`sigmoid`** - S-curve contrast enhancement

  ![before](docs/images/enhance_stretched_baseline.png) → ![after](docs/images/enhance_sigmoid_after.png)

- **`highlightProtection`** (optional modifier, combinable with any stretch step) — after the stretch is applied, pixels whose luminance exceeds `threshold` are linearly blended back toward the original: fully stretched at `threshold`, fully original at luminance 1.0. Prevents star-core blowout ("star whitening"). Parameter: `threshold` (0.0–1.0, default 0.5).
- **`blur`** - Apply Gaussian blur
- **`sharpen`** - Apply sharpening filter
- **`unsharpMask`** - Apply unsharp mask filter
- **`reduceNoise`** - Multi-scale median-wavelet noise reduction

  ![before](docs/images/enhance_stretched_baseline.png) → ![after](docs/images/enhance_reducenoise_after.png)

- **`tgvDenoise`** - TGV2 (Total Generalized Variation, order 2) denoising via the Chambolle-Pock primal-dual algorithm. Edge-preserving variational method that avoids the "plastic" look of wavelet approaches. Parameters: `lambda` (data fidelity; higher = less smoothing, default 100.0), `alpha0` (curvature weight; higher = smoother ramps, less staircase, default 1.0), `alpha1` (gradient weight; higher = flatter regions, softer edges, default 2.0), `iterations` (Chambolle-Pock iterations, default 100).

  ![before](docs/images/enhance_stretched_baseline.png) → ![after](docs/images/enhance_tgvdenoise_after.png)

- **`deconvolve`** - Richardson-Lucy or Wiener deconvolution to restore resolution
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

  ![before](docs/images/enhance_stretched_baseline.png) → ![after](docs/images/enhance_highdynamicrange_after.png)

- **`extractStars`** - Separate stars and background via inpainting, process independently, recombine. Parameters: `factor` (star radius multiplier × FWHM, default 2.0), `softMaskBlurRadius` (feather radius, default 5), `inpaint` (background fill: `None` | `Annulus` | `Erosion` | `Polynomial` | `RBF` | `Telea`, default `Erosion`), `starImageAlgorithm` (star image creation: `Copy` | `Subtract` | `SoftMaskedMultiply` | `StarNet`, default `Subtract`; `StarNet` runs the external StarNet++ program, configured by `starnetExecutable` (default: `starnet++` on the PATH) and `starnetStride` (default 256)), `mergeAlgorithm` (branch merge: `LinearSoftBlend` | `AdditiveMerge` | `None`, default `AdditiveMerge`). `inpaint: None` uses the legacy copy-and-subtract method.

  ![before](docs/images/enhance_stretched_baseline.png) → ![after](docs/images/enhance_extractstars_after.png)

- **`removeStars`** - Subtract detected stars to produce a starless background image. Parameters: `factor` (star radius multiplier × FWHM, default 1.0), `inpaint` (fill algorithm for holes: `None` | `Annulus` | `Erosion` | `Polynomial` | `RBF` | `Telea`, default `Erosion`)

  ![before](docs/images/enhance_stretched_baseline.png) → ![after](docs/images/enhance_removestars_after.png)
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

### Parameter Ranges and Tips

**Debayer Algorithms:**
- `None` / `Nearest` / `SuperPixel` / `SuperPixelHalf` — fast but low quality; useful for quick preview or alignment passes
- `Bilinear` — simple 4-neighbour average; fast, slight colour blurring at edges
- `Monochrome` — converts Bayer mosaic to luminance only (no colour separation)
- `AHD` — Adaptive Homogeneity-Directed; good quality, edge-aware
- `GLI` — Gradient-Limited Interpolation; similar to AHD with gradient-guided green channel
- `VNG` — Variable Number of Gradients; selects only low-gradient directions per pixel, reducing zipper artefacts at fine edges; good balance of quality and sharpness
- `PPG` — Patterned Pixel Grouping; uses hue-transit (ratio) correction for natural colour transitions; works well for high-saturation subjects
- `AMaZE` — multi-pass Laplacian-corrected colour-difference interpolation; high detail and colour accuracy; slowest algorithm; can produce zipper artifacts in narrowband frames with near-zero Green signal
- `RCD` — Ratio Corrected Demosaicing; interpolates colour ratios (R/G, B/G) instead of absolute differences; numerically stable when the Green channel contains near-zero signal, making it the recommended choice for dual-narrowband OSC captures; also delivers high-quality results on broadband RGB frames; **the default algorithm**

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
- `psfSigma`: 1.0 (tight stars) to 3.0 (looser blur - 1.5 is typical)
- `iterations`: 5 (faster) to 100 (more aggressive restoration)
- Best results achieved after good calibration and stacking
- Too many iterations can introduce artifacts/noise amplification

**Quantize:**
- `levels`: 2 (binary) to 256 (full 8-bit, near-lossless); default 16 gives visible posterization; minimum 2

</details>

---

Questions or problems? Please open an [issue](https://github.com/eobermuhlner/kimage-core/issues).

## Licence

The program is released under the [MIT License](LICENSE). The photos in this README are © Eric Obermühlner.
