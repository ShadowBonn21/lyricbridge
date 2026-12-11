import json
import os
import urllib.request

TOKEN = os.environ["GH_TOKEN"]
REPO = "ShadowBonn21/lyricbridge"
TAG = "v0.6.1"

RU = """Багфикс-релиз.

**Исправлено**
- Текст больше не пропадает после перелистывания треков назад/вперёд: SystemUI теперь заново разбирает текст, потому что `songId` уникален для каждой публикации.
- Публикация «текста нет» убрана полностью — вместо неё всегда уходит строка с названием, поэтому панель не гаснет.
- Первая строка текста показывается уже с 0.5 секунды: обойдено поведение ColorOS, где при нулевом индексе выводится название песни.
- Детектор перезапуска ограничен тем же треком и подтверждается через тик — смена трека больше не сбрасывает текст.
- Служба держится в foreground, поэтому текст не исчезает после выгрузки приложения.
- Shizuku: исправлена интеграция — не хватало классов `aidl` и разрешения `API_V23`, binder теперь запрашивается при старте.

Сделано [@shadow1_bonnie](https://t.me/shadow1_bonnie)
"""

EN = """## English

Bugfix release.

**Fixed**
- Lyrics no longer disappear after switching tracks back and forth: SystemUI re-parses the text because `songId` is now unique for every publish.
- The "no lyrics" publish is removed entirely — a title line is always sent instead, so the panel never goes dark.
- The first lyric line is shown from 0.5 s: works around ColorOS behaviour where the song title is displayed at index 0.
- Restart detection is limited to the same track and confirmed on the next tick, so a track change never resets the lyrics.
- The service stays in the foreground, so lyrics do not vanish when the app is unloaded.
- Shizuku: integration fixed — the `aidl` classes and the `API_V23` permission were missing, and the binder is now requested on start.

Made by [@shadow1_bonnie](https://t.me/shadow1_bonnie)
"""

body = RU + "\n---\n\n" + EN

payload = json.dumps({
    "tag_name": TAG,
    "name": "LyricBridge v0.6.1 Beta",
    "body": body,
    "draft": False,
    "prerelease": True,
}).encode("utf-8")

req = urllib.request.Request(
    f"https://api.github.com/repos/{REPO}/releases",
    data=payload,
    method="POST",
    headers={
        "Authorization": "token " + TOKEN,
        "User-Agent": "dsh",
        "Accept": "application/vnd.github+json",
        "Content-Type": "application/json; charset=utf-8",
    },
)
rel = json.loads(urllib.request.urlopen(req, timeout=60).read())
print("release:", rel["tag_name"], rel["id"])

with open("LyricBridge.apk", "rb") as fh:
    data = fh.read()

up = urllib.request.Request(
    f"https://uploads.github.com/repos/{REPO}/releases/{rel['id']}/assets?name=LyricBridge-v0.6.1.apk",
    data=data,
    method="POST",
    headers={
        "Authorization": "token " + TOKEN,
        "User-Agent": "dsh",
        "Content-Type": "application/vnd.android.package-archive",
    },
)
asset = json.loads(urllib.request.urlopen(up, timeout=120).read())
print("asset:", asset["name"], asset["size"], "bytes")
print(asset["browser_download_url"])
