"""通过 GitHub API 并发从 apk-delivery 分支读回 APK 分块并本地重组（支持断点续传）。

用法: python3 download_apk_api.py <输出路径>
"""
import sys
import os
import json
import base64
import time
import urllib.request
from concurrent.futures import ThreadPoolExecutor, as_completed

TOKEN_FILE = "gh_token_tmp.txt"
BASE = "https://api.github.com/repos/uyyuii/Komiho"
BRANCH = "apk-delivery"
DIR = "apk-staging"
CACHE = "apk_chunks_cache"

tok = open(TOKEN_FILE).read().strip()
out_path = sys.argv[1] if len(sys.argv) > 1 else "../output/Komiho_1.8.3_arm64.apk"
os.makedirs(CACHE, exist_ok=True)


def api(url, retries=5):
    last = None
    for attempt in range(retries):
        try:
            req = urllib.request.Request(url)
            req.add_header("Authorization", "token " + tok)
            req.add_header("Accept", "application/vnd.github+json")
            with urllib.request.urlopen(req, timeout=45) as resp:
                return json.load(resp)
        except Exception as ex:
            last = ex
            time.sleep(1.5 * (attempt + 1))
    raise last


entries = api(f"{BASE}/contents/{DIR}?ref={BRANCH}")
chunks = sorted([e for e in entries if e["name"].startswith("chunk_")], key=lambda e: e["name"])
size = int(base64.b64decode(api(next(e for e in entries if e["name"] == "SIZE.txt")["git_url"])["content"]).decode().strip())
tag = base64.b64decode(api(next(e for e in entries if e["name"] == "TAG.txt")["git_url"])["content"]).decode().strip()
print(f"tag={tag} expected_size={size} chunks={len(chunks)}", flush=True)

pending = []
for e in chunks:
    cache_file = os.path.join(CACHE, e["name"])
    if os.path.exists(cache_file) and os.path.getsize(cache_file) > 0:
        continue
    pending.append(e)
print(f"cached={len(chunks)-len(pending)} pending={len(pending)}", flush=True)


def fetch(e):
    cache_file = os.path.join(CACHE, e["name"])
    if os.path.exists(cache_file) and os.path.getsize(cache_file) > 0:
        return e["name"], os.path.getsize(cache_file)
    blob = api(e["git_url"])
    data = base64.b64decode(blob["content"])
    tmp = cache_file + ".tmp"
    with open(tmp, "wb") as f:
        f.write(data)
    os.replace(tmp, cache_file)
    return e["name"], len(data)


done = 0
with ThreadPoolExecutor(max_workers=10) as pool:
    futures = [pool.submit(fetch, e) for e in pending]
    for fut in as_completed(futures):
        name, n = fut.result()
        done += 1
        if done % 10 == 0 or done == len(pending):
            print(f"  fetched {done}/{len(pending)}: {name} ({n}B)", flush=True)

total = 0
with open(out_path, "wb") as out:
    for e in chunks:
        with open(os.path.join(CACHE, e["name"]), "rb") as f:
            data = f.read()
        out.write(data)
        total += len(data)

print(f"DONE: {out_path} ({total} bytes)", flush=True)
if total != size:
    print(f"WARNING: total {total} != expected {size}", flush=True)
