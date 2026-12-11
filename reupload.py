import json
import os
import urllib.request

TOKEN = os.environ["GH_TOKEN"]
REPO = "ShadowBonn21/lyricbridge"
TAG = "v0.6"
NAME = "LyricBridge-v0.6.apk"


def api(url, method="GET", data=None, ctype=None):
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", "token " + TOKEN)
    req.add_header("User-Agent", "dsh")
    req.add_header("Accept", "application/vnd.github+json")
    if ctype:
        req.add_header("Content-Type", ctype)
    return json.loads(urllib.request.urlopen(req, timeout=120).read())


rel = api(f"https://api.github.com/repos/{REPO}/releases/tags/{TAG}")

for a in rel["assets"]:
    if a["name"] == NAME:
        api(f"https://api.github.com/repos/{REPO}/releases/assets/{a['id']}", method="DELETE")
        print("deleted old asset", a["size"])

with open("LyricBridge.apk", "rb") as fh:
    data = fh.read()

req = urllib.request.Request(
    f"https://uploads.github.com/repos/{REPO}/releases/{rel['id']}/assets?name={NAME}",
    data=data,
    method="POST",
)
req.add_header("Authorization", "token " + TOKEN)
req.add_header("User-Agent", "dsh")
req.add_header("Content-Type", "application/vnd.android.package-archive")
asset = json.loads(urllib.request.urlopen(req, timeout=120).read())
print("uploaded", asset["name"], asset["size"], "bytes")
