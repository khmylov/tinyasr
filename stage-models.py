#!/usr/bin/env python3
"""Download and verify the same model assets listed in upstream v2.1."""
from pathlib import Path
import hashlib, sys, urllib.request
assets = Path(sys.argv[1]) / 'app/src/full/assets/models'
assets.mkdir(parents=True, exist_ok=True)
models = {
'en.tzf':'3316a3f320c1335b88b9e6707e954b1a3ec184cb8b24d55f14cbe6ab2dd467ed',
'es.tzf':'98d3abe71079ee4362ec616306937c6b06142e060aad32554ab7fa59a76d8e71',
'fa.tzf':'9611cbc97a151a205038d7dbb8062d1ad0c7844084706cd4eed804db2305422b',
'uz.tzf':'167e9a0e9ad389e6688bf7ac554d73c7e0c345c8df71b9c16fdf98d01748a563',
'km.tzf':'611c01616d7fe705c6e365fd4fd44b3077f30db12c169d287b1a6d54c193797b',
'silero_vad.onnx':'1a153a22f4509e292a94e67d6f9b85e8deb25b4988682b7e174c65279d8788e3',
'tinylid.bin':'36d47bdbbb0280e9eb2c73342445dd6b89707ee768d3edd32b5c07275698fd27',
}
for name, digest in models.items():
    dest = assets / name
    if not dest.exists() or hashlib.sha256(dest.read_bytes()).hexdigest() != digest:
        urllib.request.urlretrieve('https://github.com/ampl0/tinyasr/releases/download/v2.1/'+name, dest)
    if hashlib.sha256(dest.read_bytes()).hexdigest() != digest:
        raise RuntimeError('Checksum mismatch: '+name)
    print('Verified', name)
for name in ('en-fa.tzf','en-ru-uk.tzf'):
    (assets / name).unlink(missing_ok=True)
