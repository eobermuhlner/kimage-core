# kimage Astro Image Processing

Automated astrophotography processing: calibrate, align, stack, and enhance your images with one command.

![Helix Nebula processed with kimage-astro-process](docs/images/readme_hero.jpg)
*Helix Nebula (NGC 7293), 148 x 120 s, color camera. Workflow `osc-broadband` (configuration version 5.2.0), branch `SynLRGB_Full`, cropped.*

From a single frame to the finished image:

![One frame, the stack of 149 frames and the enhanced image](docs/images/readme_stages.jpg)
*Eagle Nebula (M16), 149 x 60 s, same crop of each stage. Left: one calibrated frame. Middle: all frames stacked. Right: the enhanced result.
The first two are linear images, brightened with the same stretch for display: the difference between them is the noise removed by stacking.*

*Photos © Eric Obermühlner*

The program does calibration, debayering, alignment, stacking, stretching and color work. It does not read camera raw files or XISF, does not capture images,
has no graphical interface, and does not combine the filters of a mono camera automatically.

## Contents

[Quick Start](#quick-start) · [Choosing a Workflow](#choosing-a-workflow) · [Organizing Your Files](#organizing-your-files) · [File Formats](#file-formats) · [How It Works](#how-it-works) ·
[Common Settings](#common-settings) · [Troubleshooting](#troubleshooting) · [Commands](#commands) · [Contributing](#contributing)

| Guide | Content |
|---|---|
| [Command details](docs/commands.md) | `init` and your own workflows, starting from the stacked image, reruns, `archive`, gallery, log files, exit status |
| [Checking your frames](docs/frame-quality.md) | Star quality, frame rejection, conditions report |
| [Several nights](docs/multi-night.md) | Nights with their own calibration frames, different exposure times, settings for long runs |
| [Mosaic](docs/mosaic.md) | Stitch several panels into one image |
| [Variants and sources](docs/variants-and-sources.md) | Branches, star separation, LRGB, mono filters, narrowband palettes, HDR, timelapse |
| [Annotation](docs/annotation.md) | Titles, object markers, coordinate grid, color themes |
| [Enhancement steps](docs/enhancement-steps.md) | Reference of all steps and their order |
| [Configuration](docs/configuration.md) | Reference of all other settings: calibration, alignment, stacking, drizzle, plate solving, file names, output |

## Quick Start

### Prerequisites
- Java 17 or later
- Astrophotography images in FITS or TIFF format (PNG and JPEG work too, with less quality).
  Camera raw files (CR2, NEF, ARW, ...) cannot be read: convert them to FITS or TIFF first.
- Free disk space for the intermediate files, much more than the images themselves need
  (see [Slow or out of memory](#slow-or-out-of-memory) and [Stacking runs out of disk space](#stacking-runs-out-of-disk-space))
- Optional: calibration frames (bias, dark, flat)
- Optional: [ASTAP](https://www.hnsky.org/astap.htm) to find the sky position and mark objects in the annotated images
- Optional: [StarNet++](https://www.starnetastro.com/) for the `*-starnet` workflows

### Install
1. Download the `.zip` or `.tar` file of the [latest release](https://github.com/eobermuhlner/kimage-core/releases/latest) and unpack it.
2. Add the `bin` directory of the unpacked program to your `PATH`.
   On Windows: search for "environment variables" in the Start menu, edit `Path` of your account and add the directory.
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

`osc-broadband` is for color cameras without narrowband filter. For other cameras and filters see [Choosing a Workflow](#choosing-a-workflow).

`init` prints what it found:
```
Smart init detected:
  Light frames : 42 *.fit in '.'
  Debayer      : enabled (pattern: RGGB)
  Calibration  : bias='bias', dark='dark', flat='flat', darkflat='darkflat'
  Target       : M42
Created kimage-astro-process.yaml
```
Before the first run check:
- the number of light frames and the target name,
- the Bayer pattern (read from the FITS header `BAYERPAT`),
- the directories of the calibration frames.

Correct `kimage-astro-process.yaml` if something is wrong. The calibration line shows the directory names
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

Most workflows write several versions of the image with different colors, the name of the version is part of the file name.
With `osc-broadband` look at `RGB` first, it has the unchanged colors. Delete the `branches` that you do not need from the configuration.

### Change the Look
1. Edit the `enhance` section of `kimage-astro-process.yaml`, for example the [brightness](#final-image-brightness).
2. **Delete the directory `astro-process/enhanced`.** Otherwise the old results are used again and your change has no effect.
3. Run `kimage-astro-process process` again. Only the enhancement is repeated, not the calibration, alignment and stacking.

### Terms

| Term | Meaning |
|---|---|
| Workflow | A ready-made configuration for a type of camera and target, `init` copies it into your directory |
| Branch | One of several versions of the image that a workflow creates from the same stack |
| Light frame | A photo of the target |
| Bias, dark, flat, darkflat | Calibration frames that remove sensor noise, hot pixels, dust shadows and vignetting |
| OSC | One-shot color camera, its sensor records all colors at once |
| Debayer | Calculate the full colors from the raw pixels of a color sensor |
| Narrowband, Ha, OIII, SII | Filters for the light of single gases (hydrogen, oxygen, sulfur) |
| HOO, SHO | Color palettes that map these gases to red, green and blue |
| Stretch | Brighten a dark linear image so that faint details become visible |
| FWHM | Size of the stars in pixels, smaller is sharper |
| Plate solving | Find the sky position of an image from its stars |

## Choosing a Workflow

**Step 1 — What camera type?**
- **OSC (one-shot color)** — single sensor capturing R, G, B via a Bayer filter → use any `osc-*` workflow
- **Mono** — single-channel sensor → use `mono-rgb`, once for every filter. The program does not separate frames by filter: R, G and B frames in one
  directory are stacked into one gray image. Use one directory per filter and run `init` and `process` in each of them:
  ```
  M42/
  ├── R/*.fit
  ├── G/*.fit
  └── B/*.fit
  ```
  Then combine the results, see [Mono Camera — Combine the Filters](docs/variants-and-sources.md#mono-camera--combine-the-filters)

**Step 2 — What kind of target?**

| Workflow | Use it for |
|---|---|
| `osc-broadband` ← default | Color camera without narrowband filter: galaxies, star clusters, nebulae |
| `osc-narrowband-ha-oiii` | Color camera with a dual-band Ha + OIII filter (HOO palette) |
| `osc-narrowband-ha-oiii-sii` | The same filter with a synthetic SHO-style palette (see the note below) |
| `osc-narrowband-ha-oiii-starnet`, `osc-narrowband-ha-oiii-sii-starnet` | The same palettes with small, neutral stars and additional starless images. StarNet++ must be installed |
| `osc-small-object` | Color camera, small target: 2× resolution with drizzle. Needs dithered frames (the telescope moved a little between the frames). Twice the pixels do not mean twice the detail: that depends on seeing, focus and sampling |
| `starless` | Stars and nebula are processed separately and put together again. The result contains the stars |
| `mono-rgb` | Mono camera (one filter per run), or frames that are already debayered |

**SHO with a color camera is synthetic:** The sensor has only red, green and blue pixels. The light of Ha and SII is both deep red, so the red
pixels record the sum of both and it cannot be separated afterwards. The `osc-narrowband-ha-oiii-sii` workflows
use the red channel for both, so red and green of the palette start with the same data. For a true SHO image stack the
frames of every filter separately and combine them, see [Named Sources](docs/variants-and-sources.md#named-sources--combine-existing-stacks).

**Not sure?** Start with `osc-broadband` — it handles most targets well. Switch any time by rerunning `kimage-astro-process init <name> --force`.

`kimage-astro-process init` lists the workflows. They are copied to a directory of your user account on first use, where you can look at them and
[add your own](docs/commands.md#custom-workflows).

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

**Use matching calibration frames.** The program does not check them, and a run without errors does not mean that they match.
Wrong frames leave gradients, dust shadows or hot pixels in the result:
- Dark frames: same camera, gain, offset, temperature and exposure time as the light frames.
- Bias frames: same camera, gain and offset.
- Flat frames: same telescope, camera orientation, focus and filter.
- Darkflat frames correct the flat frames, not the light frames: same exposure time, gain and offset as the flat frames.

**Delete the master after changing calibration frames.** The stacked masters are stored next to the calibration frames (`master_dark_bayer.tif`, `master_flat_bayer.tif`, ...)
and always reused. New, removed or replaced calibration frames have no effect until you delete the `master_*` file in that directory. The light frames are then calibrated again automatically.

`init` also recognizes these common variants automatically:
- Light frames in a `light/` or `lights/` subdirectory (any capitalization)
- Folders with several image formats: only the most frequent format counts as light frames (thumbnails ending in `_thn`, like the `*_thn.jpg` of ASIAIR, and a few stray images are ignored); with as many files of two formats FITS wins over `tif`, `png` and `jpg`. Camera raw files are also detected, but cannot be processed: convert them first
- Calibration directories named `biases/`, `darks/`, `flats/`, `darkflats/`, `dark_flat/`, `dark_flats/` (case-insensitive)

Anything else (dated folders such as `2024-08-10 Flat`, `Flat_OFF`) is not guessed: set `calibrate.*Directory` in the configuration yourself.

## File Formats

| Format | Input | Output | Notes |
|---|---|---|---|
| FITS (`fit`, `fits`, also `.gz` as input) | yes | yes | Best input format. Written as 32-bit float without the header values of the original |
| TIFF (`tif`, `tiff`) | yes | yes | Written with 16 bits per channel. Default of the files between the stages. 16-bit files that are compressed with a predictor cannot be read: save them without compression |
| PNG | yes | yes | Written with 16 bits per channel |
| JPEG | yes | yes | 8 bits per channel: only for sharing, a poor input |
| Camera raw (CR2, NEF, ARW, ...), XISF | no | no | Convert to FITS or TIFF first |

- **FITS files with floating point data must contain values between 0 and 1.** The program does not check this. Convert files with another range
  (for example 0 to 65535) first, otherwise the result is wrong without an error message.
- **FITS files with integer data** are scaled from the full range of their type to 0 to 1, after `BZERO` and `BSCALE` are applied. `DATAMIN` and `DATAMAX` are ignored.
- **Channels:** gray images (also raw Bayer images) and RGB images can be read. An alpha channel of PNG and TIFF files is ignored.
- **Orientation:** the header `ROWORDER` is not used, the first row of the file is the top of the image. If the colors are wrong, try another `format.debayer.bayerPattern`.
- **Color profile:** no color profile is written to the images.
- **Highest precision:** set `format.outputImageExtension: fits` to keep 32-bit floats between the stages. It needs about twice the disk space.

## How It Works

The software automatically handles these steps:
1. **Calibration** - Subtracts bias and dark current; divides by the normalized (darkflat- or bias-subtracted) flat, or by a measured vignette curve
2. **Alignment** - Uses star positions to align all images
3. **Stacking** - Combines aligned images (reduces noise)
4. **Enhancement** - Applies contrast stretching, noise reduction, color balance

With `mosaic.enabled` the steps 1 to 3 run for every panel on its own, then the panels are placed on the sky and stitched into one image
before the enhancement, see [Mosaic Configuration](docs/mosaic.md#mosaic-configuration).

The stacked image is linear (proportional to the light) and looks almost black, the enhancement stretches it. The order of the enhancement steps matters,
see [Order of the Steps](docs/enhancement-steps.md#order-of-the-steps).

## Common Settings

The settings you are most likely to change in `kimage-astro-process.yaml`. Run `kimage-astro-process config` to print all settings that are in effect.

```yaml
format:
  inputImageExtension: "fit"    # Your image format (fit, tif, jpg, ...)
  inputDirectory: "."           # Where your light frames are, relative to the working directory

align:
  reject:
    enabled: true               # Reject frames with clouds, soft or trailed stars

output:
  outputImageExtensions:
    - "tif"                     # For further processing, 16 bits per channel
    - "jpg"                     # For sharing
    - "png"                     # Lossless, 16 bits per channel
```

- Frames with clouds, bad focus or tracking errors are rejected automatically, see [Frame Rejection](docs/frame-quality.md#frame-rejection). Run `kimage-astro-process stars` to see which ones.
- For more than about 20 frames an average with outlier rejection gives less noise than the default median, see [Recommended settings for long runs](docs/multi-night.md#recommended-settings-for-long-runs).
- To take values such as the target or exposure time from the file names, see [Filename tokens](docs/configuration.md#filename-tokens).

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

## Troubleshooting

### No light frames found

Check `format.inputImageExtension` and `format.inputDirectory`, and that you started the program in the directory with the light frames.

### Error while the calibration frames are stacked

`Index 0 out of bounds` means that a calibration directory contains files, but none with the extension `format.inputImageExtension`. Convert them or remove the directory.

### The result has wrong colors or a grid pattern

Compare `format.debayer.bayerPattern` with your camera. Set `format.debayer.enabled: false` for a mono camera and for images that already have colors.

A slight color cast is a question of the white balance: compare the branches of the workflow, and see
[`whitebalance`](docs/enhancement-steps.md#available-enhancement-step-types). The images have no color profile, so programs with color management can show them differently.

### Gradients or dark corners in the result

Check that the flat frames match the light frames, and use bias or darkflat frames with them
(see [Flats without bias frames](docs/configuration.md#flats-without-bias-frames)). Gradients of light pollution and moonlight are
not removed by flats: use the step `removeBackground`.

### The image is upside down or mirrored

- **Rotated by 180 degrees** (texts would be upside down, but readable after turning): use the step `rotate` with `angle: 180`.
- **Mirrored:** some programs store the rows of FITS files from bottom to top, and the header `ROWORDER` is not used. There is no step that mirrors an image:
  save the files with the top row first, or mirror the finished image in another program.

### No stars or wrong alignment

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

If all frames fail with `no transformation found`, see **Different focal length** in [Recommended settings for long runs](docs/multi-night.md#recommended-settings-for-long-runs).

### Changed settings have no effect

Delete the directory of the first stage to redo, then run `kimage-astro-process process` again:

| To redo everything from | Delete |
|---|---|
| Enhancement (most common) | `astro-process/enhanced` |
| Stacking | `astro-process/stacked` |
| Alignment | `astro-process/aligned` |

The software automatically skips steps where output files already exist, so deleting specific directories forces those steps to be redone with your new settings.

New or replaced calibration frames: also delete the `master_*` file next to them, see [Organizing Your Files](#organizing-your-files).
The details are in [Reruns](docs/commands.md#reruns).

### Slow or out of memory

Use `quick: true` for tests. If the log says `limited by memory`, or the program stops with `OutOfMemoryError`, give it more memory:
by default Java uses a quarter of the memory of the computer. How to do this is described in [Performance Configuration](docs/configuration.md#performance-configuration).

### Stacking runs out of disk space

Stacking writes memory-mapped temp files. For large frame counts, these can be tens of gigabytes. Redirect them to a drive with more space:
```yaml
stack:
  tempDir: "/data/tmp"          # Linux/macOS — drizzle also uses this path
  # tempDir: "D:/tmp"           # Windows
```

Limit their size. The image is then stacked in strips, and every frame is read again for every strip, which is slower:
```yaml
stack:
  maxDiskSpaceBytes: 4GB        # or 4000000000
```
Use the largest limit that fits. Small limits are extremely slow: `maxDiskSpaceBytes: 0` stacks row by row, so 50 frames with 3000 rows
are read 150,000 times. It still writes one small temporary file per row.

## Commands

| Command | Purpose |
|---------|---------|
| `init [<workflow-name>] [--force] [--list]` | Create a tailored configuration file from a workflow (without a workflow name: list the workflows) |
| `process [--from-stacked [<name>]] [--gallery <dir>]` | Run the complete processing pipeline, or start from the stacked result (see [Starting from the stacked result](docs/commands.md#starting-from-the-stacked-result)); copy the final images to a gallery directory (see [Gallery](docs/commands.md#gallery)) |
| `config` | Show current configuration |
| `version` | Show the version of the program |
| `stars` | Analyze star quality and focus of all light frames (of all sessions) |
| `vignette [<flat directory>]` | Measure the vignette of the flat frames and print it as configuration for sessions without flats (see [Sessions without flats](docs/configuration.md#sessions-without-flats)) |
| `archive [--dry-run] [--yes] [--force] [--no-intermediates] [--no-originals]` | Free disk space of a finished target: delete intermediate frames and compress the original FITS frames |

All commands are run as `kimage-astro-process <command>`. Running `kimage-astro-process` without a
command is the same as `kimage-astro-process process`, so `process` can be left out for a plain run. Options need the command
name: `kimage-astro-process --from-stacked` does not work, use `kimage-astro-process process --from-stacked`.
If there is no `kimage-astro-process.yaml` in the current directory, all commands except `init`, `version` and `archive`
use the bundled `osc-broadband` workflow (without the detection of `init`).

An unknown command or `--help` prints the list of the commands. The details are in [Command Details](docs/commands.md#command-details).

## Contributing

Questions or problems? Please open an [issue](https://github.com/eobermuhlner/kimage-core/issues) and attach the log file from `astro-process/logs`.

Pull requests are welcome. Write a failing test before you change the code, and run all tests with `./gradlew build` (JDK 17).
Changed settings need an entry in `src/main/resources/version-history.yaml` and an update of this documentation.

## License

The program is released under the [MIT License](LICENSE). The photos in this documentation are © Eric Obermühlner.
