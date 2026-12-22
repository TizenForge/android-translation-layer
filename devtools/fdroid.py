"""Prints the lib.fdroid arguments of the newest version of each app that ATL can run. Run it with python3 -I.

fdroid.py [--repo <url>] [--fingerprint <sha256>] [--index <index-v2.json>] <package id>...

ATL runs Android 12 (API level 31) on 32-bit ARM, so a version must have a minSdkVersion of 31 or less and either no
native code or armeabi-v7a. The script reads entry.json from the signed entry.jar of the repository. It checks the JAR
signature with openssl and the SHA-256 of the signing certificate against the pin of the repository, which
--fingerprint gives for a repository other than f-droid.org. It then checks the index against the SHA-256 in
entry.json. The SHA-256 in the output then pins the APK in the build. --index takes a local index and checks nothing.
"""
import base64
import hashlib
import io
import json
import os
import re
import subprocess
import sys
import tempfile
import urllib.request
import zipfile

API_LEVEL = 31
ABI = "armeabi-v7a"
DEFAULT_REPO = "https://f-droid.org/repo"
# The SHA-256 of the signing certificate of each repository, as the F-Droid client shows it.
FINGERPRINTS = {DEFAULT_REPO: "43238d512c1e5eb2d6569f4a3afbf5523418b82e0a3ed1552770abb9a9c9ccab"}
DIGESTS = {"SHA-256": hashlib.sha256, "SHA-512": hashlib.sha512}


def fetch(url):
    request = urllib.request.Request(url, headers={"User-Agent": "atl-fdroid"})
    with urllib.request.urlopen(request, timeout=120) as response:
        return response.read()


def sections(text):
    """The attributes of the main section and of each named section of a JAR manifest or signature file."""
    text = text.replace(b"\r\n", b"\n").replace(b"\n ", b"")
    return [dict(line.split(": ", 1) for line in block.decode().splitlines() if ": " in line) for block in text.split(b"\n\n") if block.strip()]


def digest_of(attributes, suffix, data):
    """Checks the digest attribute "<algorithm><suffix>" of a strong algorithm against data. SHA1 is not enough."""
    for name, function in DIGESTS.items():
        value = attributes.get(name + suffix)
        if value is not None:
            return base64.b64decode(value) == function(data).digest()
    sys.exit(f"fdroid: entry.jar has no {'/'.join(DIGESTS)} digest{suffix}")


def verified_entry(jar, fingerprint):
    """entry.json of entry.jar after the checks of the signature, the certificate pin and the digests."""
    with zipfile.ZipFile(jar) as z:
        names = z.namelist()
        blocks = [n for n in names if re.fullmatch(r"META-INF/[^/]+\.(RSA|DSA|EC)", n)]
        if len(blocks) != 1:
            sys.exit(f"fdroid: entry.jar must have one signer, it has {len(blocks)}")
        signature_file = blocks[0].rsplit(".", 1)[0] + ".SF"
        signature, block = z.read(signature_file), z.read(blocks[0])
        manifest, entry = z.read("META-INF/MANIFEST.MF"), z.read("entry.json")
    with tempfile.TemporaryDirectory() as tmp:
        paths = {name: os.path.join(tmp, name) for name in ("block", "sf", "cert.pem")}
        for name, data in (("block", block), ("sf", signature)):
            with open(paths[name], "wb") as f:
                f.write(data)
        # -noverify: the certificate signs itself, so the pin below takes the place of a chain
        result = subprocess.run(["openssl", "cms", "-verify", "-binary", "-inform", "DER", "-in", paths["block"], "-content", paths["sf"],
                                 "-noverify", "-certsout", paths["cert.pem"], "-out", os.devnull], capture_output=True, text=True)
        if result.returncode != 0:
            sys.exit(f"fdroid: the signature of entry.jar is not valid: {result.stderr.strip()}")
        der = subprocess.run(["openssl", "x509", "-in", paths["cert.pem"], "-outform", "DER"], capture_output=True, check=True).stdout
    actual = hashlib.sha256(der).hexdigest()
    if actual != fingerprint.lower().replace(":", ""):
        sys.exit(f"fdroid: entry.jar is signed by the certificate {actual}, but the pin is {fingerprint}")
    if not digest_of(sections(signature)[0], "-Digest-Manifest", manifest):
        sys.exit("fdroid: MANIFEST.MF of entry.jar does not match its signature file")
    listed = {attributes.get("Name"): attributes for attributes in sections(manifest)[1:]}
    if "entry.json" not in listed or not digest_of(listed["entry.json"], "-Digest", entry):
        sys.exit("fdroid: entry.json does not match MANIFEST.MF of entry.jar")
    return json.loads(entry)


def load_index(repo, fingerprint):
    entry = verified_entry(io.BytesIO(fetch(f"{repo}/entry.jar")), fingerprint)
    data = fetch(repo + entry["index"]["name"])
    digest = hashlib.sha256(data).hexdigest()
    if digest != entry["index"]["sha256"]:
        sys.exit(f"fdroid: the index has the SHA-256 {digest}, but entry.json gives {entry['index']['sha256']}")
    return json.loads(data)


def runs_on_atl(manifest):
    abis = manifest.get("nativecode") or []
    return manifest.get("usesSdk", {}).get("minSdkVersion", 1) <= API_LEVEL and (not abis or ABI in abis)


def english(value):
    if isinstance(value, dict):
        return value.get("en-US") or next(iter(value.values()), "")
    return value or ""


def newest(package):
    versions = [v for v in package["versions"].values() if runs_on_atl(v["manifest"])]
    return max(versions, key=lambda v: v["manifest"]["versionCode"], default=None)


def main(args):
    repo, fingerprint, index_file, ids = DEFAULT_REPO, None, None, []
    while args:
        arg = args.pop(0)
        if arg in ("--repo", "--fingerprint", "--index") and args:
            value = args.pop(0)
            if arg == "--repo":
                repo = value.rstrip("/")
            elif arg == "--fingerprint":
                fingerprint = value
            else:
                index_file = value
        elif arg.startswith("-"):
            sys.exit(__doc__)
        else:
            ids.append(arg)
    if not ids:
        sys.exit(__doc__)
    if index_file:
        with open(index_file, "rb") as f:
            index = json.load(f)
    else:
        fingerprint = fingerprint or FINGERPRINTS.get(repo)
        if not fingerprint:
            sys.exit(f"fdroid: {repo} has no pinned certificate, so give --fingerprint")
        index = load_index(repo, fingerprint)
    failed = False
    for id in ids:
        package = index["packages"].get(id)
        if not package:
            print(f"fdroid: {id} is not in {repo}", file=sys.stderr)
            failed = True
            continue
        version = newest(package)
        if not version:
            print(f"fdroid: {id}: no version for API level {API_LEVEL} and {ABI} in {repo}", file=sys.stderr)
            failed = True
            continue
        manifest, file, metadata = version["manifest"], version["file"], package["metadata"]
        repo_arg = "" if repo == DEFAULT_REPO else f' repo = "{repo}";'
        print(f"# {english(metadata.get('name')) or id} {manifest.get('versionName', '')}, {metadata.get('license', 'no license')}")
        print(f'lib.fdroid {{ file = "{file["name"].lstrip("/")}"; sha256 = "{file["sha256"]}";{repo_arg} }}')
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
