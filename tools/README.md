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

## Photos of the README (`docs/images/readme_*.jpg`)

    pip install numpy tifffile Pillow
    python tools/readme_images.py --astro E:/Astro

Needs the processed image sets, which are too big for git. Only regenerate the photos when the output changes visibly
(every version stays in the git history) and update the version in the captions of `README.md`.
