#!/usr/bin/env python3
"""Generates src/main/resources/NGC.csv from OpenNGC (https://github.com/mattiaverga/OpenNGC, CC-BY-SA-4.0)
and supplementary catalogs from HEASARC.

Usage: python -I tools/generate_ngc_csv.py <catalog dir> [output file]

The catalog directory is created by tools/fetch_catalogs.py. It contains NGC.csv and addendum.csv of OpenNGC and
the HEASARC tables (Lynds dark nebulae, Lynds bright nebulae, Sharpless, van den Bergh, Green SNRs, open clusters,
Harris globular clusters, M31 clusters, Hickson compact groups).

Merge rules:
- OpenNGC rows come first and always win (Messier, NGC and IC names keep their meaning).
- A supplementary object that is already in the catalog (same kind of object closer than a size dependent
  distance) is not added again, its name is appended to the common names of the existing row instead.
- tools/data/legacy-m31-clusters.csv (M31 clusters of the Bologna catalogue, no longer part of OpenNGC) is appended.
- tools/data/overrides.csv replaces fields of single rows (only the non-empty fields).

See tools/README.md.

Output columns (no header, separated by ';'):
  name;type;ra (degrees);dec (degrees);V magnitude;Messier number;common names;major axis (arcmin);minor axis (arcmin);position angle
"""
import csv
import math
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


NEBULA = {'HII', 'EmN', 'Neb', 'RfN', 'Cl+N', 'DrkN', 'SNR', 'PN'}
CLUSTER = {'OCl', 'GCl', 'Cl+N', '*Ass'}
GALAXY = {'G', 'GPair', 'GTrpl', 'GGroup'}


def kind(object_type):
    for name, group in (('nebula', NEBULA), ('cluster', CLUSTER), ('galaxy', GALAXY)):
        if object_type in group:
            return name
    return object_type


def read_csv(directory, name):
    with open(os.path.join(directory, name + '.csv'), encoding='utf-8', newline='') as f:
        return list(csv.DictReader(f))


def optional_float(text):
    try:
        return float(text)
    except (TypeError, ValueError):
        return None


class Entry:
    def __init__(self, name, type, ra, dec, mag=None, messier='', common='', major=None, minor=None, angle=''):
        self.name = name
        self.type = type
        self.ra = ra
        self.dec = dec
        self.mag = mag
        self.messier = messier
        self.common = common
        self.major = major
        self.minor = minor
        self.angle = angle

    def line(self):
        def num(value, digits):
            return '' if value is None else ('%.' + str(digits) + 'f') % value
        return ';'.join([self.name, self.type, repr(round(self.ra, 10)), repr(round(self.dec, 10)), num(self.mag, 2),
                         self.messier, self.common, num(self.major, 2), num(self.minor, 2), self.angle])

    @staticmethod
    def parse(line):
        f = line.split(';')
        return Entry(f[0], f[1], float(f[2]), float(f[3]), optional_float(f[4]), f[5], f[6],
                     optional_float(f[7]), optional_float(f[8]), f[9] if len(f) > 9 else '')


class Index:
    """Grid index of the catalog entries for the duplicate search (cells of 1 degree)."""

    def __init__(self):
        self.cells = {}

    def add(self, entry):
        self.cells.setdefault((int(entry.ra), int(entry.dec)), []).append(entry)

    def find(self, ra, dec, radius_arcmin, accept):
        radius = radius_arcmin / 60.0
        reach = int(radius) + 1
        cos_dec = max(math.cos(math.radians(dec)), 0.05)
        ra_reach = min(int(radius / cos_dec) + 1, 180)
        best = None
        best_distance = None
        for dd in range(-reach, reach + 1):
            for dr in range(-ra_reach, ra_reach + 1):
                for entry in self.cells.get(((int(ra) + dr) % 360, int(dec) + dd), []):
                    if not accept(entry):
                        continue
                    d_ra = (entry.ra - ra + 180) % 360 - 180
                    distance = math.hypot(d_ra * cos_dec, entry.dec - dec)
                    if distance <= radius and (best is None or distance < best_distance):
                        best = entry
                        best_distance = distance
        return best


def normalized(name):
    """'NGC 1976' and 'NGC1976' and 'NGC0224' and 'NGC 224' are the same name."""
    return re.sub(r'(?<=[A-Z])0+(?=\d)', '', re.sub(r'\s+', '', name).upper())


def add_alias(entry, alias):
    aliases = [a for a in entry.common.split(',') if a]
    known = {normalized(a) for a in aliases} | {normalized(entry.name)}
    if alias and normalized(alias) not in known:
        aliases.append(alias)
        entry.common = ','.join(aliases)


def merge(entries, index, candidates, stats):
    """Adds the candidates that are not yet in the catalog, the other ones become an alias."""
    for candidate in candidates:
        size = max(candidate.major or 0.0, candidate.minor or 0.0)
        radius = max(2.0, 0.15 * size) if candidate.type not in ('GCl', 'GGroup') else max(2.0, 0.1 * size)
        wanted = kind(candidate.type)
        existing = index.find(candidate.ra, candidate.dec, radius,
                              lambda e: e.type not in ('Dup', 'NonEx') and kind(e.type) == wanted)
        if existing is None:
            entries.append(candidate)
            index.add(candidate)
            stats[candidate.type] = stats.get(candidate.type, 0) + 1
        else:
            add_alias(existing, candidate.name)
            for alias in candidate.common.split(','):
                add_alias(existing, alias)


def sharpless(directory):
    for row in read_csv(directory, 'hiiregion'):
        number = row['name'].replace('S', '').strip()
        diameter = optional_float(row['diameter'])
        yield Entry('Sh2-' + number, 'HII', float(row['ra']), float(row['dec']), None, '', '', diameter, diameter)


def lynds_dark(directory):
    for row in read_csv(directory, 'ldn'):
        area = optional_float(row['cloud_area'])
        diameter = 2 * math.sqrt(area / math.pi) * 60 if area else None
        common = ','.join('Barnard ' + b for b in row['barnard_ids'].split())
        yield Entry(row['name'], 'DrkN', float(row['ra']), float(row['dec']), None, '', common, diameter, diameter)


def lynds_bright(directory):
    for row in read_csv(directory, 'lbn'):
        alias = row['alt_name'].strip()
        alias = re.sub(r'^S\s*(\d+)$', r'Sh2-\1', alias)
        yield Entry(row['name'], 'Neb', float(row['ra']), float(row['dec']), None, '', alias,
                    optional_float(row['large_dimension']), optional_float(row['small_dimension']))


def van_den_bergh(directory):
    for row in read_csv(directory, 'refnebulae'):
        vdb = row['vdb_name'].strip()
        if not vdb:
            continue
        name = 'vdB ' + re.sub(r'(?i)^vdb\s*', '', vdb)
        yield Entry(name, 'RfN', float(row['ra']), float(row['dec']), None, '', row['ngc_ic_names'].strip().replace(' ', ''))


def supernova_remnants(directory):
    for row in read_csv(directory, 'snrgreen'):
        major = optional_float(row['major_diameter'])
        minor = optional_float(row['minor_diameter']) or major
        common = ','.join(a.strip() for a in row['alt_names'].split(',') if a.strip())
        yield Entry(row['name'], 'SNR', float(row['ra']), float(row['dec']), None, '', common, major, minor)


def open_clusters(directory):
    for row in read_csv(directory, 'openclust'):
        diameter = optional_float(row['apparent_diameter'])
        yield Entry(row['name'], 'OCl', float(row['ra']), float(row['dec']), None, '', '', diameter, diameter)


def globular_clusters(directory):
    for row in read_csv(directory, 'globclust'):
        radius = optional_float(row['half_light_radius'])
        diameter = 2 * radius if radius else None
        name = re.sub(r'\s+', ' ', row['name']).strip()
        yield Entry(name, 'GCl', float(row['ra']), float(row['dec']), optional_float(row['vmag']), '',
                    row['alt_name'].strip(), diameter, diameter)


def compact_groups(directory):
    for row in read_csv(directory, 'hcg'):
        size = optional_float(row['angular_size'])
        yield Entry(row['name'], 'GGroup', float(row['ra']), float(row['dec']), optional_float(row['tot_mag_group']), '', '', size, size)


def m31_clusters(directory, entries):
    """Confirmed M31 clusters (Revised Bologna Catalogue V.5) brighter than V=16.5 that are not yet in the catalog."""
    known = Index()
    for entry in entries:
        if entry.name.startswith('M31 '):
            known.add(entry)
    for row in read_csv(directory, 'm31rbcgc'):
        mag = optional_float(row['vmag'])
        if row['confirmation_flag'] != '1' or mag is None or mag > 16.5:
            continue
        ra, dec = float(row['ra']), float(row['dec'])
        if known.find(ra, dec, 5.0 / 60.0, lambda e: True) is not None:
            continue
        common = row['alt_name'].strip() if row['alt_name'].strip() != row['name'] else ''
        if row['name'] == 'G001':
            common = 'Mayall II,G1'
        yield Entry('M31 ' + row['name'], 'GCl', ra, dec, mag, '', common)


def apply_overrides(entries, path):
    if not os.path.exists(path):
        return
    by_name = {e.name: e for e in entries}
    with open(path, encoding='utf-8', newline='') as f:
        for row in csv.DictReader((l for l in f if not l.startswith('#')), delimiter=';'):
            entry = by_name[row['name']]
            for field in ('type', 'common', 'angle'):
                if row[field]:
                    setattr(entry, field, row[field])
            for field in ('mag', 'major', 'minor'):
                if row[field]:
                    setattr(entry, field, float(row[field]))


def main():
    source = sys.argv[1]
    target = sys.argv[2] if len(sys.argv) > 2 else os.path.join(os.path.dirname(__file__), '..', 'src', 'main', 'resources', 'NGC.csv')
    here = os.path.dirname(__file__)
    entries = []
    skipped = 0
    for filename in ('NGC.csv', 'addendum.csv'):
        with open(os.path.join(source, filename), encoding='utf-8', newline='') as f:
            for row in csv.DictReader(f, delimiter=';'):
                if not row['RA'] or not row['Dec']:
                    skipped += 1
                    continue
                entries.append(Entry.parse(convert(row)))
    with open(os.path.join(here, 'data', 'legacy-m31-clusters.csv'), encoding='utf-8') as f:
        entries.extend(Entry.parse(line.rstrip('\r\n')) for line in f if line.strip())

    index = Index()
    for entry in entries:
        index.add(entry)
    stats = {}
    merge(entries, index, sharpless(source), stats)
    merge(entries, index, van_den_bergh(source), stats)
    merge(entries, index, lynds_bright(source), stats)
    merge(entries, index, lynds_dark(source), stats)
    merge(entries, index, supernova_remnants(source), stats)
    merge(entries, index, globular_clusters(source), stats)
    merge(entries, index, open_clusters(source), stats)
    merge(entries, index, compact_groups(source), stats)
    for cluster in list(m31_clusters(source, entries)):
        entries.append(cluster)
        stats['M31 cluster'] = stats.get('M31 cluster', 0) + 1
    apply_overrides(entries, os.path.join(here, 'data', 'overrides.csv'))

    with open(target, 'w', encoding='utf-8', newline='') as f:
        f.write('\n'.join(e.line() for e in entries) + '\n')
    print('%d objects written to %s (%d without position skipped)' % (len(entries), target, skipped))
    print('added from the supplementary catalogs: %s' % stats)


if __name__ == '__main__':
    main()
