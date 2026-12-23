# Issue #952: 候補一覧と結果

Issue: https://github.com/tetsuji16/microProject/issues/952

検出: `-Xlint:rawtypes,cast,unchecked`（`:microproject_core` と `:microproject_ui` の `compileJava`、`contrib` は対象外）、匿名 `Comparator` の検索、値を 1 つ返すか 1 つ代入するだけの旧形式 `switch` 文の走査。
匿名 `Comparator` は残り 0 件（UI-6、UI-7 は PR #1361 で変換済み）。これまでの変換は PR #1101、#1206、#1361、#1827、#2482。
core の raw コレクション検索の一致は着手時点で 15 件（以前の概算は 24 件）で、下の表にすべて分類した。
`Serializer` などに残る `unchecked` だけの警告は、raw 型の宣言ではないため候補にしていない。

警告数（変換前 → 後）: `rawtypes` は ui 137 → 13、core 66 → 37。`unchecked` は ui 70 → 9、core 46 → 42。残りはスキップ行に対応する。

## core: 変換

| ファイル | シンボル | 種別 | 状態 |
|---|---|---|---|
| `Query` | `implements Factory<Object>` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `FieldDictionaryFactory`, `BarStylesFactory` | `AbstractObjectCreationFactory<Object>` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `FieldDictionary` | `map`, `MapIterator` 2 件 | raw 型・不要キャスト | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト）（`FieldDictionaryTest`） |
| `StaticSelect` | `toString` の `MapIterator` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `FieldConverter`, `ClassLoaderUtils` | `Class` 引数・戻り値 | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `ComparableSummaryVisitor` | `summary` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `CommonTransform`, `CommonTransformFactory`, `NodeModelFactory` | `Transformer` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `NodeSorter` | `fields` | raw コレクション | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `JobQueue`, `Project`, `AbstractMutableNodeHierarchy`, `NodeHierarchy` | `get*Listeners(Class)` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `Rate`, `ProjectData`, `WorkDay`, `WorkingCalendar`, `Interval` | `Comparable<Object>`（`Interval` は `Comparator<Object>` も） | raw 型 | 変換済み（`compareTo(Object)` はそのまま。`ModelOrderingContractTest`） |

## core: switch 式

| ファイル | シンボル | 種別 | 状態 |
|---|---|---|---|
| `TimesheetHelper` | `getTimesheetStatusStyle`, `getStatusName` | switch | 変換済み（`SwitchMappingContractTest`） |
| `Field` | `getSummaryType` | switch | 変換済み（`SwitchMappingContractTest`） |
| `DependencyType` | `toLongString` | switch | 変換済み（`SwitchMappingContractTest`） |
| `ExtendedPageFormat` | `getMargins`, `addAttributes` | switch | 変換済み（`SwitchMappingContractTest`） |
| `FileHelper`, `LocalSession` | `getFileExtension`, `getImporter` | switch | 変換済み（`SwitchMappingContractTest`） |
| `Dependency` | `calcReverseDependencyDate` | switch | 変換済み（core の依存関係・スケジュールのテスト） |
| `RecurringTaskGenerator` | 候補日の選択 | switch | 変換済み（`RecurringTaskGeneratorTest`） |
| `SummaryVisitorFactory` | Boolean の集計 | switch | スキップ: 一致しない値は switch を抜けて後続の処理へ進むため、式にすると制御の流れが変わる |

## exchange

| ファイル | シンボル | 種別 | 状態 |
|---|---|---|---|
| `ExternalDuration` | `xlsxUnit` | switch | 変換済み（`ExternalDurationUnitTest`） |

## ui: 変換

| ファイル | シンボル | 種別 | 状態 |
|---|---|---|---|
| `BaselineDialog`, `DependencyDialog`, `ProjectDialog`, `ResourceMappingDialog`, `ChangeWorkingTimeDialogBox`, `NewBaseCalendarDialog`, `CalendarDialogBox`, `ComponentFactory`, `LocaleDialog` | `JComboBox` / `ComboBoxModel` / `JList` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `DefaultFrameManager`, `FrameManager` | コンボボックス、`getAllFrames` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `ExtButtonFactory`, `PageSetup`, `PageSizes`, `ReportView`, `SimpleComboBoxEditor`, `SpreadSheet`, `TransformComboBox(Model)` | Swing の部品とモデル | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `ChartLegend` | トレースの `JList` と `ListRenderer` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `ResourceInformationDialog` | `new LinkedList<>()` 4 件 | raw コレクション | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `FieldDialog`, `LocaleDialog`, `CommonTable`, `MoneyEditor`, `LafManagerImpl`, `SpreadSheetModel`, `CommonSpreadSheetModel`, `TimeSpreadSheet(Model)` | `Class` / `Enumeration` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `DocumentFrame` | `documentCalendars`, `Workspace.views`, `getWorkspaceFor` の不要キャスト | raw コレクション・キャスト | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `GraphicManager` | `doNewProjectNoDialog`, `getActionSet`, `colorThemes` | raw コレクション | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `SpreadSheetUtils`, `Searchable`, `CommonSpreadSheet` | `Collection`/`List` の型、不要キャスト | raw コレクション・キャスト | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト）（`SpreadSheetUtilsTest`） |
| `UsageDetailView` | `(ArrayList)` キャスト | raw 型 | 変換済み（`(ArrayList<Field>)`） |
| `CommonSpreadSheet`, `NodeListTransferHandler`, `NodeCacheTransformer`, `AssignmentEntryPane` | `ListIterator`, `Enumeration`, `Transformer` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |
| `CommonSpreadSheet`, `TimeSpreadSheetModel`, `CoordinatesConverter`, `VisibleNodes` | `get*Listeners(Class)` | raw 型 | 変換済み（型引数のみ・消去後の記述子は不変。コンパイルと各モジュールのテスト） |

## ui: switch 式

| ファイル | シンボル | 種別 | 状態 |
|---|---|---|---|
| `FormSpec` | `atomic` | switch | 変換済み（`FormSpecParsingTest`, `FormLayoutJGoodiesParityTest`） |
| `MenuFactory` | `toKeyStroke` の先頭文字 | switch | 変換済み（`MenuKeyStrokeParsingTest`） |
| `TransformComboBoxModel` | `setView` の選択 | switch | 変換済み（`TransformSelectionMappingTest`） |
| `CacheEvent` | `getStringType` | switch | 変換済み（`CacheEventTypeNameTest`） |
| `ResourceIndicatorsComponent` | ライセンス別アイコン | switch | 変換済み（`ResourceLicenseIndicatorTest`） |

## スキップ

| ファイル | シンボル | 種別 | 状態 |
|---|---|---|---|
| `ScriptRunner` | `getProjectDescriptors`, `getUsers`, `getContexts` | raw コレクション | スキップ: 拡張向けの契約。監査台帳の既存理由 |
| `LiteProject`, `LiteResource`, `LiteResourcePool`, `LiteTask`, `Row` | raw のフィールド・getter・setter | raw コレクション | スキップ: 拡張向け `Serializable` DTO の raw descriptor を保持（監査台帳、候補 13–17） |
| `AssignmentService` | `remove(Collection, Object)` | raw コレクション | スキップ: `remove(Collection, Collection)` との呼び出しがあいまいになる（候補 7） |
| `HasTimeDistributedData` と実装 7 クラス | `childrenToRollup`, `rollupChildren` | raw コレクション | スキップ: `AssociationList` の要素型は `Association` で、型を付けると新しい unchecked キャストが要る |
| `Node`, `NodeBridge` | `getChildren` | raw コレクション | スキップ: 実体は `Vector<TreeNode>` で、呼び出し側は `List<Node>` として使うため新しい unchecked キャストが要る |
| `ValueObjectForIntervalTable`, `CostRateTable`, `CostRateTables` | 直列化用の `ArrayList` | raw コレクション | スキップ: POD の読み書き経路。型を付けると読み込み側に unchecked キャストが要る |
| `Field` | `writeInternal` の `Map` | raw コレクション | スキップ: `Object` からのキャストなので型を付けても unchecked になる |
| `ViewTransformer` | `getListeners(Class)` | raw 型 | スキップ: 既存の `ViewTransformerListenerTest` がリスナーでない `Class` を渡す契約を固定している |
| `ResourceSortOrderPanel`, `TaskSortOptionsPanel`, `TaskFormView` | `new JComboBox[n]` | raw 型 | スキップ: 総称型の配列は unchecked か抑制なしには作れない |
| `YesNoComboBoxEditor` | `raw.setRenderer` | raw 型 | スキップ: 既存の抑制付きの変換。直すには unchecked キャストが要る |
| `GraphModel`, `GraphRenderer`, `GanttRenderer`, `AbstractNetworkLayout`, `NetworkLayout` | `searchNode`, `updateShapes`, `getListeners` | raw 型 | スキップ: ネットワーク・グラフの描画と操作の契約（#748） |
| `GanttInteractor`, `GanttSelectionGeometrySupport`, `GraphInteractor` | switch 文 7 件 | switch | スキップ: 描画と操作の契約（#748） |
