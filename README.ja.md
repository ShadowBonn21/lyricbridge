# LyricBridge

**言語：** [Русский](README.md) · [English](README.en.md) · [中文](README.zh.md)

あらゆる Android プレイヤー（Tidal、Spotify、Yandex Music、VK、Deezer、ローカルプレイヤーなど）の**ロック画面**に同期歌詞を表示します。root は不要です。

**ColorOS 16 / 17 に対応 — 中国版・グローバル版の両方**で動作します。

**OPPO Find X7 Ultra (PHY110)**、ColorOS 17（Android 17）、カーネル 6.1.157 で開発・動作確認。

作者：**[@shadow1_bonnie](https://t.me/shadow1_bonnie)**

---

## 0.6 の新機能

UI と機能の大型アップデートです。

**インターフェース**
- Material You デザイン：配色はシステムのパレットから取得し、端末のテーマと自動的に一致します。
- 長い 1 画面を廃止し、3 つのタブに分割：歌詞・設定・アプリ情報。
- 言語はシステム設定から自動判定（ロシア語 / 英語など）。手動切り替えは削除しました。
- 「再生中」カードをモダンなプレイヤー風に：カバーを背景に、再生中アプリのアイコン、曲名とアーティスト、滑らかなプログレスバー、時間、操作ボタン。
- アプリ内で再生/一時停止・次へ・前へを操作でき、ワンタップでプレイヤーを開けます。

**歌詞**
- ローカルの `.lrc` ファイルを読み込み。
- lrclib で歌詞を検索し、アーティスト・長さ・一致率を表示。選択した歌詞は曲に**永久に紐付け**られ、どのプレイヤーでも使われます。
- 任意のキーワードで手動検索。
- 取得順：紐付けた歌詞 → ローカルファイル → プレイヤーのメタデータ → キャッシュ → 順番にプロバイダー。

**設定**
- アプリの除外：選択したアプリのメタデータを無視します。
- 除外リストにアプリアイコンを表示。最近検出したアプリは印を付けて先頭に表示。
- 独自 API プロバイダー：追加・編集・有効/無効・順序変更。
- 権限セクションで、許可済みの項目にチェックを表示。
- Shizuku：権限を許可すれば再起動後もサービスを自動で接続。
- サービスと Shizuku の接続に成功するとチェックマークが付きます。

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
- インストゥルメンタルのイントロがある曲では、最初の実際の歌詞行からパネルが表示される場合があります。
- 歌詞はタイトル・アーティスト・長さで照合します。希少な版やリミックスは見つからないことがあります。
- 歌詞キャッシュは端末内に保存され、一度見つかった曲はオフラインでも即座に表示されます。

---

## 免責事項

本プロジェクトはプレイヤーを改変せず、保護を回避もしません。公開されている `MediaSession` メタデータを読み取り、独自セッションで歌詞を表示するだけです。ご自身の端末でご利用ください。

---

Made by **[@shadow1_bonnie](https://t.me/shadow1_bonnie)** · LyricBridge v0.6.1 Beta
