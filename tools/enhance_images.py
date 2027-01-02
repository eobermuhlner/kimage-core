#!/usr/bin/env python3
"""Creates the images of docs/enhancement-steps.md (docs/images/enhance_*) with the real program.

The input are the small linear crops in tools/enhance, so this works without the full image sets:

    ./gradlew installDist
    python tools/enhance_images.py [--out docs/images]

Every image is one branch of a configuration that is run with `process --from-stacked` in a temporary directory.
The curves are drawn from the formulas in Stretch.kt. The crops were made once from the full stacks:

    python tools/enhance_images.py --crops --astro E:/Astro

Needs numpy, tifffile and Pillow.
"""
import argparse
import json
import math
import os
import subprocess
import tempfile
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

import numpy as np
import tifffile
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parent.parent
CROPS = ROOT / "tools" / "enhance"
PROGRAM = ROOT / "build" / "install" / "kimage-astro-process" / "bin" / (
    "kimage-astro-process.bat" if os.name == "nt" else "kimage-astro-process")
PANEL = 400
GAP = 6

# name: (directory, x, y, size, binning)
SOURCES = {
    "galaxy": ("2024-10-05 Simplon M33 CygnusVeil M31/M33 60s", 370, 250, 2400, 5),
    "gradient": ("2023-10-11 NGC7293 M42 Quattro150P/NGC7293", 500, 500, 1920, 4),
    "narrowband": ("2026-05-22 to 2026-05-24 M16/M16", 500, 300, 2400, 5),
    "core": ("2026-12-16 M42/M 42", 550, 250, 1920, 4),
    "noise": ("_testcases/noise-experiment/t07/runs/m16-few10", 1400, 1350, 240, 1),
    "detail": ("2026-05-22 to 2026-05-24 M16/M16", 1400, 1350, 240, 1),
}

BACKGROUND = {"removeBackground": {"method": "Polynomial", "degree": 2}}
STARS = {"whitebalance": {"type": "Stars", "minStars": 5}}
GLOBAL = {"whitebalance": {"type": "Global"}}
PERCENTILE = {"linearPercentile": {"minPercentile": 0.0001, "maxPercentile": 0.9999}}
BLACK_POINT = {"linearPercentile": {"minPercentile": 0.02, "maxPercentile": 0.9999}}
TARGET = {"targetStretch": {"targetBackground": 0.12, "targetHighlight": 0.9}}
LINEAR = [BACKGROUND, STARS, PERCENTILE]
SHO = {"remapChannels": {
    "signals": {"oiii": {"from": {"blue": 0.7, "green": 0.3}}},
    "red": {"red": 1.0}, "green": {"red": 1.0}, "blue": {"oiii": 1.0}}}


def auto_stretch(background):
    return {"autoStretch": {"targetBackground": background, "perChannel": False}}


def saturation(factor):
    return {"saturation": {"factor": factor}}


def hdr(gamma):
    exposures = [PERCENTILE, auto_stretch(0.005)] + [{"sigmoid": {"midpoint": 0.4, "strength": 1.0}}] * 6
    return [BACKGROUND, STARS] + [dict(step, addToHighDynamicRange=True) for step in exposures] + [
        {"highDynamicRange": {"skyTarget": 0.12, "darkObjectTarget": 0.25, "finalSky": 0.02, "finalObject": 0.85,
                              "finalGamma": gamma, "finalShoulder": 0.6}},
        saturation(1.3)]


def degree(value):
    return [{"removeBackground": {"method": "Polynomial", "degree": value}}, GLOBAL, PERCENTILE, auto_stretch(0.15)]


def deconvolve(sigma, iterations):
    return {"deconvolve": {"algorithm": "RichardsonLucy", "psfSigma": sigma, "iterations": iterations}}


def unsharp(radius, strength):
    return {"unsharpMask": {"radius": radius, "strength": strength}}


CONTRAST = [auto_stretch(0.35), {"sigmoid": {"midpoint": 0.4, "strength": 2.5}}]
NOISY = [PERCENTILE] + CONTRAST
BRANCHES = {
    "galaxy": {
        "wb_none": [PERCENTILE, auto_stretch(0.15)],
        "wb_global": [GLOBAL, PERCENTILE, auto_stretch(0.15)],
        "wb_stars": LINEAR + [auto_stretch(0.15)],
        "linear": LINEAR,
        "auto": LINEAR + [auto_stretch(0.1)],
        "arcsinh": LINEAR + [BLACK_POINT, {"arcsinh": {"beta": 500}}],
        "ghs": LINEAR + [BLACK_POINT, {"generalizedHyperbolicStretch": {"D": 100.0, "b": 8.0, "SP": 0.0}}],
        "sigmoid": LINEAR + [auto_stretch(0.1), {"sigmoid": {"midpoint": 0.3, "strength": 2.0}}],
        "target": LINEAR + [TARGET],
    },
    "gradient": {"none": degree(2)[1:], "degree2": degree(2), "degree4": degree(4)},
    "narrowband": {
        "recorded": LINEAR + [TARGET],
        "saturation15": LINEAR + [TARGET, saturation(1.5)],
        "saturation3": LINEAR + [TARGET, saturation(3.0)],
        "sho": [SHO] + LINEAR + [TARGET],
        "sho_green": [SHO] + LINEAR + [TARGET, {"removeGreenNoise": {"amount": 1.0}}],
    },
    "core": {"auto": LINEAR + [auto_stretch(0.12)], "gamma1": hdr(1.0), "gamma135": hdr(1.35), "gamma2": hdr(2.0)},
    "noise": {
        "none": NOISY,
        "reduce": NOISY + [{"reduceNoise": {"thresholding": "Soft", "thresholds": [0.06, 0.04, 0.02]}}],
        "tgv": NOISY + [{"tgvDenoise": {"lambda": 5.0}}],
    },
    "detail": {
        "none": [PERCENTILE] + CONTRAST,
        "sharpen": [PERCENTILE] + CONTRAST + [{"sharpen": {"strength": 0.5}}],
        "unsharp": [PERCENTILE] + CONTRAST + [unsharp(3, 1.0)],
        "deconvolve": [PERCENTILE, deconvolve(1.0, 5)] + CONTRAST,
        "deconvolve_default": [PERCENTILE, deconvolve(1.5, 20)] + CONTRAST,
        "unsharp_strong": [PERCENTILE] + CONTRAST + [unsharp(3, 5.0)],
    },
}


def create_crops(astro):
    CROPS.mkdir(exist_ok=True)
    for name, (directory, x, y, size, binning) in SOURCES.items():
        files = [f for f in (astro / directory / "astro-process" / "stacked").glob("*_stacked_*.tif")]
        if len(files) != 1:
            raise SystemExit(f"Expected exactly one stacked image in {directory}, found {len(files)}")
        data = tifffile.imread(files[0])[y:y + size, x:x + size].astype(np.float64)
        n = size // binning
        data = data.reshape(n, binning, n, binning, 3).mean((1, 3))
        # without predictor, Java cannot read it
        tifffile.imwrite(CROPS / f"{name}.tif", np.rint(data).astype(np.uint16), photometric="rgb", compression="deflate")


def process(work, name):
    directory = work / name
    stacked = directory / "astro-process" / "stacked"
    stacked.mkdir(parents=True)
    data = (CROPS / f"{name}.tif").read_bytes()
    (stacked / f"{name}_stacked_1.tif").write_bytes(data)
    size = tifffile.imread(CROPS / f"{name}.tif").shape[0]
    (stacked / f"{name}_stacked_1.json").write_text(json.dumps({
        "version": 1, "stackedFile": f"{name}_stacked_1.tif", "algorithm": "Median", "stackedCount": 1, "inputCount": 1,
        "tokens": {}, "referenceWidth": size, "referenceHeight": size, "frames": [name], "rejected": {}}))
    # JSON is valid YAML
    (directory / "kimage-astro-process.yaml").write_text(json.dumps({
        "version": "5.16.0",
        "format": {"inputImageExtension": "tif"},
        "annotate": {"enabled": False},
        "enhance": {"steps": [], "branches": [{"name": b, "steps": s} for b, s in BRANCHES[name].items()]},
        "output": {"outputName": "{branchName}", "outputImageExtensions": ["tif"]}}))
    # an own home directory, so that the user's workflows and gallery are not touched
    home = work / "home"
    home.mkdir(exist_ok=True)
    environment = dict(os.environ, APPDATA=str(home), JAVA_OPTS=f"-Duser.home={home.as_posix()} -Xmx1g")
    result = subprocess.run([str(PROGRAM), "process", "--from-stacked"], cwd=directory, env=environment,
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors="replace")
    if result.returncode != 0:
        raise SystemExit(f"{name} failed:\n{result.stdout[-3000:]}")
    return {b: tifffile.imread(directory / "astro-process" / "output" / f"{b}.tif") / 65535 for b in BRANCHES[name]}


def histogram(data, width, height=70):
    """Overlapping histograms of red, green and blue, with square root scale: where all overlap it is white."""
    colors = np.array([(255, 80, 80), (80, 220, 80), (90, 140, 255)]) * 0.75
    counts = [np.sqrt(np.convolve(np.histogram(data[..., c], bins=width // 2, range=(0, 1))[0], [.25, .5, .25], "same"))
              for c in range(3)]
    maximum = max(c[1:-1].max() for c in counts)
    sheet = np.full((height, width, 3), 22.0)
    for color, count in zip(colors, counts):
        for i, value in enumerate(count):
            bar = int(min(1, value / maximum) * (height - 4))
            sheet[height - bar:, 2 * i:2 * i + 2] += color
    return Image.fromarray(np.clip(sheet, 0, 255).astype(np.uint8))


def panel(data, text, box=None, with_histogram=True):
    if box:
        x, y, size = box
        data = data[y:y + size, x:x + size]
    image = Image.fromarray((data * 255 + 0.5).astype(np.uint8)).resize((PANEL, PANEL), Image.LANCZOS)
    ImageDraw.Draw(image).text((9, 6), text, font=ImageFont.load_default(17), fill="white", stroke_width=2, stroke_fill="black")
    if not with_histogram:
        return image
    result = Image.new("RGB", (PANEL, PANEL + 72), "white")
    result.paste(image, (0, 0))
    result.paste(histogram(data, PANEL), (0, PANEL + 2))
    return result


def grid(panels, columns=3):
    width, height = panels[0].size
    rows = -(-len(panels) // columns)
    sheet = Image.new("RGB", (columns * (width + GAP) - GAP, rows * (height + GAP) - GAP), "white")
    for i, image in enumerate(panels):
        sheet.paste(image, (i % columns * (width + GAP), i // columns * (height + GAP)))
    return sheet


def plot(title, curves, width=600, height=460):
    k = 2  # drawn larger and reduced, for smooth lines
    image = Image.new("RGB", (width * k, height * k), "white")
    draw = ImageDraw.Draw(image)
    left, top, right, bottom = 60 * k, 72 * k, (width - 15) * k, (height - 50) * k
    small = ImageFont.load_default(13 * k)
    for i in range(5):
        x, y = left + (right - left) * i / 4, bottom - (bottom - top) * i / 4
        draw.line((x, top, x, bottom), fill="#ddd", width=k)
        draw.line((left, y, right, y), fill="#ddd", width=k)
        draw.text((x, bottom + 14 * k), f"{i / 4:g}", font=small, fill="#444", anchor="mm")
        draw.text((left - 8 * k, y), f"{i / 4:g}", font=small, fill="#444", anchor="rm")
    draw.text((left, 16 * k), title, font=ImageFont.load_default(17 * k), fill="black", anchor="lm")
    draw.text(((left + right) / 2, (height - 14) * k), "brightness before", font=small, fill="#444", anchor="mm")
    for i, (name, function) in enumerate(curves):
        color = ("#d1495b", "#00798c", "#edae49")[i]
        points = [(left + (right - left) * x, bottom - (bottom - top) * function(x)) for x in np.linspace(0, 1, 500)]
        draw.line(points, fill=color, width=3 * k, joint="curve")
        x = left + i * 165 * k
        draw.line((x, 46 * k, x + 25 * k, 46 * k), fill=color, width=4 * k)
        draw.text((x + 32 * k, 46 * k), name, font=ImageFont.load_default(14 * k), fill="black", anchor="lm")
    return image.resize((width, height), Image.LANCZOS)


def arcsinh(beta):
    return lambda x: math.asinh(beta * x) / math.asinh(beta)


def ghs(d, b):
    def core(x):
        return math.asinh(d * math.sinh(b * x)) / b
    return lambda x: core(x) / core(1)


def sigmoid(midpoint, strength):
    def apply(x):
        a, b = (x / midpoint) ** strength, ((1 - x) / (1 - midpoint)) ** strength
        return a / (a + b)
    return apply


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--out", type=Path, default=ROOT / "docs" / "images")
    parser.add_argument("--crops", action="store_true", help="only create tools/enhance/*.tif from the full stacks")
    parser.add_argument("--astro", type=Path, default=Path("E:/Astro"))
    args = parser.parse_args()
    if args.crops:
        return create_crops(args.astro)
    if not PROGRAM.exists():
        raise SystemExit("Run ./gradlew installDist first")

    with tempfile.TemporaryDirectory() as work, ThreadPoolExecutor(3) as executor:
        results = dict(zip(BRANCHES, executor.map(lambda name: process(Path(work), name), BRANCHES)))

    def row(source, panels, columns=3, with_histogram=True):
        return grid([panel(results[source][p[0]], p[1], p[2] if len(p) > 2 else None, with_histogram) for p in panels], columns)

    core = (160, 160, 200)
    photos = {
        "whitebalance": row("galaxy", [("wb_none", "Without white balance"), ("wb_global", "type: Global"),
                                       ("wb_stars", "removeBackground + type: Stars")]),
        "stretches": row("galaxy", [("linear", "Linear (no stretch)"), ("auto", "autoStretch"), ("arcsinh", "black point + arcsinh"),
                                    ("ghs", "black point + GHS"), ("sigmoid", "autoStretch + sigmoid"), ("target", "targetStretch")]),
        "removebackground": row("gradient", [("none", "Original"), ("degree2", "Polynomial, degree: 2"),
                                             ("degree4", "Polynomial, degree: 4")], with_histogram=False),
        "saturation": row("narrowband", [("recorded", "factor: 1.0 (unchanged)"), ("saturation15", "factor: 1.5"),
                                         ("saturation3", "factor: 3.0")]),
        "palettes": row("narrowband", [("recorded", "As recorded (Ha + OIII filter)"), ("sho", "remapChannels: synthetic SHO"),
                                       ("sho_green", "SHO + removeGreenNoise")]),
        "noise": row("noise", [("none", "Original (9 frames)"), ("reduce", "reduceNoise"), ("tgv", "tgvDenoise")],
                     with_histogram=False),
        "sharpening": row("detail", [("none", "Original"), ("sharpen", "sharpen"), ("unsharp", "unsharpMask"),
                                     ("deconvolve", "deconvolve"), ("deconvolve_default", "deconvolve, defaults"),
                                     ("unsharp_strong", "unsharpMask, too strong")], with_histogram=False),
        "hdr": row("core", [("auto", "autoStretch"), ("auto", "autoStretch, core", core), ("gamma135", "highDynamicRange"),
                            ("gamma135", "highDynamicRange, core", core)], 2, False),
        "finalgamma": row("core", [("gamma1", "finalGamma: 1.0"), ("gamma135", "finalGamma: 1.35"), ("gamma2", "finalGamma: 2.0")]),
    }
    curves = {
        "curves_stretch": [plot("arcsinh", [(f"beta: {b}", arcsinh(b)) for b in (5, 50, 500)]),
                           plot("generalizedHyperbolicStretch (b: 8, SP: 0)", [(f"D: {d}", ghs(d, 8)) for d in (1, 10, 100)])],
        "curves_sigmoid": [plot("sigmoid, strength: 2", [(f"midpoint: {m}", sigmoid(m, 2)) for m in (0.2, 0.5, 0.8)]),
                           plot("sigmoid, midpoint: 0.5", [(f"strength: {s}", sigmoid(0.5, s)) for s in (1, 2, 5)])],
    }
    for name, image in photos.items():
        image.save(args.out / f"enhance_{name}.jpg", quality=85, optimize=True, progressive=True)
    for name, images in curves.items():
        grid(images, 2).quantize(64).save(args.out / f"enhance_{name}.png", optimize=True)


if __name__ == "__main__":
    main()
