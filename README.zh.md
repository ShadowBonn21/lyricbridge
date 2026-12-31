# LyricBridge

**阅读语言：** [Русский](README.md) · [English](README.en.md) · [日本語](README.ja.md)

在任意 Android 播放器（Tidal、Spotify、Yandex Music、VK、Deezer、本地播放器等）的**锁屏**上显示同步歌词。无需 root。

支持 **ColorOS 16 和 17 —— 中国版与国际版均可**。

在 **OPPO Find X7 Ultra (PHY110)**、ColorOS 17（Android 17）、内核 6.1.157 上开发并测试。

作者：**[@shadow1_bonnie](https://t.me/shadow1_bonnie)**

---

## 1.0.0 更新内容

LyricBridge 首个稳定版本。

**新增**
- 在“歌词”标签页添加实时歌词区块：像锁屏一样显示当前行及上下相邻行。
- 当 lrclib 未找到歌词时，可手动输入歌曲名称和艺术家重新搜索。
- 在设置中添加已固定歌曲列表，显示来源（“lrclib — 其他歌词”或“本地 .lrc”），并可逐首手动删除固定。
- 歌曲标题会可靠地保留在锁屏上直到真正的歌词开始，切换曲目后也是如此。

**修复**
- 修复切换曲目时标题闪烁和歌词面板消失的问题。
- 改进媒体会话选择、播放/暂停/上一首/下一首/跳转、重播和跳转位置处理。
- 更安全地加载 LRC、缓存、保存固定歌词以及处理权限被撤销的情况。

---

## 工作原理

ColorOS 内置「锁屏歌词」层，但只对 SystemUI 白名单内的应用开启，且要求应用自身在 `MediaSession` 元数据中提供 LRC。

LyricBridge 的做法：

1. 通过 `NotificationListenerService` **读取任意播放器的活动 `MediaSession`** —— 系统会提供标题、艺术家、时长、封面和播放位置。
2. **查找歌词**：开放数据库 [lrclib.net](https://lrclib.net)、本地文件、用户绑定内容，或播放器自身发布的 LRC（`ucar.media.metadata.LYRICS_WHOLE`、`lyricInfo`，QQ 音乐、酷狗、网易云即如此）。
3. **发布自己的代理 `MediaSession`**，其中 `lyricInfo` 键（包含 `songName`、`artist`、`lyric`、`songId` 等字段的 JSON）正是 SystemUI 中 `LyricParser` 所读取的内容。
4. **伪装成白名单包名**（`com.netease.cloudmusic`），否则 ColorOS 不会开启歌词层。
5. 播放/暂停/上一首/下一首/拖动进度都会**转发给真正的播放器**。

### 关键经验

- 元数据要在**歌词行变化时**发布，但不能更频繁，否则 SystemUI 会重启动画、文字闪烁。
- `PlaybackState` 的位置不要推送过于频繁，否则卡片重绘、歌词面板消失。
- 暂停时 `speed` 必须为 `0`，否则系统会按时间向前漂移。
- 切换曲目时必须重置累积的 LRC 和封面，否则会显示上一首的歌词或封面。
- `[00:00.00]` 占位行不能代替缺失歌词：ColorOS 只为真实歌词行绘制面板。
- 用「上一首」重启曲目后需要重新发布元数据，否则面板会停留在旧位置。

---

## 安装

1. 从 [Releases](../../releases) 安装 APK（或自行编译）。
2. 打开应用并授予**通知使用权**（设置 → 通知 → 通知使用权 → LyricBridge）。
3. 允许**通知**。
4. 在任意播放器中播放曲目并锁屏。

如果歌词没有出现，请在设置中点击**「重新绑定服务」**。ColorOS 在重装或重启后不会自动重新绑定监听器；该按钮会启动服务或打开相应的设置页面。授予 Shizuku 权限后，应用可以自行绑定服务。

---

## 编译

项目**不使用 Gradle**，直接使用 Android SDK 工具编译。

需要：Android SDK（build-tools 35、platform android-35）、JDK。

```powershell
# 编译并安装到设备
powershell -ExecutionPolicy Bypass -File .\build_one.ps1

# 仅编译（生成 LyricBridge.apk）
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

`build.ps1` 流程：`aapt2 compile` → `aapt2 link` → `javac` → `d8` → 打包 `classes.dex` → `zipalign` → `apksigner`。

编译前会生成 debug-keystore，不会提交到仓库。

---

## 目录结构

```
AndroidManifest.xml
src/com/lyricbridge/app/
  MainActivity.java     界面、标签页、权限
  MediaListener.java    核心：会话、歌词、代理会话、通知
  LyricsApi.java        lrclib + JSON 解析
  Providers.java        来源链与自定义提供方
  Store.java            设置、绑定、排除、最近应用
  ShizukuHelper.java    通过 Shizuku 绑定服务
  OpenPlayerActivity.java  跳转到播放器
  Widgets.java          进度条与控制图标
  Lrc.java              LRC 解析器
libs/                   Shizuku API
build.ps1               APK 编译
build_one.ps1           编译并安装
test/                   歌词匹配单元测试
```

---

## 限制

- **仅在 ColorOS 上工作**（使用其白名单与元数据键）。
- 伪装包名是必要手段：没有 root 无法以其他方式开启歌词层。
- 点击系统媒体卡片会打开本应用 —— Android 不允许替换该意图；应用内有跳转到播放器的按钮。
- 在第一句真实歌词开始之前会显示歌曲标题，第一句歌词按准确时间码出现。
- 歌词按标题、艺术家和时长匹配；稀有版本与混音可能找不到。
- 歌词缓存在本地，已找到的曲目可离线瞬时显示。

---

## 免责声明

本项目不修改播放器，也不绕过其保护：它只读取公开的 `MediaSession` 元数据并在自己的会话中显示歌词。请在自己的设备上使用。

## 许可证

本项目基于 [GNU GPL v3](LICENSE) 许可证发布。

---

Made by **[@shadow1_bonnie](https://t.me/shadow1_bonnie)** · LyricBridge v1.0.0
