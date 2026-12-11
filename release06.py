import json
import os
import urllib.request

TOKEN = os.environ["GH_TOKEN"]
REPO = "ShadowBonn21/lyricbridge"
TAG = "v0.6"

RU = """Крупное обновление интерфейса и возможностей.

**Интерфейс**
- Дизайн Material You: цвета берутся из системной палитры и совпадают с темой устройства.
- Три вкладки: «Текст», «Настройки», «О программе».
- Язык определяется автоматически по системному.
- Карточка «Сейчас играет» в стиле современного плеера: обложка фоном, иконка приложения-плеера, название и исполнитель, плавный прогресс, время и управление.
- Кнопки play/pause, следующий и предыдущий трек в приложении, переход в плеер одним тапом.

**Текст**
- Загрузка локальных .lrc файлов.
- Поиск текста в lrclib с показом исполнителя, длительности и процента совпадения; выбранный вариант закрепляется за треком навсегда и работает в любом плеере.
- Ручной поиск по произвольному запросу.
- Цепочка источников: закреплённый текст → локальный файл → метаданные плеера → кэш → провайдеры по порядку.

**Настройки**
- Исключение приложений: метаданные выбранных приложений игнорируются.
- Иконки приложений в списке исключений; недавно замеченные приложения помечены и подняты наверх.
- Собственные провайдеры текста по API с изменением порядка.
- Раздел разрешений с отметками о том, что уже выдано.
- Shizuku: автоматическая привязка службы после перезагрузки.
- Статусы службы и Shizuku отмечаются галочкой при успешном подключении.
- Подсказка о том, что на экране блокировки нужно развернуть именно медиаплеер LyricBridge.

**Исправлено**
- Обложка и иконка плеера больше не пропадают после переключения вкладок.
- Приложение выбирает играющую сессию, а не случайную.
- Подсказка о незапущенной службе больше не висит, когда служба подключена.

Сделано [@shadow1_bonnie](https://t.me/shadow1_bonnie)
"""

EN = """## English

A major interface and feature update.

**Interface**
- Material You design: colors come from the system palette and match the device theme.
- Three tabs: Lyrics, Settings, About.
- Language is detected automatically from the system.
- A modern player-style Now Playing card: cover as the background, the playing app's icon, title and artist, smooth progress, time and controls.
- Play/pause, next and previous buttons inside the app, plus one-tap jump to the player.

**Lyrics**
- Load local .lrc files.
- Search lrclib with artist, duration and match percentage; the chosen variant is pinned permanently to the track and works in any player.
- Manual search with a free-form query.
- Source chain: pinned lyrics -> local file -> player metadata -> cache -> providers in order.

**Settings**
- Exclude apps: metadata from selected apps is ignored.
- App icons in the exclusion list; recently seen apps are marked and moved to the top.
- Custom API providers with reordering.
- Permissions section that marks what has already been granted.
- Shizuku: automatic service binding after a reboot.
- Service and Shizuku statuses get a check mark once connected.
- A hint that on the lockscreen you must expand the LyricBridge media player itself.

**Fixed**
- The cover and player icon no longer disappear after switching tabs.
- The app picks the playing session instead of a random one.
- The not-running hint no longer stays visible while the service is connected.

Made by [@shadow1_bonnie](https://t.me/shadow1_bonnie)
"""

body = RU + "\n---\n\n" + EN

payload = json.dumps({
    "tag_name": TAG,
    "name": "LyricBridge v0.6 Beta",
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
    f"https://uploads.github.com/repos/{REPO}/releases/{rel['id']}/assets?name=LyricBridge-v0.6.apk",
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
