"""Sign Eyeotcco's release descriptor using an owner-held key. Never publish the key."""
from pathlib import Path
import argparse
import base64
import hashlib
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding
import _msi

UPGRADE = "{38CF098F-1B91-48FD-B01D-3CD7303DF87F}"

def describe(msi, key_path):
    # Every currently deployed stable updater must accept the descriptor. Full
    # offline installers may be larger, but cannot enter this automatic feed.
    if msi.stat().st_size > 512 * 1024 * 1024:
        raise ValueError("Automatic-update MSI exceeds the legacy 512 MiB limit; use external-media packaging")
    db = _msi.OpenDatabase(str(msi.resolve()), _msi.MSIDBOPEN_READONLY)
    def prop(name):
        view=db.OpenView("SELECT `Value` FROM `Property` WHERE `Property`='"+name+"'")
        view.Execute(None)
        return view.Fetch().GetString(1)
    if prop("UpgradeCode")!=UPGRADE or prop("Manufacturer")!="Eyeotcco":
        raise ValueError("Not an Eyeotcco release")
    key=serialization.load_pem_private_key(key_path.read_bytes(),password=None)
    body=("Eyeotcco/x64/stable/1\n"+prop("ProductVersion")+"\n"+str(msi.stat().st_size)+"\n"+
          hashlib.sha256(msi.read_bytes()).hexdigest()+"\n").encode("ascii")
    signature=key.sign(body,padding.PKCS1v15(),hashes.SHA256())
    return body+base64.b64encode(signature)+b"\n"

if __name__=="__main__":
    p=argparse.ArgumentParser()
    for name in ("msi","private_key","manifest"):p.add_argument(name,type=Path)
    args=p.parse_args()
    args.manifest.write_bytes(describe(args.msi,args.private_key))
