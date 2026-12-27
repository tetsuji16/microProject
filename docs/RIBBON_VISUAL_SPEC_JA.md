# リボンの見た目の仕様と検証表

issue [#765](https://github.com/tetsuji16/microProject/issues/765) の、見た目だけの基準です。コマンドの位置と動作は
[RIBBON_MSP_PARITY_AUDIT_JA.md](RIBBON_MSP_PARITY_AUDIT_JA.md) と [MSP_STANDARD_COMMAND_INVENTORY.md](MSP_STANDARD_COMMAND_INVENTORY.md) で扱います。

この文書の値と試験名は `RibbonVisualContractTest` が照合します。テーマの値を変えたとき、試験を消したり名前を変えたりしたときは、この文書も直します。

## 1. 参照

| 参照 | 種類 | 条件 | 使い方 |
|---|---|---|---|
| [OfficeTips のリボン画像](https://www.officetooltips.com/images/tips/609_365/1.png) | Outlook（Microsoft 365）、Windows、明るいテーマ、英語 | 画像は 700×182 px。ビルド、Windows の版、表示倍率は書かれていない | 見た目の基準。タイトル行 y=0〜32、タブ行 y=33〜62、コマンドの面 y=63〜181、選択中のタブは下線だけ（2026-10-05 に画像から読み取り、issue に記録した値） |
| [Office でリボンをカスタマイズする](https://support.microsoft.com/ja-jp/office/foundations-experiences/customize-the-ribbon-in-office) の図 | Microsoft サポート。Project Standard / Professional 2024 にも適用 | 図は 881×228 px。ビルドと表示倍率は書かれていない | 灰色のタブ行と白いコマンドの面という配色の根拠。色の数値は規定されていない |
| Microsoft サポートの Project の手順の図 | Project デスクトップ | 図ごとの条件は監査文書の「M1」の表 | タブとグループの発見場所だけに使い、寸法には使わない |
| [Office アドインのアイコンの指針](https://learn.microsoft.com/en-us/office/dev/add-ins/design/add-in-icons) | Microsoft Learn | 仕様の文書 | 線の細い、簡潔な絵柄という方針。Microsoft の絵柄は写さない |

Microsoft Project の実機での測定は行いません（2026-12-27 の判断）。Microsoft は Project のリボンの寸法と色を公開していないため、下の数値は microProject が決めた値で、Project との画素の一致は主張しません。

## 2. 共通の値

色は明るいテーマと暗いテーマ、寸法は 100% の画素です。寸法は両方のテーマで同じです。値は `MicroProjectTheme` が一か所で決め、`FlatUiSupport` を通して `FlatLafRibbonTheme`（`RibbonTheme`）と `RibbonButtonStyler` が使います。リボンの部品は色を直接書きません。例外は、KeyTip の札の文字と地（`RibbonKeyTipOverlay`）と、テーマに値がないときの予備の色です。寸法のうち、次の値は使う部品が持っています。グループのすき間 8 px とコマンドの面の丸み 18 px（`ModernRibbonPanel`）、ボタンの左右の余白とアイコンの大きさ（`RibbonButtonStyler`）、グループの余白（`RibbonBandFactory`）。

| 名前 | 明るい | 暗い | 使う場所 |
|---|---|---|---|
| `ribbonAccentColor` | `#005A57` | `#75DED0` | 選択中のタブの下線、選択中のコマンドの枠、キーボードの位置の枠 |
| `ribbonBandSeparatorColor` | `#D8E0EA` | `#41464D` | グループの区切り線 |
| `ribbonBandTitleForeground` | `#616161` | `#C2C6CC` | グループ名の文字 |
| `ribbonBandTitleHeight` | `16` | `16` | グループ名の高さ |
| `ribbonBandVerticalInset` | `1` | `1` | グループの上下の余白（いまは使っていない） |
| `ribbonButtonArc` | `6` | `6` | ボタンの角の丸み |
| `ribbonButtonVerticalInset` | `4` | `4` | ボタンの上下の余白 |
| `ribbonChromeBackground` | `#F3F2F1` | `#222428` | タイトル行とタブ行の背景 |
| `ribbonChromeHeight` | `48` | `48` | タイトル行の高さ |
| `ribbonChromeVerticalInset` | `3` | `3` | タイトル行の上下の余白 |
| `ribbonCommandHoverBackground` | `#E6F4F2` | `#263D3D` | コマンド: マウスを合わせたとき |
| `ribbonCommandPressedBackground` | `#C5E5E1` | `#335453` | コマンド: 押している間 |
| `ribbonCommandSelectedBackground` | `#D4F4EF` | `#29534F` | コマンド: 選択中 |
| `ribbonCornerRadius` | `8` | `8` | 検索欄の角の丸み |
| `ribbonHorizontalInset` | `8` | `8` | リボンの左右の余白 |
| `ribbonIconColor` | `#323130` | `#D5D8DD` | 暗いテーマの単色アイコンの線（明るいテーマでは素材の色のまま） |
| `ribbonIconDisabledColor` | `#A19F9D` | `#858B93` | 無効アイコン（いまは使っていない。無効の絵柄は下の「アイコン」を参照） |
| `ribbonInlineButtonHeight` | `22` | `22` | 小さいボタンの高さ |
| `ribbonInlineButtonMediumMinWidth` | `76` | `76` | 中のボタンの最小幅 |
| `ribbonInlineButtonSmallMinWidth` | `62` | `62` | 小さいボタンの最小幅 |
| `ribbonLargeButtonHeight` | `78` | `78` | 大きいボタンの高さ |
| `ribbonLargeButtonMinWidth` | `60` | `60` | 大きいボタンの最小幅 |
| `ribbonQuickAccessButtonSize` | `24` | `24` | クイック アクセスのボタンの大きさ |
| `ribbonSearchHeight` | `24` | `24` | 検索欄の高さ |
| `ribbonSearchMaxWidth` | `340` | `340` | 検索欄の最大幅 |
| `ribbonSearchPreferredWidth` | `300` | `300` | 検索欄の標準の幅 |
| `ribbonSurfaceBackground` | `#FFFFFF` | `#2A2C31` | コマンドの面の背景 |
| `ribbonSurfaceBorderColor` | `#D1D1D1` | `#42464D` | 検索欄と Backstage のカードの枠（コマンドの面に枠はない） |
| `ribbonSurfaceHeight` | `92` | `92` | コマンドの面の最小の高さ |
| `ribbonTabBorderHoverColor` | `#A1CFC9` | `#476865` | タブ: マウスを合わせたときの枠（いまは使っていない） |
| `ribbonTabHeight` | `36` | `36` | タブ行の高さ |
| `ribbonTabHorizontalPadding` | `8` | `8` | タブの左右の余白 |
| `ribbonTabHoverColor` | `#E6F4F2` | `#263D3D` | タブ: マウスを合わせたとき |
| `ribbonTabPressedBackground` | `#DBEFEC` | `#335453` | タブ: 押している間 |
| `ribbonTabUnderlineColor` | `#005A57` | `#75DED0` | いまは使っていない（下線は `ribbonAccentColor`） |
| `ribbonTabVerticalPadding` | `3` | `3` | タブの上下の余白 |
| `ribbonTopLineColor` | `#D1D1D1` | `#3B3F45` | リボンの下端の線 |

- **文字:** タブ、コマンド、グループ名はすべて `FlatUiSupport.ribbonFont()`。画面の標準の書体で、標準の大きさを使い、12 より小さくしない。
- **選択中のタブ:** 下線で示し、枠で囲まない。
- **キーボードの位置:** `ribbonAccentColor` の枠で示す。コマンドは 2 px、タブは文字を囲む 1 px。
- **アイコン:** 16・20・32 px の素材を持つ。単色のアイコンの線と、暗いテーマの色付きアイコンの線は、背景に対して 3:1 以上。明るいテーマの色付きアイコンは素材の色のまま使い、薄い面や補助の線には 3:1 より弱い色もある。無効のときは色をなくし、背景との差を 3:1 の近くまで弱める。もともと 3:1 より弱い面と線はそのままの差にする。明るい面の上に線があるアイコンは、線が面に沈まないように差を多めに残す。線の縁のぼかしは数えない。

## 3. 検証表

幅は、小さくできる最小のウィンドウ幅（`MainRibbonFrame.MINIMUM_SIZE`）、1280、1600、1920 px です。「標準」は File を除く 6 タブ、「文脈」は表示に応じて出る書式タブの全部です。

| 面 | 確かめること | 許す差 | 試験 |
|---|---|---|---|
| 標準、文脈 | ボタンの文字とグループ名が切れない。ボタンがグループからはみ出さず、重ならない（日英、4 つの幅） | なし | `RibbonVisualContractTest.nothingIsCutOrOverlapsOnAnyTabAtAnyWidth` |
| 標準、文脈 | 同じことを実画面で確かめる（日英、125% と 150%） | 文字の幅の丸め | `RibbonTabGuiAcceptanceTest.highDpiRibbonCommandFamiliesRemainContainedAndNonOverlapping` |
| 標準 | グループ名の下端が全タブでそろう。面の左右の余白が同じ | なし | `ModernRibbonPanelBandBaselineTest` |
| 標準、文脈 | 最小の幅でも全コマンドに届く | なし | `RibbonMinimumWidthTest` |
| 標準 | 狭い幅で畳まれたグループを、マウスとキーボードで開ける。Escape で閉じる | Project の畳む順は公開されていないので、microProject の順 | `RibbonTabGuiAcceptanceTest.narrowRibbonExposesCollapsedCommandsThroughMousePopup`、`RibbonTabGuiAcceptanceTest.narrowRibbonUsesReachableGroupProxiesInsteadOfATabLauncher` |
| タブ行 | 狭い幅でも File と選択中のタブが見え、残りは「…」から選べる | 「…」は microProject 独自 | `RibbonTabGuiAcceptanceTest.narrowTabStripKeepsFileAndSelectedTabVisibleAndExposesHiddenTabs` |
| コマンド、タブ | 描いた結果で、通常、マウスを合わせた、押した、選択中の 4 つが互いに違い、キーボードの位置も見える。文字は 4.5:1 以上、下線と枠は 3:1 以上（明暗） | 色の値 | `RibbonVisualContractTest.everyStateIsReadableAndDifferent` |
| アイコン | 無効のアイコンが灰色で、有効のときより弱く、線は 3:1 以上（明暗、16・20・32 px）。明るい面の上の線が見分けられる | 絵柄 | `DarkRibbonIconContrastTest.everyDisabledRibbonIconIsGrayAndWeakerButKeepsThreeToOne`、`DarkRibbonIconContrastTest.aDisabledRibbonIconKeepsItsInnerLines` |
| アイコン | 単色のアイコンが両方のテーマで、色付きのアイコンが暗いテーマで読める。素材がそろっている | 絵柄 | `DarkRibbonIconContrastTest`、`IconManagerRibbonIconTest`、`RibbonIconThemeContrastGuiAcceptanceTest` |
| テーマの切り替え | 作ったあとのリボンが新しいテーマの色になる | なし | `ModernRibbonPanelThemeTest` |
| File（Backstage） | 開くと作業画面を覆い、閉じるとリボンに戻る。左の一覧と各ページが崩れない | ページの内容は microProject のもの | `RibbonTabGuiAcceptanceTest.fileTabOpensBackstageAboveTheWorkspaceAndRestoresTheRibbon`、`ModernRibbonBackstageNavigationTest`、`BackstageOpenPageTest`、`BackstageInfoPageTest`、`BackstagePrintPageTest`、`BackstageSaveAsAndExportPageTest` |
| タイトル行 | 検索欄がタイトル行に収まり、左右のボタンが両端に残る。リボンの 3 通りの表示を切り替えられる | 検索欄はタイトル行の中央。基準の画像ではタブ行の右 | `OfficeChromeHeaderAlignmentTest`、`OfficeChromePanelVisualSmokeTest`、`OfficeChromeRibbonDisplayGuiAcceptanceTest` |
| 値 | 上の表がテーマの値と一致する | なし | `RibbonVisualContractTest.theSpecificationListsTheTokensOfTheTheme` |

`GUI acceptance` は `...GuiAcceptanceTest` を Windows の実画面で動かします。画像は実行ごとの成果物に残ります。

## 4. 基準の画像との比較

100% の寸法です。基準は OfficeTips の画像、microProject は 2026-12-27 の値です。

| 比べる点 | 基準 | microProject | 判定 |
|---|---|---|---|
| タイトル行の高さ | 33 px | 48 px | 意図した違い |
| タブ行の高さ | 30 px | 36 px | 意図した違い（日本語の文字の高さを確保） |
| コマンドの面の高さ | 119 px | 105 px から（内容で決まる） | 意図した違い |
| 選択中のタブ | 下線だけ | 下線だけ | 一致 |
| タブ行とコマンドの面の色 | 灰色と白 | `#F3F2F1` と白 | 一致（色の値は近似） |
| グループの区切り | 右端の細い線 | 同じ | 一致 |
| グループ名 | 面の下端に中央ぞろえ | 同じ | 一致 |
| 検索欄 | タブ行の右 | タイトル行の中央 | 意図した違い。新しい Office の配置に合わせた |

## 5. 意図した違い

- **色:** アクセントは青ではなく microProject の青緑（`ribbonAccentColor`）。タブ行の灰色は Microsoft の図から読み取った `#F0F0F0`（2026-10-05 に issue へ記録）に近い色です。
- **タイトル行の高さ:** 48 px。クイック アクセス、検索、ウィンドウの操作を 1 行に置くため、基準の画像（33 px）より高くしています。
- **コマンドの面の高さ:** 大きいボタン、グループ名、余白の合計で決まります。基準の画像より低い構成です。
- **アイコン:** 絵柄は MIT などの公開素材と自作です。Microsoft の絵柄、ロゴ、製品名は使いません。
- **Share、アカウント連携:** 提供しない機能のボタンは置きません。
