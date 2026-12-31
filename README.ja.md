# LyricBridge

**言語：** [Русский](README.md) · [English](README.en.md) · [中文](README.zh.md)

あらゆる Android プレイヤー（Tidal、Spotify、Yandex Music、VK、Deezer、ローカルプレイヤーなど）の**ロック画面**に同期歌詞を表示します。root は不要です。

**ColorOS 16 / 17 に対応 — 中国版・グローバル版の両方**で動作します。

**OPPO Find X7 Ultra (PHY110)**、ColorOS 17（Android 17）、カーネル 6.1.157 で開発・動作確認。

作者：**[@shadow1_bonnie](https://t.me/shadow1_bonnie)**

---

## 1.0.0 の新機能

LyricBridge 初の安定版リリースです。

**追加**
- 「歌詞」タブにライブ歌詞ブロックを追加。ロック画面と同じ現在行と前後の行をリアルタイムに表示します。
- lrclib で見つからない場合、曲名とアーティストを手動入力して再検索できます。
- 設定に固定した曲の一覧を追加。出典（「lrclib — 別の歌詞」または「ローカルの .lrc」）を表示し、曲ごとに固定を削除できます。
- 曲名が実際の歌詞の始まるまでロック画面に表示され続けるようにしました。曲の切り替え後も同様です。

**修正**
- 曲を切り替えたときのタイトルの点滅とパネルの消失を修正しました。
- メディアセッションの選択、再生/一時停止・次へ・前へ・シーク、再開、シーク処理を改善しました。
- LRC の読み込み、キャッシュ、固定データの保存、権限取り消し時の処理をより安全にしました。

---

## 仕組み

ColorOS には「ロック画面の歌詞」レイヤーがありますが、SystemUI のホワイトリストにあるアプリだけが対象で、しかもアプリ自身が `MediaSession` のメタデータで LRC を提供する必要があります。

LyricBridge は次のように回避します：

1. `NotificationListenerService` 経由で**任意のプレイヤーの `MediaSession` を読み取る** — タイトル、アーティスト、長さ、カバー、再生位置はシステムが提供します。
2. **歌詞を取得**：オープンな [lrclib.net](https://lrclib.net)、ローカルファイル、ユーザーが紐付けた歌詞、またはプレイヤーが公開する LRC（`ucar.media.metadata.LYRICS_WHOLE`、`lyricInfo` — QQ Music、Kugou、NetEase など）。
3. **代理の `MediaSession` を公開**し、`lyricInfo` キー（`songName`、`artist`、`lyric`、`songId` などを含む JSON）を設定 — SystemUI の `LyricParser` が読むのはこれです。
4. **ホワイトリストのパッケージ名を偽装**（`com.netease.cloudmusic`）。そうしないと ColorOS は歌詞レイヤーを有効にしません。
5. 再生/一時停止/次へ/前へ/シークは**実際のプレイヤーへ転送**されます。

### 実践で分かった要点

- メタデータは**歌詞行が変わったとき**に公開する。頻繁すぎると SystemUI がアニメーションを再開し、文字がちらつきます。
- `PlaybackState` の位置を高頻度で送るとカードが再描画され、歌詞パネルが消えます。
- 一時停止時は `speed` を `0` にする。そうしないと時間が先行します。
- 曲を切り替えたら蓄積した LRC とカバーをリセットする。そうしないと前の曲の歌詞やカバーが出ます。
- `[00:00.00]` のダミー行は歌詞の代わりになりません。ColorOS は実際の行だけを描画します。
- 「前へ」で曲を再スタートしたときはメタデータを再公開する。そうしないとパネルが以前の位置のまま残ります。

---

## インストール

1. [Releases](../../releases) から APK をインストール（または自分でビルド）。
2. アプリを開き、**通知へのアクセス**を許可（設定 → 通知 → 通知へのアクセス → LyricBridge）。
3. **通知**を許可。
4. 任意のプレイヤーで曲を再生し、画面をロック。

歌詞が出ない場合は設定の**「サービスを再接続」**を押してください。ColorOS は再インストールや再起動後にリスナーを自動で再接続しません。このボタンでサービスを起動するか、必要な設定画面を開きます。Shizuku の権限があれば自動で接続されます。

---

## ビルド

Gradle は使わず、Android SDK のツールで直接ビルドします。

必要なもの：Android SDK（build-tools 35、platform android-35）、JDK。

```powershell
# ビルド + 端末へ転送
powershell -ExecutionPolicy Bypass -File .\build_one.ps1

# ビルドのみ（LyricBridge.apk を生成）
powershell -ExecutionPolicy Bypass -File .\build.ps1
```

`build.ps1` の流れ：`aapt2 compile` → `aapt2 link` → `javac` → `d8` → `classes.dex` を同梱 → `zipalign` → `apksigner`。

ビルド前に debug キーストアが生成され、リポジトリには含まれません。

---

## 構成

```
AndroidManifest.xml
src/com/lyricbridge/app/
  MainActivity.java     UI、タブ、権限
  MediaListener.java    中核：セッション、歌詞、代理セッション、通知
  LyricsApi.java        lrclib + JSON 解析
  Providers.java        取得元チェーンと独自プロバイダー
  Store.java            設定、紐付け、除外、最近のアプリ
  ShizukuHelper.java    Shizuku 経由のサービス接続
  OpenPlayerActivity.java  プレイヤーへ移動
  Widgets.java          プログレスバーと操作アイコン
  Lrc.java              LRC パーサー
libs/                   Shizuku API
build.ps1               APK ビルド
build_one.ps1           ビルド + インストール
test/                   歌詞マッチングのユニットテスト
```

---

## 制限事項

- **ColorOS 専用**です（ホワイトリストとメタデータキーを利用）。
- パッケージ名の偽装は必要な措置です。root なしでは他に歌詞レイヤーを有効にする方法がありません。
- システムのメディアカードをタップすると本アプリが開きます。Android はその Intent の差し替えを許可していません。アプリ内にプレイヤーを開くボタンがあります。
- 最初の実際の歌詞行が始まるまでは曲名が表示され、歌詞は本来のタイムコードで表示されます。
- 歌詞はタイトル・アーティスト・長さで照合します。希少な版やリミックスは見つからないことがあります。
- 歌詞キャッシュは端末内に保存され、一度見つかった曲はオフラインでも即座に表示されます。

---

## 免責事項

本プロジェクトはプレイヤーを改変せず、保護を回避もしません。公開されている `MediaSession` メタデータを読み取り、独自セッションで歌詞を表示するだけです。ご自身の端末でご利用ください。

## ライセンス

[GNU GPL v3](LICENSE) の下で公開されています。

---

Made by **[@shadow1_bonnie](https://t.me/shadow1_bonnie)** · LyricBridge v1.0.0
