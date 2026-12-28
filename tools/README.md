# Tools

## generate_ngc_csv.py

Regenerates `src/main/resources/NGC.csv` (deep sky catalog used for annotation).

Sources:
- OpenNGC `NGC.csv` and `addendum.csv` (https://github.com/mattiaverga/OpenNGC, CC-BY-SA-4.0)
- `data/legacy-m31-clusters.csv`: the 288 `M31 BOL nn` globular clusters of the previous catalog

Regenerate:

    mkdir openngc
    curl -o openngc/NGC.csv https://raw.githubusercontent.com/mattiaverga/OpenNGC/master/database_files/NGC.csv
    curl -o openngc/addendum.csv https://raw.githubusercontent.com/mattiaverga/OpenNGC/master/database_files/addendum.csv
    python -I tools/generate_ngc_csv.py openngc

Objects without a position (non-existent objects) are skipped.
