# Command Details

[Back to the README](../README.md)

The overview of all commands is in the [README](../README.md#commands).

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

The recognized directories are described in [Organizing Your Files](../README.md#organizing-your-files).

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

The required fields are `description:` (shown by `--list`) and `version:` (see [Configuration Version](configuration.md#configuration-version)). Every setting that is missing gets the default value of the program (see the [reference](configuration.md#configuration)), not the value of `osc-broadband`: for example there are no enhancement steps and no annotated images by default.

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

## Starting from the stacked result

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

## Reruns

The program skips every step whose output files already exist. Delete a directory to repeat its stage, see [Changed settings](../README.md#changed-settings-have-no-effect).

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

## `archive` Command

`kimage-astro-process archive` frees disk space for a finished target. Run it in the target's working directory (it reads `kimage-astro-process.yaml`
and fails with an error and a non-zero exit status if the file does not exist). It does two things, both by default:

1. **Deletes the regenerable intermediate frames** in the configured `calibrate.calibratedOutputDirectory`,
   `normalizeBackground.outputDirectory` and `align.alignedOutputDirectory`.
2. **Compresses the original FITS frames in place** (`*.fit`/`*.fits` become `*.fit.gz`/`*.fits.gz`) in the configured
   `format.inputDirectory` and the `calibrate` bias, dark, flat and darkflat directories. With
   [sessions](multi-night.md#sessions-configuration) also in these directories of every session.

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
  `stars.yaml` (and any other non-image file, e.g. `frame-quality.tsv` and the [conditions report](frame-quality.md#conditions-report)) in the aligned directory.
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

## Gallery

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

## Log files

`kimage-astro-process process` writes everything it prints to the console also to a log file
`astro-process/logs/kimage-astro-process_yyyyMMdd-HHmmss.log`.
Every line in the file starts with a timestamp (`yyyy-MM-dd HH:mm:ss.SSS`).
Errors that abort processing are logged with their stack trace.
Each run creates a new file; old log files are never deleted automatically.

The stages that process many frames (calibrate lights, normalize background, align) work on several frames at the same
time (see [Performance Configuration](configuration.md#performance-configuration)). To keep the log readable, all lines of one frame are
written together as one block that starts with a marker line `--- <frame file name> ---` and is written when the frame is
finished, so blocks of different frames never interleave. The order of the blocks is the order in which the frames finish,
not the file name order. The line `Processing frames with N threads (...)` at the start of each stage tells how many frames
run at the same time and why (`requested`, `limited by cores` or `limited by memory`).
With `performance.threads: 1` the frames are processed one after the other and the log has the old structure without
block markers. The normalize stage writes two blocks per frame (minimum background pass and normalization), because the
two passes run one after the other over all frames.

## Exit status

| Status | Meaning |
|---|---|
| 0 | Success. Also for an unknown command or `--help`, which only list the commands |
| 1 | Error: incompatible configuration, no light frames, a failed stage, a refused or failed `archive`, or `init` without `--force` if the configuration exists |
| 2 | Unknown option of `process`, or too many arguments of `vignette` |

A wrong setting can end with a Java stack trace. The cause is in the line that starts with `ERROR:`, also in the [log file](#log-files).
