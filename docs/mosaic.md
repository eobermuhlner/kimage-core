# Mosaic Configuration

[Back to the README](../README.md)

Several panels of a larger field are calibrated, aligned and stacked on their own, then placed on the sky and stitched into one
image, which then goes through `enhance`, `annotate` and `output`. Mosaics are off by default.

```mermaid
flowchart LR
    p1[Frames of panel 1] --> s1["Calibrate, align, stack"] --> w1[Plate solve]
    p2[Frames of panel 2] --> s2["Calibrate, align, stack"] --> w2[Plate solve]
    w1 --> place[Place on the sky]
    w2 --> place
    place --> match[Match brightness and background in the overlaps]
    match --> stitch[Stitched image] --> enhance[Enhance]
```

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

Explicit panels control the names and the order, they have the same shape as a [session](multi-night.md#sessions-configuration), and a half-size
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
  near the canvas center kept fixed. Panels without overlap are not corrected. Use `None` and `false` if the panels are already
  matched.
- **Large mosaics:** the stitch runs in bands of rows and loads the panels of one band at a time. `outputScale` selects the pixel scale of the
  canvas directly. The stitched image needs 12 bytes per pixel for every copy of the image that the enhance steps hold (the working image and one per
  `addToHighDynamicRange` exposure, with 8 exposures about 120 bytes per pixel). A canvas that does not fit fails at the start with its size and the
  remedy: lower `mosaic.outputScale` or raise `-Xmx`. The `highDynamicRange` step combines the exposures in a temporary file
  (`-Djava.io.tmpdir`) if they would take more than a quarter of the memory. A rotated grid of panels needs a
  larger canvas than the number of panels suggests (40 panels of 3008 x 3008 pixels: 20588 x 24604 at `outputScale: 1.0`).
  The stretch steps estimate their statistics from at most 16 million sampled pixels, so that a huge image does not need a copy of all values.
- **Vignette without flats:** the panels of a mosaic often have no flats, see
  [Vignette without flats from the lights](configuration.md#vignette-without-flats-from-the-lights): the correction is measured on all panels together.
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

## Commands with mosaics

| Command | With `mosaic.enabled: true` |
|---------|-----------------------------|
| `kimage-astro-process process` | Works. A rerun skips unchanged panels, see **Reruns**. |
| `kimage-astro-process process --from-stacked` | Works on the stitched image `mosaic_stacked_<N>` and runs only `enhance`, `annotate` and `output`. |
| `kimage-astro-process process` with `quick: true` | Every panel uses its first `quickCount` frames, all panels are still stacked and stitched. |
| `vignette` | Works as before: it measures the flats. The frames of the panels are measured with `calibrate.vignette.fromLights`. |
| `kimage-astro-process stars` | **Not supported:** it looks for frames in `format.inputDirectory` itself, finds none and prints an empty list. |
| `kimage-astro-process archive` | **Not supported:** it does not look into the panel directories and frees nothing. Archive the panels by hand. |

## Known limitations of mosaics

- **Bad panels are stitched like the others:** a panel with trailed stars or clouds is neither rejected nor weighted down. Look at the
  previews `astro-process/panels/<name>/stacked/*_preview.jpg` and list only the good panels in `mosaic.panels`.
- **Gradients between the panels** (different night time, light pollution, no flats) are only matched with a constant or a plane in
  the overlaps (`matchBackground`). The result can still show broad bands. Flats, or `calibrate.vignette.fromLights` for a camera with
  a real vignette, reduce this; on an ASI533MC it measured only 1 % corner darkening.
- **Memory:** huge canvases need a lower `outputScale` (see **Large mosaics**).

## Troubleshooting mosaics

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

## Example and run times

A real test: 40 panels (6 x 7 grid minus two) of 3 x 120 s frames, a 3008 x 3008 color camera at 368 mm (2.1 arcsec per pixel, 1.75 degrees per panel),
no calibration frames. The first run (calibrate, align, platesolve, stack) took about 3 to 4 hours, mostly alignment and plate solving
of 40 panels. 36 panels could be placed. The stitch at `outputScale: 0.5` (10294 x 12302 pixels) took about 20 minutes; the enhance steps for a
workflow with 8 HDR exposures at `outputScale: 0.35` (about 7200 x 8600 pixels) another 15 to 20 minutes. A rerun without changes skips all panels in seconds.
