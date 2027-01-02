# Several Nights of One Target

[Back to the README](../README.md)

List the nights in `sessions` to stack them into one image. Every night is calibrated with its own calibration frames, then all
frames are aligned to one reference and stacked together:

```mermaid
flowchart LR
    l1[Lights of night 1] --> c1[Calibrate]
    m1[Flats and darks of night 1] --> c1
    l2[Lights of night 2] --> c2[Calibrate]
    m2[Flats and darks of night 2] --> c2
    c1 --> align[Align all frames to one reference]
    c2 --> align
    align --> stack[One stack] --> enhance[Enhance]
```

The directories:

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

After the run, the log shows how much every night contributed, see [Conditions Report](frame-quality.md#conditions-report).

See [Sessions Configuration](#sessions-configuration) for all settings.

## Different exposure times

Put frames of different exposure times into separate directories and list each as its own session, also if they are from the
same night. Every session then uses darks of its own exposure time, and [frame rejection](frame-quality.md#frame-rejection) compares the star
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
[Stacking Configuration](configuration.md#stacking-configuration).

## Recommended settings for long runs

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
  [`archive`](commands.md#archive-command) when the target is finished.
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

## Sessions Configuration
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
  `{integration}`, `{totalExposure}` and `{dateRange}` cover the frames of all sessions, see [Tokens in annotation texts](annotation.md#tokens-in-annotation-texts).
- **Adding a night:** add it at the end of the list and set `align.referenceFile`. Then only the new frames are calibrated and
  aligned, and the stack is repeated. A new master frame affects only the frames of the sessions that use it.
- **Adding `sessions` to a target that was already processed** renames its frames, so they are processed again. The old files without
  prefix in `astro-process/calibrated`, `normalized` and `aligned` are not used anymore and can be deleted.
- **Errors:** the run stops before anything is calibrated if a directory is missing or has no light frames, or if a name is used
  twice or contains characters that are not allowed in file names.
- **Commands:** `kimage-astro-process stars` lists the frames of all sessions with their session, `quick` processes `quickCount` frames of every session,
  and [`archive`](commands.md#archive-command) compresses the light and calibration frames of all sessions inside the working directory.
- **Rejected frames:** star count and SNR are compared with the median of the night, FWHM and roundness with the median of all
  nights, see [Frame Rejection](frame-quality.md#frame-rejection).
- The nights can be rotated against each other (camera, meridian flip), but must have nearly the same pixel scale: more than 1 % difference needs a larger `align.maxScaleDeviation`.
