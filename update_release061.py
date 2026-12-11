import json
import os
import urllib.request

TOKEN = os.environ["GH_TOKEN"]
REPO = "ShadowBonn21/lyricbridge"
TAG = "v0.6.1"
ASSET = "LyricBridge-v0.6.1.apk"

EXTRA_RU = "- Добавлена автопроверка обновлений при запуске: если на GitHub есть более новая версия, приложение предложит её скачать.\n"
EXTRA_EN = "- Added an automatic update check on launch: if a newer version is available on GitHub, the app offers to download it.\n"


def api(url, method="GET", data=None, ctype=None):
    req = urllib.request.Request(url, data=data, method=method)
    req.add_header("Authorization", "token " + TOKEN)
    req.add_header("User-Agent", "dsh")
    req.add_header("Accept", "application/vnd.github+json")
    if ctype:
        req.add_header("Content-Type", ctype)
    raw = urllib.request.urlopen(req, timeout=120).read()
    return json.loads(raw) if raw else None


rel = api(f"https://api.github.com/repos/{REPO}/releases/tags/{TAG}")
body = rel["body"]

if "автопроверка обновлений" not in body:
    marker_ru = "\nСделано [@shadow1_bonnie]"
    marker_en = "\nMade by [@shadow1_bonnie]"
    if marker_ru in body:
        body = body.replace(marker_ru, "\n" + EXTRA_RU + marker_ru, 1)
    if marker_en in body:
        body = body.replace(marker_en, "\n" + EXTRA_EN + marker_en, 1)

payload = json.dumps({"body": body}).encode("utf-8")
upd = api(f"https://api.github.com/repos/{REPO}/releases/{rel['id']}",
          method="PATCH", data=payload, ctype="application/json; charset=utf-8")
print("description updated, has line:", "автопроверка обновлений" in upd["body"])

for a in rel["assets"]:
    if a["name"] == ASSET:
        api(f"https://api.github.com/repos/{REPO}/releases/assets/{a['id']}", method="DELETE")
        print("old asset deleted")

with open("LyricBridge.apk", "rb") as fh:
    data = fh.read()

req = urllib.request.Request(
    f"https://uploads.github.com/repos/{REPO}/releases/{rel['id']}/assets?name={ASSET}",
    data=data, method="POST")
req.add_header("Authorization", "token " + TOKEN)
req.add_header("User-Agent", "dsh")
req.add_header("Content-Type", "application/vnd.android.package-archive")
asset = json.loads(urllib.request.urlopen(req, timeout=120).read())
print("asset:", asset["name"], asset["size"], "bytes")
