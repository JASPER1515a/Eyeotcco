"""Authenticate each update descriptor against the installed channel and release."""
import argparse
import base64
import hashlib
import json
from pathlib import Path
import subprocess
import tempfile
import re
import xml.etree.ElementTree as ET

TARGETS = (('x64.msi','x64','latest.txt'),
           ('macOS-arm64.zip','macos/arm64','latest-macos-arm64.txt'),
           ('macOS-x86_64.zip','macos/x86_64','latest-macos-x86_64.txt'))

def verify(data, folder, version, uploaded):
    tag = 'v' + version
    if data['tag_name'] != tag or data['draft'] or data['body'].replace('\r','').strip() != Path('RELEASE.md').read_text(encoding='utf-8').strip():
        raise ValueError('Check the tag, release state and release notes')
    origin = 'https://github.com/JASPER1515a/Eyeotcco/releases/download/' + tag + '/'
    def find(name):
        asset, = [a for a in data['assets'] if a['name'] == name]
        if asset['state'] != 'uploaded' or asset['browser_download_url'] != origin + name:
            raise ValueError('Unexpected release URL or state')
        if not 0 < asset['size'] <= 512 * 1024**2 or not re.fullmatch('sha256:[a-f0-9]{64}', asset['digest']):
            raise ValueError('Invalid asset size or digest')
        return asset
    key = Path('packaging/macos/update-public.der')
    public = ET.fromstring(re.search('<RSAKeyValue>.*?</RSAKeyValue>', Path('packaging/Channel.cs').read_text())[0])
    for field in ['Modulus', 'Exponent']:
        if base64.b64decode(public.findtext(field), validate=True) not in key.read_bytes():
            raise ValueError('Inconsistent public keys')
    with tempfile.TemporaryDirectory() as temp:
        sig = Path(temp) / 'signature'
        for suffix, arch, name in TARGETS:
            a = find(f'Eyeotcco-{version}-' + suffix)
            feed = (folder / name).read_bytes()
            body = f"Eyeotcco/{arch}/stable/1\n{version}\n{a['size']}\n{a['digest'][7:]}\n".encode('ascii')
            signature = base64.b64decode(feed[len(body):-1], validate=True)
            if feed != body + base64.b64encode(signature) + b'\n':
                raise ValueError('Incorrect channel or payload for ' + name)
            sig.write_bytes(signature)
            subprocess.run(['openssl','dgst','-sha256','-keyform','DER','-verify',str(key),'-signature',str(sig)],
                           input=body, check=True)
            if uploaded:
                descriptor = find(name)
                if descriptor['size'] != len(feed) or descriptor['digest'] != 'sha256:' + hashlib.sha256(feed).hexdigest():
                    raise ValueError('Uploaded file changed for ' + name)
            print('Verified', name, a['name'], a['digest'])

if __name__ == '__main__':
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument('release_json', type=Path)
    cli.add_argument('folder', type=Path)
    cli.add_argument('--uploaded',action='store_true')
    args = cli.parse_args()
    verify(json.loads(args.release_json.read_text(encoding='utf-8')), args.folder, Path('VERSION').read_text().strip(), args.uploaded)
