# XPatch

<h3 align="center">Root 不要の Android モジュールローディングフレームワーク</h3>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/Android-10%20~%2017-3DDC84?logo=android&logoColor=white">
  <img alt="Hook" src="https://img.shields.io/badge/Hook-LSPlant%20%2B%20Dobby-6C5CE7">
  <img alt="Language" src="https://img.shields.io/badge/Kotlin%20%7C%20Java-11-7F52FF?logo=kotlin&logoColor=white">
  <img alt="License" src="https://img.shields.io/badge/License-GPL--3.0-2F81F7">
</p>

<p align="center">
  <a href="../README.md">简体中文</a> ·
  <a href="README.en.md">English</a> ·
  <a href="README.zh-TW.md">繁體中文</a> ·
  <a href="README.ja.md">日本語</a>
</p>

---

XPatch は、**Root 化・ファームウェア書き換え・Magisk / LSPosed のインストールなしで**
Xposed 形式のモジュールをアプリに読み込ませるフレームワークです。
モジュールのエントリを対象 APK に注入し、カーネル起動の最も早い段階で
クラスローディングとメソッド呼び出しを引き受けます。

**Android 10 – 17** に対応。

## 特徴

| | |
|---|---|
| **Root 不要** | 注入は再パッケージ後のアプリ内で完結。インストール経路として Shizuku を任意で利用可能 |
| **LSPlant ベース** | ART フックは LSPlant、インラインフックは Dobby が提供。ネイティブ層は C++ で実装し、その上に注入・署名回避・モジュール読み込みを構築 |
| **インプレース注入** | 影響する zip エントリのみを書き換え、APK 全体を再構築しない |
| **上書きインストール** | XPatch 自身の古い注入層を除去し、再署名して上書きインストール |
| **完全なモジュール機能** | Java / Native メソッドフック、deopt、モジュール同梱のネイティブライブラリとリソース |
| **モジュール API 段階** | モジュールの API 形態に応じて Legacy と libxposed のラッパー層を自動で切り替え |
| **マルチプロセス安全** | メインプロセスと子プロセスの同時初期化に対応 |
| **検証可能** | ART オフライン検証プローブを内蔵し、インストール前に成果物を確認できる |

## アーキテクチャ

```
対象アプリ → ブートストラップスタブ → カーネル ─┬→ フックエンジン
                                                └→ モジュールローダー → モジュール APK
```

カーネルはメモリ上で読み込まれ（ディスクに書き出さない）、その後フックエンジンを
マウントしてモジュールのクラスローダーを再構築します。

## 互換性

| 項目 | 範囲 |
|---|---|
| Android | 10 – 17 |
| ABI | arm64-v8a / armeabi-v7a / x86_64 / x86 |
| モジュール API | Legacy Xposed API · Modern API (libxposed) |
| インストール経路 | 通常インストール · Shizuku |

## クイックスタート

1. マネージャー APK をインストール；
2. 対象アプリを選択し、必要に応じてモジュールスコープを設定；
3. 注入してインストール —— XPatch で注入済みのアプリは旧層を除去して再署名されます。

## ビルド

```powershell
./gradlew.bat :app:assembleRelease
./gradlew.bat :app:testReleaseUnitTest
```

Android SDK、NDK、CMake/Ninja、Rust ツールチェーン（`cargo-ndk` と android target を含む）と JDK 21 が必要です。Gradle は同梱の wrapper（9.7.1）を使います。リリースビルドには `XP_RELEASE_*` の署名設定が要ります。詳細は [`build.md`](build.md) を参照。

## コントリビュート

Issue と Pull Request を歓迎します。不具合報告には端末モデル、Android のバージョン、
再現手順、関連ログを添えてください。カーネルや注入フローに関わる変更は、
まず Issue で方針をご相談ください。ブランチとコミット規約は
[`CONTRIBUTING.md`](CONTRIBUTING.md) を参照してください。

## 謝辞

XPatch の注入フロー、署名回避、モジュール読み込み、API ラッパー層は、オープンソースの
**FPA**（`fun.fpa`）などの設計を参考にしています。
また LSPatch、NPatch、LSPosed、LSPlant、Dobby、XposedBridge、libxposed、
AndroidLiquidGlass、Miuix、Shizuku などのオープンソースプロジェクトに
支えられています。パッケージング処理は XPatch 自身の注入層のみを除去します。

完全なリスト・ライセンス・改変内容は [`ACKNOWLEDGEMENTS.md`](ACKNOWLEDGEMENTS.md)
と [`NOTICE`](../NOTICE) を参照。

## ライセンス

- 本プロジェクトは **GPL-3.0** で公開されています（[`LICENSE`](../LICENSE)）。
- 一部のサードパーティ製コンポーネントは各自のライセンスに基づき公開され、著作権は各作者に帰属します（謝辞と [`NOTICE`](../NOTICE) を参照）。
- 内蔵署名は XPatch 自身の署名のみに限定し、第三者の署名秘密鍵は同梱していません。
- 本プロジェクトは個人の技術研究であり、Google / LSPosed / LSPatch / NPatch / FPA とは無関係です。
- 権利者の方で、未許諾のコンテンツが含まれているとお考えの場合は
  **3069670151@qq.com** までご連絡ください。確認のうえ速やかに対応します
  （公開停止 / クレジット追加 / 実装の差し替え）。
