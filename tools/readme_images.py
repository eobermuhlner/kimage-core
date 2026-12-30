#!/usr/bin/env python3
"""Creates the photos of the README (docs/images/readme_*.jpg) from processed image sets.

The image sets are too big for git, so this only works where they are available:

    python tools/readme_images.py [--astro E:/Astro] [--out docs/images]
    python tools/readme_images.py --starless <scratch directory>    # only the starless images

It only reads the image sets. Process them with the current version first, then update
the version in the captions of README.md. Needs numpy, tifffile and Pillow.
"""
import argparse
from pathlib import Path

import numpy as np
import tifffile
from PIL import Image, ImageDraw, ImageFont

HELIX = "2023-10-11 NGC7293 M42 Quattro150P/NGC7293/astro-process"
EAGLE = "2024-08-10 M16/2024-08-05 M16 60s/astro-process"
MARKARIAN = "2026-04-22 Markarians Chain/Markarians Chain/astro-process"

ENHANCE_CROP = 100  # the crop step of the workflow: offset between stacked and output pixels
GAP = 6


def find(directory, pattern):
    files = sorted(directory.glob(pattern))
    if len(files) != 1:
        raise SystemExit(f"Expected exactly one {pattern} in {directory}, found {len(files)}")
    return files[0]


def read(path):
    """Reads a 16 bit RGB TIFF as floats in the range 0 to 1."""
    data = tifffile.imread(path)
    if data.dtype != np.uint16 or data.ndim != 3 or data.shape[2] != 3:
        raise SystemExit(f"Not a 16 bit RGB image: {path} {data.dtype} {data.shape}")
    return data.astype(np.float32) / 65535


def crop(data, center_x, center_y, width, height):
    x, y = center_x - width // 2, center_y - height // 2
    result = data[y:y + height, x:x + width]
    if x < 0 or y < 0 or result.shape[:2] != (height, width):
        raise SystemExit("Crop is outside of the image")
    return result


def to_image(data, size):
    image = Image.fromarray((np.clip(data, 0, 1) * 255 + 0.5).astype(np.uint8))
    return image.resize(size, Image.LANCZOS)


def label(image, text):
    draw = ImageDraw.Draw(image)
    draw.text((12, 8), text, font=ImageFont.load_default(20), fill="white", stroke_width=2, stroke_fill="black")
    return image


def grid(images, columns):
    width, height = images[0].size
    rows = -(-len(images) // columns)
    sheet = Image.new("RGB", (columns * (width + GAP) - GAP, rows * (height + GAP) - GAP), "white")
    for i, image in enumerate(images):
        sheet.paste(image, (i % columns * (width + GAP), i // columns * (height + GAP)))
    return sheet


def hero(astro):
    data = read(find(astro / HELIX / "output", "*_SynLRGB_Full.tif"))
    return to_image(crop(data, 1276, 1213, 1600, 900), (1200, 675))


def stages(astro):
    base = astro / EAGLE
    stacked = read(find(base / "stacked", "*_stacked_149.tif"))
    single = read(find(base / "aligned", "*_0001.tif"))
    final = read(find(base / "output", "*_SynLRGB_Full.tif"))

    # Same stretch for both, measured on the stack: the visible difference is the noise.
    # Only the sky level is measured per image, because the sky brightness changes during the night.
    sky = np.median(stacked, axis=(0, 1))
    white = np.percentile(stacked - sky, 99.7)

    def stretch(data):
        level = (data - np.median(data, axis=(0, 1))) / white
        return np.clip(level * 0.9 + 0.1, 0, 1) ** 0.6

    x, y, size = 1430, 1343, 900
    offset = ENHANCE_CROP
    panels = [
        (stretch(single), offset, "1 frame (60 s)"),
        (stretch(stacked), offset, "149 frames stacked"),
        (final, 0, "Enhanced"),
    ]
    return grid([label(to_image(crop(d, x + o, y + o, size, size), (440, 440)), t) for d, o, t in panels], 3)


def variants(astro):
    names = ["RGB", "SynLRGB_Full", "Luminance Driven", "CinematicNebula", "DustEnhancement", "OpponentColor"]
    output = astro / EAGLE / "output"
    return grid([label(to_image(crop(read(find(output, f"*_{n}.tif")), 1430, 1343, 1500, 1500), (400, 400)), n)
                 for n in names], 3)


def annotated(astro):
    image = Image.open(find(astro / MARKARIAN / "annotated", "*__RGB.jpg")).convert("RGB")
    return image.resize((1000, round(image.height * 1000 / image.width)), Image.LANCZOS)


def star_separation(starless):
    base = starless / "astro-process"
    panels = [
        (base / "output" / "together.tif", "1. Without separation"),
        (base / "output" / "starless.tif", "2. Starless"),
        (base / "enhanced" / "registry" / "stars.tif", "3. Stars"),
        (base / "output" / "recombined.tif", "4. Recombined"),
    ]
    return grid([label(to_image(crop(read(p), 1430, 1343, 900, 900), (600, 600)), t) for p, t in panels], 2)


def star_removal(starless):
    output = starless / "astro-process" / "output"
    panels = [("original", "Original"), ("removestars", "removeStars"), ("starnet", "extractStars (StarNet)")]
    return grid([label(to_image(crop(read(output / f"compare_{n}.tif"), 400, 400, 600, 600), (440, 440)), t)
                 for n, t in panels], 3)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--astro", type=Path, default=Path("E:/Astro"))
    parser.add_argument("--starless", type=Path, help="scratch directory processed with tools/readme/starless.yaml")
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parent.parent / "docs" / "images")
    args = parser.parse_args()
    jobs = [(create, args.astro) for create in (hero, stages, variants, annotated)]
    if args.starless:
        jobs = [(create, args.starless) for create in (star_separation, star_removal)]
    for create, source in jobs:
        path = args.out / f"readme_{create.__name__}.jpg"
        create(source).save(path, quality=85, optimize=True, progressive=True)
        print(f"{path} {path.stat().st_size // 1024} KB")


if __name__ == "__main__":
    main()
