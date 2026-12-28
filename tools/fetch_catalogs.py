#!/usr/bin/env python3
"""Downloads the source catalogs of src/main/resources/NGC.csv into a directory.

Usage: python -I tools/fetch_catalogs.py <target dir>

- OpenNGC NGC.csv and addendum.csv (GitHub, CC-BY-SA-4.0)
- HEASARC tables ldn, lbn, hiiregion, globclust, m31rbcgc, openclust, refnebulae, snrgreen, hcg
  (TAP service of NASA HEASARC; the tables originate from VizieR / the original authors),
  converted to CSV files with the column names of HEASARC.

Needs the python package astropy for the VOTable conversion.
See tools/README.md.
"""
import csv
import os
import sys
import urllib.parse
import urllib.request

OPENNGC = 'https://raw.githubusercontent.com/mattiaverga/OpenNGC/master/database_files/'
HEASARC_TAP = 'https://heasarc.gsfc.nasa.gov/xamin/vo/tap/sync'
HEASARC_TABLES = ['ldn', 'lbn', 'hiiregion', 'globclust', 'm31rbcgc', 'openclust', 'refnebulae', 'snrgreen', 'hcg']


def download(url, target, data=None):
    request = urllib.request.Request(url, data=data, headers={'User-Agent': 'kimage-catalog-fetch'})
    with urllib.request.urlopen(request, timeout=300) as response, open(target, 'wb') as f:
        f.write(response.read())


def main():
    from astropy.io.votable import parse_single_table
    target = sys.argv[1]
    os.makedirs(target, exist_ok=True)
    for name in ('NGC.csv', 'addendum.csv'):
        download(OPENNGC + name, os.path.join(target, name))
    for table in HEASARC_TABLES:
        votable = os.path.join(target, table + '.vot')
        query = urllib.parse.urlencode({
            'QUERY': 'SELECT * FROM ' + table, 'REQUEST': 'doQuery', 'LANG': 'ADQL',
            'FORMAT': 'votable', 'MAXREC': '200000'}).encode()
        download(HEASARC_TAP, votable, query)
        data = parse_single_table(votable).to_table()
        with open(os.path.join(target, table + '.csv'), 'w', encoding='utf-8', newline='') as f:
            writer = csv.writer(f)
            writer.writerow(data.colnames)
            for row in data:
                writer.writerow(['' if (value is None or str(value) == '--') else str(value).strip() for value in row])
        os.remove(votable)
        print('%s: %d rows' % (table, len(data)))


if __name__ == '__main__':
    main()
