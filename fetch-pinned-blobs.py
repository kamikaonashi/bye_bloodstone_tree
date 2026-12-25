#!/usr/bin/env python3
#
# SPDX-License-Identifier: Apache-2.0
#
"""Put the pinned blobs of proprietary-files.txt into vendor/xiaomi/bloodstone.

The Adreno, display and peripheral manager blobs come from Motorola's SM6375
devices, not from Xiaomi firmware, so no single dump has every file of the
list. Run this once before extract-files.py: extract-files.py keeps pinned
files that are already in the vendor tree with the right hash.

  ./fetch-pinned-blobs.py            download at the commit below
  ./fetch-pinned-blobs.py <checkout> take them from a local clone
"""

import hashlib
import os
import sys
import urllib.request

REPO = 'Motorola-Sedona61/proprietary_vendor_motorola_sm6375-common'
COMMIT = '3d98b42b35373dd1dd750a5b705d7f1a25e3b881'

HERE = os.path.dirname(os.path.realpath(__file__))
VENDOR = os.path.normpath(
    os.path.join(HERE, '../../../vendor/xiaomi/bloodstone/proprietary')
)


def read_pinned():
    with open(os.path.join(HERE, 'proprietary-files.txt')) as f:
        for line in f:
            line = line.strip().lstrip('-')
            if not line or line.startswith('#') or '|' not in line:
                continue
            spec, *hashes = line.split('|')
            yield spec.split(';')[0].split(':')[-1], hashes


def read_source(local, path):
    if local:
        with open(os.path.join(local, 'proprietary', path), 'rb') as f:
            return f.read()
    url = f'https://raw.githubusercontent.com/{REPO}/{COMMIT}/proprietary/{path}'
    with urllib.request.urlopen(url, timeout=60) as r:
        return r.read()


def main():
    local = sys.argv[1] if len(sys.argv) > 1 else None
    left = []
    count = 0
    for path, hashes in read_pinned():
        dst = os.path.join(VENDOR, path)
        if os.path.isfile(dst):
            with open(dst, 'rb') as f:
                if hashlib.sha1(f.read()).hexdigest() in hashes:
                    count += 1
                    continue
        try:
            data = read_source(local, path)
        except OSError:
            data = None
        if data is None or hashlib.sha1(data).hexdigest() not in hashes:
            left.append(path)
            continue
        os.makedirs(os.path.dirname(dst), exist_ok=True)
        with open(dst, 'wb') as f:
            f.write(data)
        count += 1

    print(f'{count} pinned blobs in place')
    if left:
        print('not in the Motorola tree, extract-files.py takes them from the dump:')
        for path in left:
            print(f'  {path}')


if __name__ == '__main__':
    main()
