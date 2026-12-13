#!/usr/bin/env python3

from pathlib import Path
import hashlib
import sys
import urllib.request

assets = Path(sys.argv[1]) / 'app/src/full/assets/models'
assets.mkdir(parents=True, exist_ok=True)

models = {
    'en.tzf': '3316a3f320c1335b88b9e6707e954b1a3ec184cb8b24d55f14cbe6ab2dd467ed',
    'silero_vad.onnx': '1a153a22f4509e292a94e67d6f9b85e8deb25b4988682b7e174c65279d8788e3',
    'tinylid.bin': '36d47bdbbb0280e9eb2c73342445dd6b89707ee768d3edd32b5c07275698fd27',
}

for name, digest in models.items():
    dest = assets / name

    if not dest.exists() or hashlib.sha256(dest.read_bytes()).hexdigest() != digest:
        urllib.request.urlretrieve(
            'https://github.com/ampl0/tinyasr/releases/download/v2.1/' + name,
            dest
        )

    if hashlib.sha256(dest.read_bytes()).hexdigest() != digest:
        raise RuntimeError('Checksum mismatch: ' + name)

    print('Verified', name)

for path in assets.glob('*.tzf'):
    if path.name not in models:
        path.unlink()
        print('Removed', path.name)
