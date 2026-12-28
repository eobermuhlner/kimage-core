#!/usr/bin/env python3
"""Generates src/main/resources/NGC.csv from OpenNGC (https://github.com/mattiaverga/OpenNGC, CC-BY-SA-4.0).

Usage: python tools/generate_ngc_csv.py <OpenNGC database_files dir> [output file]

The input directory must contain NGC.csv and addendum.csv of OpenNGC. The legacy rows in
tools/data/legacy-m31-clusters.csv (the M31 clusters of the Bologna catalogue, no longer part of OpenNGC)
are appended unchanged. See tools/README.md.

Output columns (no header, separated by ';'):
  name;type;ra (degrees);dec (degrees);V magnitude;Messier number;common names;major axis (arcmin);minor axis (arcmin);position angle
"""
import csv
import os
import re
import sys


def sexagesimal(text, hours):
    """Converts 'HH:MM:SS.s' (hours) or '+DD:MM:SS.s' (degrees) to decimal degrees.

    The sign applies to the whole value, also when the degrees are 0 ('-00:24:54.8')."""
    match = re.fullmatch(r'([+-]?)(\d+):(\d+):(\d+(?:\.\d+)?)', text.strip())
    if not match:
        raise ValueError('Not a sexagesimal value: %r' % text)
    sign = -1.0 if match.group(1) == '-' else 1.0
    value = int(match.group(2)) + int(match.group(3)) / 60.0 + float(match.group(4)) / 3600.0
    return sign * value * (15.0 if hours else 1.0)


def number(text, digits=2):
    return '' if text == '' else ('%.' + str(digits) + 'f') % float(text)


def convert(row):
    ra = sexagesimal(row['RA'], hours=True)
    dec = sexagesimal(row['Dec'], hours=False)
    return ';'.join([
        row['Name'], row['Type'], repr(round(ra, 10)), repr(round(dec, 10)),
        number(row['V-Mag']), row['M'], row['Common names'],
        number(row['MajAx']), number(row['MinAx']), row['PosAng'],
    ])


def main():
    source = sys.argv[1]
    target = sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'NGC.csv')
    lines = []
    skipped = 0
    for filename in ('NGC.csv', 'addendum.csv'):
        with open(os.path.join(source, filename), encoding='utf-8', newline='') as f:
            for row in csv.DictReader(f, delimiter=';'):
                if not row['RA'] or not row['Dec']:
                    skipped += 1
                    continue
                lines.append(convert(row))
    legacy = os.path.join(os.path.dirname(__file__), 'data', 'legacy-m31-clusters.csv')
    with open(legacy, encoding='utf-8') as f:
        lines.extend(line.rstrip('\r\n') for line in f if line.strip())
    with open(target, 'w', encoding='utf-8', newline='') as f:
        f.write('\n'.join(lines) + '\n')
    print('%d objects written to %s (%d without position skipped)' % (len(lines), target, skipped))


if __name__ == '__main__':
    main()
