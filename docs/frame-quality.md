# Checking Your Frames

[Back to the README](../README.md)

## Quality Assessment & Tips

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

## Frame Rejection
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
(e.g. the short exposures for having fewer stars). See [Different exposure times](multi-night.md#different-exposure-times).

With [sessions](multi-night.md#sessions-configuration) the limits are compared with different medians:
- **Star count and SNR** with the median of the session of the frame. They depend on the sky of the night, so a moonlit night
  is not rejected because another night was darker, and a cloudy frame is compared with the other frames of its night.
- **FWHM and roundness** with the median of all frames, because soft or trailed stars blur the stacked image.
  A whole night with much softer stars can be rejected; increase `maxFwhmRatio` to keep it.
- If every frame would be rejected, all frames are used and the log contains a warning.
- The frames of a session with fewer than 3 frames are always compared with the median of all frames.

The reason states the median that was used, e.g. `SNR 8.0 < 50% of median SNR 20.0 of session night2` or
`FWHM 6.10 > 1.80 x median FWHM 3.00 of all frames`.

## Conditions Report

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
