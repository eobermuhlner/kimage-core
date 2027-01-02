# Tools

## Deep sky catalog (`src/main/resources/NGC.csv`)

Regenerate:

    pip install astropy                  # only for the download
    python -I tools/fetch_catalogs.py <catalog dir>
    python -I tools/generate_ngc_csv.py <catalog dir>

`fetch_catalogs.py` downloads
- OpenNGC `NGC.csv` and `addendum.csv` (https://github.com/mattiaverga/OpenNGC)
- the HEASARC tables `hiiregion` (Sharpless), `ldn`, `lbn`, `refnebulae` (van den Bergh), `snrgreen`, `openclust`,
  `globclust` (Harris), `m31rbcgc` (Revised Bologna Catalogue), `hcg` (Hickson)

`generate_ngc_csv.py` merges them (rules in its docstring) and writes `NGC.csv` without header, columns:
`name;type;ra (deg);dec (deg);V magnitude;Messier;common names;major axis (arcmin);minor axis (arcmin);position angle`.

Other inputs:
- `data/legacy-m31-clusters.csv`: the 288 `M31 BOL nn` clusters of the previous catalog (no longer in OpenNGC)
- `data/overrides.csv`: manual corrections of single rows (for example the size of NGC 206)

Sources and licences:
- OpenNGC: CC-BY-SA-4.0, Mattia Verga. `NGC.csv` is a derived work and must be shared under the same licence.
- HEASARC tables: public NASA service, data of the original catalogs (Sharpless 1959, Lynds 1962 and 1965,
  van den Bergh 1966, Green, Dias et al., Harris 1996/2010, Hickson 1982, Galleti et al. 2004).

## Comparison of stacks (`measure_stacks.py`)

Measures linear stacks of the same aligned frames, for example of different stacking settings:

    pip install numpy scipy tifffile
    python -I tools/measure_stacks.py <reference frame> <output.json> <name>=<stack.tif> ...

The first stack is the baseline of the `rel_*` values. The definitions are in the docstring of the script. The same input always
gives the same numbers.

## Images of the enhancement steps (`docs/images/enhance_*`)

    ./gradlew installDist
    pip install numpy tifffile Pillow
    python tools/enhance_images.py

Runs the program on the small linear crops in `tools/enhance/*.tif` (photos © Eric Obermühlner), so the full image sets are not needed.
It takes about half a minute. Only regenerate the images when the output changes visibly, and look at all of them before committing.
If settings in the script change, update the captions in `docs/enhancement-steps.md`.

## Photos of the README (`docs/images/readme_*.jpg`)

    pip install numpy tifffile Pillow
    python tools/readme_images.py --astro E:/Astro

Needs the processed image sets, which are too big for git. Only regenerate the photos when the output changes visibly
(every version stays in the git history) and update the version in the captions of `README.md` and `docs/variants-and-sources.md`.

The starless images (`readme_star_*.jpg`) are made from the stacked image of M16 and need StarNet++ (set its path in the configuration):

1. Create a scratch directory with `readme/starless.yaml` as `kimage-astro-process.yaml` and the `*_stacked_149.tif` and `.json`
   of the M16 session (see `EAGLE` in `readme_images.py`) in `astro-process/stacked`.
2. Run `kimage-astro-process process --from-stacked --gallery <scratch directory>/gallery` there (otherwise the images end up in your gallery).
3. Run `python tools/readme_images.py --starless <scratch directory>`.
