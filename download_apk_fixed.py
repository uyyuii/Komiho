import base64
import hashlib
import json
import os
import sys
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed

TOK = open("gh_token_tmp.txt").read().strip()
BASE = "https://api.github.com/repos/uyyuii/Komiho"
BRANCH = "apk-delivery"
CACHE = "apk_chunks_fixed"
OUT = sys.argv[1] if len(sys.argv) > 1 else "../output/komiho.apk"


def api(url, retries=5):
    last = None
    for _ in range(retries):
        try:
            req = urllib.request.Request(url)
            req.add_header("Authorization", "token " + TOK)
            req.add_header("Accept", "application/vnd.github+json")
            with urllib.request.urlopen(req, timeout=90) as r:
                return json.load(r)
        except Exception as e:
            last = e
    raise last


def text_of(entry):
    return base64.b64decode(api(entry["git_url"])["content"]).decode().strip()


def main():
    os.makedirs(CACHE, exist_ok=True)
    entries = api(BASE + "/contents/apk-staging?ref=" + BRANCH)
    chunks = sorted([e for e in entries if e["name"].startswith("chunk_")], key=lambda e: e["name"])
    manifest = {e["name"]: e for e in entries}
    expected_size = int(text_of(manifest["SIZE.txt"]))
    expected_sha = text_of(manifest["SHA256.txt"])
    print("chunks:", len(chunks), "expected size:", expected_size, "sha256:", expected_sha[:12], flush=True)

    def fetch(entry):
        name, sha, size = entry["name"], entry["sha"], entry["size"]
        p = os.path.join(CACHE, name + "." + sha[:12])
        if os.path.exists(p) and os.path.getsize(p) == size:
            return name, p
        data = base64.b64decode(api(entry["git_url"])["content"])
        if len(data) != size:
            raise RuntimeError(f"{name}: decoded {len(data)} != {size}")
        tmp = p + ".tmp"
        with open(tmp, "wb") as f:
            f.write(data)
        os.replace(tmp, p)
        return name, p

    paths = {}
    with ThreadPoolExecutor(max_workers=8) as pool:
        futs = {pool.submit(fetch, e): e["name"] for e in chunks}
        for i, fut in enumerate(as_completed(futs), 1):
            name, p = fut.result()
            paths[name] = p
            if i % 20 == 0 or i == len(chunks):
                print(f"  downloaded {i}/{len(chunks)}", flush=True)

    total = sum(os.path.getsize(paths[e["name"]]) for e in chunks)
    print("actual total:", total, flush=True)
    if total != expected_size:
        raise RuntimeError(f"size mismatch: {total} != {expected_size}")

    digest = hashlib.sha256()
    with open(OUT, "wb") as out:
        for e in chunks:
            with open(paths[e["name"]], "rb") as f:
                b = f.read()
            digest.update(b)
            out.write(b)
    got = digest.hexdigest()
    print("sha256:", got[:12], "match:", got == expected_sha, flush=True)
    if got != expected_sha:
        raise RuntimeError("SHA256 mismatch")

    import zipfile
    with zipfile.ZipFile(OUT) as z:
        print("zip ok, entries:", len(z.namelist()), "bad:", z.testzip(), flush=True)
    print("DONE:", os.path.abspath(OUT), os.path.getsize(OUT), flush=True)


if __name__ == "__main__":
    main()
