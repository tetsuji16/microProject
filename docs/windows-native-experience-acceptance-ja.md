# Windows 11 の標準操作とリボン外観の確認

この手順は #479 のウィンドウ枠と #765 のリボン外観を検証する。Microsoft Project のコマンド互換 (#453)、配布ファイルの実インストール (#2337) とは別に結果を記録する。標準機能へリボンを置き換えること、他製品のロゴ・アイコン・配色を移植することは対象外。

## 合格条件

1. **外枠**: 主ウィンドウと独立文書ウィンドウで、タイトルバーをドラッグし、最大化ボタンのホバー／Win+Z で Snap を開く。Alt+Space、右端のリサイズ、最大化からの復元、右上の「閉じる」の実クリックを個別に確認する。2文書を開き、主ウィンドウを閉じたあと、残った文書にフォーカスが戻る。WM_CLOSE の送信で通った試験は、閉じるボタンを実クリックした証拠にはしない。
2. **ファイル選択**: 操作中の文書で「開く」／「名前を付けて保存」を使い、Windows のファイル選択画面がその文書に属することを確認。日本語・空白を含む名前を入力、別名保存、取消、再読込。取消・失敗では選択と未保存編集を維持し、別の文書にフォーカスを移さない。必要な場合は保存先と元ファイルのハッシュも照合する。
3. **外観**: 中立色のリボン領域に対し、アクアは選択タブ・キーボードのフォーカス・主要な操作を示すために使う。警告やCCPMの状態色は単なるブランド色に置き換えない。100 / 125 / 150% の表示で、丸角の領域全体の左右余白、文字・アイコン欠け、検索欄とタイトルバー操作の干渉がないことを確認する。狭幅では項目が消えず、元グループのメニューから辿れ、Tabで選べる。
4. **コントラスト**: Windows 設定の「アクセシビリティ > コントラスト テーマ」を実際に切り替える。明色・暗色のアプリテーマと別に記録する。タブ選択、Tab のフォーカス、無効状態、警告、表の選択が色だけに依存せず読めること。通常の明色・暗色だけを試してコントラストテーマ合格にしない。

## 検証マトリクス

- Windows 11 のビルド、実際のディスプレイ倍率、アプリ言語、ウィンドウの論理ピクセル幅、テーマ、ソース SHA、配布予定 MSI の SHA-256 を記録。
- 日本語・英語それぞれ 100% で通常幅／狭幅。日本語で 125% と 150% を加え、外枠・標準ダイアログ・リボンを確認。明色・暗色を切り替え、OSのコントラストテーマも別枠で確認する。表示倍率の `sun.java2d.uiScale` 指定は画面実機のDPI設定の代用としない。
- リボンのコマンド順やスケジュール計算は既存契約を維持。ウィンドウ枠の見た目が変わっても、新規→タスク編集→ガント→保存→再読込の結果は変わらないこと。
- 画面の証跡に私用ファイルパス、文書名、他のウィンドウを含めない。試せなかった項目は「未測定」とし、成功数には含めない。

## 回帰テストの入口

```powershell
.\gradlew.bat :microproject_ui:guiTest --tests "*WindowShellNativeDecorationGuiAcceptanceTest" --tests "*RibbonIconThemeContrastGuiAcceptanceTest" --tests "*MultipleLocalProjectOpenGuiAcceptanceTest" -PguiTestLocale=ja -PguiTestUiScale=1.25
.\gradlew.bat :microproject_ui:test --tests "*ModernRibbonPanelBandBaselineTest"
python scripts/test_source_inventory.py --check
git diff --check
```

上記はソース側の回帰確認。インストール済みEXE、実WindowsのDPI/コントラスト設定、Snapホバー、標準ファイル選択は上のマトリクスでも確認する。

参考: [Windows のタイトルバー](https://learn.microsoft.com/en-us/windows/apps/design/basics/titlebar-design)、[コントラストテーマ](https://learn.microsoft.com/en-us/windows/apps/design/accessibility/high-contrast-themes)、[FlatLaf SystemFileChooser](https://www.formdev.com/flatlaf/system-file-chooser/)。
