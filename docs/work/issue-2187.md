# Issue #2187: [MSP互換] MPP書き出しの実現性と往復検証基準を定める

## 調査結果サマリ

**結論: Go/No-Go = No-Go (現時点では実装不可)**

MPXJ（microProjectが採用しているMPP読込ライブラリ）は**MPP書き出しをサポートしていない**。公式FAQで明言されており、代替としてMSPDI XMLを推奨している。

## 詳細調査結果

### 1. MPXJ (現在の依存関係: net.sf.mpxj:mpxj:16.11.0)

| 項目 | 結果 |
|------|------|
| MPP読込 | ✅ 完全サポート (Project 98〜2021/365) |
| MPP書き出し | ❌ **非対応** |
| 公式見解 | "Not at present. Although it is technically feasible... the knowledge we have of the file structure is still relatively incomplete... You are therefore probably better off using MSPDI which does support the full range of data items present in an MPP file." |
| 利用可能なWriter | MPXWriter, MSPDIWriter, PlannerWriter, SDEFWriter, PrimaveraPMFileWriter, JsonWriter |
| ライセンス | GNU LGPL |

### 2. Aspose.Tasks (商用ライブラリ)

| 項目 | 結果 |
|------|------|
| MPP読込/書き出し | ✅ 完全サポート |
| ライセンス | **商用 (有償)** - 無料版なし、試用版のみ |
| "FOSS" 版 | "Coming soon" (2026年12月時点で未リリース) |
| Maven公開 | Aspose専用リポジトリのみ (ライセンス必須) |

### 3. pymppwriter (Python, MIT License)

| 項目 | 結果 |
|------|------|
| MPP書き出し | ✅ (MPP14形式、Project 2010〜365) |
| アプローチ | テンプレート&パッチ方式 (既存MPPをベースにストリーム書き換え) |
| 前提条件 | **ライセンス付きMS Projectで作成したテンプレートMPP必須** |
| 対応範囲 | タスク、依存、リソース、割当、カレンダー、カスタムフィールド等 |
| 未対応 | リソースレート/コスト、基準計画、タイムフェーズデータ |
| 適用可否 | ❌ スタンドアロンJavaデスクトップアプリには不適 (Python、テンプレート必須、α版) |

### 4. Apache POI

| 項目 | 結果 |
|------|------|
| MPP対応 | ❌ 未対応 (Excel/Word/PowerPointのみ) |

### 5. MSPDI XML (Microsoft Project Data Interchange)

| 項目 | 結果 |
|------|------|
| 形式 | Microsoft文書化済みXMLスキーマ |
| MPXJ対応 | ✅ 読み書き両方完全サポート |
| MS Project対応 | ✅ Project 2002以降で読み書き可能 |
| 制約 | **ビュー/表示設定(バースタイル、テーブル、フィルタ等)は含まれない** |
| スケジュールデータ | タスク、リンク、カレンダー、制約、リソース、割当、作業時間等は完全対応 |

## 方向性と制約の整理

| 経路 | 方向 | 実現性 | 主な制約 |
|------|------|--------|----------|
| MPP → microProject | 読込 | ✅ 実装済み | - |
| MSPDIXML → microProject | 読込 | ✅ 実装済み | - |
| microProject → MSPDIXML | 書き出し | ✅ 実装済み (ProjectWriterFactory) | ビュー設定は失われる |
| microProject → MPP | 書き出し | ❌ **実装不可** | ライブラリ未存在、商用不可、テンプレート必須 |
| microProject → MPO | 保存 | ✅ ネイティブ形式 | 全機能保持 |

## Go/No-Go 判断根拠

**No-Go 理由:**
1. **スタンドアロン配布可能なMPP書き出しライブラリが存在しない** (MPXJ非対応、Asposeは商用、pymppwriterはPython+テンプレート必須)
2. **MPXJメンテナ自身が「MSPDI XMLを使うべき」と推奨** しており、将来的なMPP書き出し実装の見込みも低い
3. **ライセンス制約**: 商用ライブラリ依存はプロジェクト方針(スタンドアロン、MITライセンス)に反する
4. **テンプレート方式(pymppwriter)** はユーザーのProjectライセンスとインストールを前提とし、スタンドアロン配布の原則に反する

## 推奨アクション

1. **MPP書き出し機能は実装しない** (「未対応・実現性確認待ち」のまま維持)
2. **MSPDI XML書き出しを公式な相互運用フォーマットとして文書化・推奨** する
3. **MPOを独自機能の正式な保存形式として維持** する (#1846)
4. ユーザー向けドキュメントに「MPP保存は非対応。相互運用にはMSPDI XML(.xml)またはMPO(.mpo)を使用してください」と明記

## 残る検証要件 (実装を見送るため不要)

- Windows版 Project Professional 2024 / 365での往復試験
- 合成MPPでのモデル・表示項目照合

## 参照ドキュメント

- MPXJ FAQ: https://www.mpxj.org/faq/ (「Can I use MPXJ to write MPP files?」)
- MPXJ Supported Formats: https://www.mpxj.org/supported-formats/
- MPXJ How-to Convert: https://www.mpxj.org/howto-convert/
- pymppwriter: https://github.com/kevinmcaleer/pymppwriter
- Aspose.Tasks: https://products.aspose.com/tasks/
- Microsoft MSPDI Documentation: https://learn.microsoft.com/en-us/office-project/xml-data-interchange/

## 完了条件

- [x] スタンドアロンの実装候補、ライセンスと制約、Go/No-Go判断、残る検証要件を記録した
- [x] 実装に進まない判断とし、実験扱いとしないことを記録した
- [x] MPO の独自機能、旧MPOの読込と保存時のみの移行、および既存のMPP読込/MSPDIの振る舞いを損なわない

---

**調査日**: 2026-12-14  
**調査者**: Hermes Agent (cron job)  
**コミット**: 05436f099 (origin/master)