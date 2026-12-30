#!/usr/bin/env python3
"""Measures and compares linear stacks that were made from the same aligned frames.

usage: measure_stacks.py <reference frame> <output.json> <name>=<stack> [<name>=<stack> ...]

The reference frame is the aligned reference frame of the run (astro-process/aligned/<reference>.tif).
The first stack is the baseline of the relative values. All images must have the same size and must be linear.
Everything is measured at the same positions in every stack, without random numbers: two runs give the same result.
Only the circle in the middle with 90 % of the frame height is measured, because rotated frames do not cover the corners.

Values per stack (green channel, unless a channel is named):
- scale_<channel>  star brightness relative to the reference frame (median of the aperture flux ratios)
- noise            noise of the background, from the differences of neighbour pixels, per pixel
- noise_coarse     the same for the means of 8 x 8 pixels (noise of faint extended objects)
- star_snr         median star flux / noise in the aperture
- target_snr       brightness of the target above the sky / noise per pixel
- target_coarse_snr  the same with noise_coarse
- fwhm, roundness  median of Gaussian fits (roundness = short / long axis)
- gradient         largest difference of the background plane in the frame (robust plane, star brightness of the reference = 1)
- gradient_ref     the same for (stack - scale * reference): the gradient that is not in the reference
- shape            rms of what remains of this difference after the plane is removed (0 = the difference is a simple plane)
- contrast_ratio_<channel>  brightness of the target above the sky / the same in the reference / star scale. It also contains
                   the gradient and vignetting of the sky, which differ between the frames
- target_brightness_<channel>  brightness of the structures of the target / the same in the reference, after a quadratic surface
                   was removed from both (1 = same brightness, only expected with matchFrames.scale)
- target_ratio_<channel>  the same / star scale: 1 = target unchanged compared to the stars
- target_error_<channel>  one sigma error of this ratio, from the scatter of the tiles and stars

Needs numpy, scipy and tifffile.
"""
import json
import sys

import numpy as np
import tifffile
from scipy import ndimage, optimize

TILE = 64
CHANNELS = ("red", "green", "blue")


def read(path):
    data = tifffile.imread(path)
    if data.ndim == 2:
        data = np.repeat(data[:, :, None], 3, axis=2)
    maximum = np.iinfo(data.dtype).max if data.dtype.kind == "u" else 1.0
    return data.astype(np.float32) / maximum


def mad_sigma(values, axis=None):
    median = np.median(values, axis=axis, keepdims=True)
    return 1.4826 * np.median(np.abs(values - median), axis=axis)


def clipped(values, sigma=3.0, iterations=10):
    """Values without outliers."""
    values = np.asarray(values, dtype=np.float64)
    for _ in range(iterations):
        spread = mad_sigma(values)
        kept = values[np.abs(values - np.median(values)) <= sigma * spread]
        if spread == 0 or len(kept) == len(values):
            break
        values = kept
    return values


def tiles(matrix, size):
    h, w = matrix.shape[0] // size, matrix.shape[1] // size
    return matrix[:h * size, :w * size].reshape(h, size, w, size).swapaxes(1, 2).reshape(h, w, size * size)


def tile_medians(matrix):
    """Median of the tiles without their stars (values far above the median)."""
    data = np.sort(tiles(matrix, TILE), axis=2)
    count = data.shape[2]
    # median of the lower 80 %, stars are at the bright end
    return data[:, :, int(count * 0.4)].astype(np.float64)


def star_free(green):
    """Pixels without stars, from an image with little noise."""
    result = np.ones(green.shape, bool)
    h, w = green.shape
    flat = ndimage.gaussian_filter(green[:h, :w] - ndimage.gaussian_filter(green[:h, :w], 12), 1)
    result[:h, :w] = ~ndimage.binary_dilation(flat > 4 * mad_sigma(flat[::7, ::7]), iterations=5)
    return result


def tile_means(matrix, mask):
    """Mean of the tiles without the stars. The same pixels in all images, so noise does not shift the result."""
    weight = tiles(mask, TILE)
    return (tiles(matrix, TILE).astype(np.float64) * weight).sum(axis=2) / np.maximum(weight.sum(axis=2), 1)


def find_stars(green, valid, count=400):
    """Isolated stars that are neither saturated nor faint: (y, x) of the maximum."""
    background = ndimage.zoom(ndimage.median_filter(tile_medians(green), 3), TILE, order=1)
    flat = np.zeros_like(green)
    h, w = background.shape
    flat[:h, :w] = green[:h, :w] - background
    noise = mad_sigma(flat[:h, :w][::7, ::7])
    smooth = ndimage.gaussian_filter(flat, 1.5)
    peak = (smooth == ndimage.maximum_filter(smooth, 25)) & (smooth > 20 * noise) & valid
    limit = green[valid].max() * 0.6
    peak &= ndimage.maximum_filter(green, 9) < limit
    ys, xs = np.nonzero(peak)
    order = np.argsort(-smooth[ys, xs], kind="stable")
    return [(int(ys[i]), int(xs[i])) for i in order[:count]], noise


def aperture_masks(radius):
    r = int(np.ceil(radius * 3)) + 1
    y, x = np.mgrid[-r:r + 1, -r:r + 1]
    d = np.hypot(x, y)
    return r, d <= radius, (d >= radius * 1.8) & (d <= radius * 3)


def star_flux(channel, stars, radius):
    r, inner, ring = aperture_masks(radius)
    result = []
    for y, x in stars:
        cut = channel[y - r:y + r + 1, x - r:x + r + 1].astype(np.float64)
        result.append((cut[inner] - np.median(cut[ring])).sum())
    return np.array(result), int(inner.sum())


def fit_star(green, y, x):
    r = 8
    cut = green[y - r:y + r + 1, x - r:x + r + 1].astype(np.float64)
    gy, gx = np.mgrid[-r:r + 1, -r:r + 1]
    base = np.median(cut)
    height = cut[r, r] - base

    def model(p):
        a, cx, cy, sx, sy, t, b = p
        c, s = np.cos(t), np.sin(t)
        u, v = (gx - cx) * c + (gy - cy) * s, -(gx - cx) * s + (gy - cy) * c
        return a * np.exp(-0.5 * ((u / sx) ** 2 + (v / sy) ** 2)) + b

    try:
        fit = optimize.least_squares(lambda p: ((model(p) * height + base) - cut).ravel() / height, [1, 0, 0, 1.8, 1.7, 0.1, 0], max_nfev=60)
    except ValueError:
        return None
    sx, sy = abs(fit.x[3]), abs(fit.x[4])
    if not fit.success or min(sx, sy) < 0.4 or max(sx, sy) > 6 or np.hypot(fit.x[1], fit.x[2]) > 2:
        return None
    return 2.3548 * np.sqrt(sx * sy), min(sx, sy) / max(sx, sy)


def background_noise(matrix, sky, size, step):
    """Noise of the differences of values [step] apart, median of the same dark tiles in all stacks."""
    difference = tiles((matrix[:, step:] - matrix[:, :-step]) / np.sqrt(2), size).astype(np.float64)
    difference = difference[sky[:difference.shape[0], :difference.shape[1]]]
    # clipped standard deviation: the median deviation would only have the few levels of a 16 bit image
    spread = np.maximum(mad_sigma(difference, axis=1), 0.7 / 65535)
    for _ in range(5):
        clip = np.abs(difference) <= 3 * spread[:, None]
        spread = np.sqrt((difference ** 2 * clip).sum(axis=1) / clip.sum(axis=1)) / 0.98658
    return float(np.median(spread))


def plane(values, mask):
    """Robust plane, returns the difference between the highest and lowest corner and the rms of the remainder."""
    y, x = np.nonzero(mask)
    z = values[mask]
    h, w = values.shape
    design = np.column_stack([np.ones(len(x)), x / (w - 1) - 0.5, y / (h - 1) - 0.5])
    keep = np.ones(len(z), bool)
    for _ in range(20):
        p = np.linalg.lstsq(design[keep], z[keep], rcond=None)[0]
        rest = z - design @ p
        spread = mad_sigma(rest[keep])
        new = np.abs(rest - np.median(rest[keep])) <= 3 * spread
        if (new == keep).all() or new.sum() < 20:
            break
        keep = new
    return float(abs(p[1]) + abs(p[2])), float(np.sqrt(np.mean(rest[keep] ** 2)))


def structures(values, mask):
    """What remains of the tiles in the mask after a quadratic surface (gradient and vignetting) is removed."""
    y, x = np.nonzero(mask)
    x, y = x / values.shape[1] - 0.5, y / values.shape[0] - 0.5
    design = np.column_stack([np.ones(len(x)), x, y, x * x, x * y, y * y])
    z = values[mask]
    return z - design @ np.linalg.lstsq(design, z, rcond=None)[0]


def main(reference_path, output, named):
    reference = read(reference_path)
    stacks = {name: read(path) for name, path in named}
    h, w, _ = reference.shape
    covered = np.all([s.min(axis=2) > 0 for s in stacks.values()] + [reference.min(axis=2) > 0], axis=0)
    # Rotated frames do not cover the corners: only the circle that is covered in all orientations is measured
    y, x = np.ogrid[:h, :w]
    valid = np.hypot(x - w / 2, y - h / 2) < 0.45 * min(h, w)
    baseline = next(iter(stacks.values()))
    stars, _ = find_stars(baseline[:, :, 1], valid)
    fits = [fit_star(reference[:, :, 1], y, x) for y, x in stars]
    fwhm_reference = float(np.median([f[0] for f in fits if f]))
    fits = {name: [fit_star(s[:, :, 1], y, x) for y, x in stars] for name, s in stacks.items()}
    common = [i for i in range(len(stars)) if all(f[i] for f in fits.values())]
    radius = 1.5 * max([fwhm_reference] + [float(np.median([f[i][0] for i in common])) for f in fits.values()])

    tile_ok = tiles(valid.astype(np.uint8), TILE).min(axis=2) == 1
    free = star_free(baseline[:, :, 1])
    tile_ok &= tiles(free, TILE).mean(axis=2) > 0.2
    ref_tiles = np.stack([tile_means(reference[:, :, c], free) for c in range(3)], axis=2)
    level = ref_tiles[:, :, 1]
    # The gradient of the reference must not decide what is sky and what is target
    smooth = ndimage.median_filter(level, 3)
    low, high = np.quantile(smooth[tile_ok], [0.15, 0.97])
    sky = tile_ok & (smooth <= low)
    target = tile_ok & (smooth >= high)

    result = {}
    for name, stack in stacks.items():
        row = {"stars": len(common), "star_free": float(free[valid].mean()), "sky_tiles": int(sky.sum()), "target_tiles": int(target.sum()),
               "covered": float(covered[valid].mean())}
        scales = {}
        for c, channel in enumerate(CHANNELS):
            flux_ref, pixels = star_flux(reference[:, :, c], stars, radius)
            flux, _ = star_flux(stack[:, :, c], stars, radius)
            bright = flux_ref > np.quantile(flux_ref, 0.5)
            ratios = clipped((flux / flux_ref)[bright])
            scales[c] = float(np.median(ratios))
            row["scale_" + channel] = scales[c]
            values = tile_means(stack[:, :, c], free)
            contrast = np.median(values[target]) - np.median(values[sky])
            contrast_ref = np.median(ref_tiles[:, :, c][target]) - np.median(ref_tiles[:, :, c][sky])
            row["contrast_ratio_" + channel] = float(contrast / contrast_ref / scales[c])
            # the same linear operation on both images: only the brightness of the structures remains
            shape_ref, shape_stack = structures(ref_tiles[:, :, c], tile_ok), structures(values, tile_ok)
            # the baseline as instrument: the noise of the single reference frame must not make the slope smaller
            instrument = structures(tile_means(baseline[:, :, c], free), tile_ok)
            slope = (instrument @ shape_stack) / (instrument @ shape_ref)
            slope_error = np.sqrt(np.mean((shape_stack - slope * shape_ref) ** 2) * (instrument @ instrument)) / (instrument @ shape_ref)
            scale_error = 1.2533 * np.std(ratios) / np.sqrt(len(ratios))
            row["target_brightness_" + channel] = float(slope)
            row["target_ratio_" + channel] = float(slope / scales[c])
            row["target_error_" + channel] = float(np.hypot(slope_error / scales[c], slope / scales[c] * scale_error / scales[c]))
            if c == 1:
                scale = scales[c]
                row["flux"] = float(np.median(flux[bright]))
                noise = background_noise(stack[:, :, c], sky, TILE, 1)
                means = tiles(stack[:, :, c], 8).mean(axis=2)
                coarse = background_noise(means, sky, 8, 1)
                row["noise"], row["noise_coarse"] = noise, coarse
                row["star_snr"] = row["flux"] / (noise * np.sqrt(pixels))
                row["target_snr"] = float(contrast / noise)
                row["target_coarse_snr"] = float(contrast / coarse)
                row["gradient"] = plane(values, tile_ok)[0] / scale
                difference = values / scale - ref_tiles[:, :, c]
                row["gradient_ref"], row["shape"] = plane(difference, tile_ok)
        row["fwhm"] = float(np.median([fits[name][i][0] for i in common]))
        row["roundness"] = float(np.median([fits[name][i][1] for i in common]))
        result[name] = row
    first = next(iter(result.values()))
    for row in result.values():
        for key in ("star_snr", "target_snr", "target_coarse_snr", "fwhm", "roundness"):
            row["rel_" + key] = row[key] / first[key]
    with open(output, "w", newline="\n") as f:
        json.dump({"reference_fwhm": fwhm_reference, "aperture_radius": radius, "stacks": result}, f, indent=1)
        f.write("\n")
    for key in first:
        print("%-22s" % key + "".join("%14.5g" % row[key] for row in result.values()))


if __name__ == "__main__":
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2], [a.split("=", 1) for a in sys.argv[3:]])
