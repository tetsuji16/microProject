# 安定版リリース手順

安定版の運用手順はここに集約します。workflow定義も参照してください:
[Release](../.github/workflows/release-and-pages.yml)、
[GUI acceptance](../.github/workflows/gui-acceptance.yml)。

## 候補とGUI確認

GUI-observableな挙動を変える修正では、PR段階で変更経路のfocused GUIを通します。docs-onlyやGUI挙動を変えないsource modernizationではfocused GUIを追加しません。安定版リリース時はexact SHAのfull gateを一度実行します。focused testが失敗したら原因を直し、該当するlocale/scaleを先に通してください。その後にfullを実行します。source-equivalentな証拠は、production・fixture・build入力の差分を調べて影響対象が変わっていない場合に限りcriterionの補助に使えます。安定版リリースのfull gateは常にその候補SHAで必要です。

full gateが失敗したら、同じ未修正SHAでfullを繰り返さず、該当artifactで原因を絞ります。修正後にfocused testを通し、新しい候補SHAでfullを一度実行します。

GUI Acceptance workflowの手動入力で、失敗したtest methodとlocale/scaleを再実行できます。入力値はworkflow定義に従います。次は日本語125%の例です。

```powershell
$branch = 'fix/calendar-exception-physical-routes'
$test = 'com.microproject.dialog.calendar.ChangeWorkingTimeDialogGuiAcceptanceTest.robotOpensWorkingTimeDialogAndCancelsWithoutCommit'
gh workflow run gui-acceptance.yml --ref $branch `
  -f gui_suite=smoke `
  -f gui_test_filter=$test `
  -f gui_test_locale=ja `
  -f gui_test_scale=1.25
gh run list --workflow gui-acceptance.yml --branch $branch --limit 5
```

該当runのログでtestの`STARTED` / `PASSED`または失敗を確認します。完了直後に、そのrun固有のJUnit・画面・診断artifactをsnapshotします。展開日時だけを実行日時と取り違えないよう、run ID・head SHA・開始/完了時刻・取得時刻を一緒に記録し、古いarchiveを今回の証拠として引用しません。

```powershell
$runId = Read-Host '今回のrun listに表示されたrun ID'
$run = gh run view $runId --json headSha,status,conclusion,createdAt,startedAt,updatedAt | ConvertFrom-Json
$expectedSha = Read-Host '候補SHA'
if ($run.headSha -ne $expectedSha) { throw "Run SHA $($run.headSha) differs from expected $expectedSha." }
if ($run.status -ne 'completed') { throw "Run $runId has not completed." }
$capturedAt = Get-Date -AsUTC -Format o
$stamp = Get-Date -AsUTC -Format yyyyMMddTHHmmssZ
$snapshot = Join-Path $env:TEMP "gui-evidence-$runId-$stamp"
New-Item -ItemType Directory -Force -Path $snapshot | Out-Null
$artifactName = "gui-audit-evidence-$runId" # Release runでは gui-acceptance-evidence-$runId-<leg> に変更
gh run download $runId --name $artifactName --dir $snapshot
if ($LASTEXITCODE -ne 0) { throw "Could not download GUI evidence for run $runId." }
[pscustomobject]@{ runId=$runId; headSha=$run.headSha; status=$run.status; conclusion=$run.conclusion; startedAt=$run.startedAt; completedAt=$run.updatedAt; capturedAt=$capturedAt; artifactPath=$snapshot } |
  ConvertTo-Json | Set-Content (Join-Path $snapshot 'run-provenance.json')
Get-ChildItem $snapshot -Recurse -File | Select-Object FullName,LastWriteTime
```

Release workflowのGUI artifact名は`gui-acceptance-evidence-$runId-<leg>`(legは`functional-1-of-4`〜`functional-4-of-4`と`visual`、beta smokeは`smoke`)、単独GUI workflowは`gui-audit-evidence-$runId`です。単独GUI workflowの定期実行と`gui_suite=full`の手動実行は、Release workflowと同じ`windows-gui-gate.yml`を5台で並行に動かすため、artifact名も`gui-acceptance-evidence-$runId-<leg>`になります。安定版のゲートと違い、長時間の操作耐久テストと日本語IMEのテストも含みます。安定版では、候補SHAで日本語100%の全機能テスト、英語100%の視覚テスト、ドイツ語100%の表示・入力・言語設定保存の3テストを実行します。ドイツ語は visual の成果物に含まれる `german-gate.json` で候補SHAと3メソッドを照合し、各メソッドの `.locale` が de-DE であることと、JUnit でスキップがないことを確認します。Release workflowはこのゲートを`windows-gui-gate.yml`で動かし、全機能テストをクラス単位で4つに分けて(`-PguiTestShard=k/4`)、視覚テストと合わせて5台のWindows runnerで並行に実行します(#2561)。分け方は`:microproject_ui:guiTestShardPlan -PguiTestExcludeResponsivenessSoak=true`で確認でき、4つ目は他の3つに入らないクラスをすべて実行します。どのlegもジョブログに各クラスの所要時間を表示します。日本語IMEの準備と、IMEを使う2件のテストは、同じ候補SHAの別のWindows runnerで並行に実行し、結果を同じrunの`gui-japanese-ime-<run_id>`に保存します(#1800)。リリースせずにゲートだけを確かめるときは`windows-gui-gate.yml`を手動で実行します。長時間の操作耐久テストは、同じ候補SHAを使う別のWindows runnerで並行に実行し、結果を同じrunの `gui-responsiveness-soak-<run_id>` に保存します。定期の全件監査は日本語100%の全機能テストに加えて、日本語125%と英語100%・125%の視覚テストを実行します。各実行の件数はworkflowのsummaryとJUnitで確認します。失敗・errorがゼロで、skipがある場合はゲートが許可した理由に該当することを確認します。公開候補の全件テストが落ちた場合は、対象メソッドを個別に通してから、新しい候補SHAで再実行してください。PR smokeや個別テストは対応する経路の証跡です。

Windows runnerの表示領域は1024x768です。150%では約683x512 logical pixels、実用縦幅は約480pxです。既存calendar journeyは親dialogを650x480、子dialogを636x415に制約します。nested viewportでは20回の物理wheelで180pxしか動かず、必要な250pxに届かなかったため、bounded上限を40回にしています。解像度を変えず、物理経路・assertionをskipまたは弱めないでください。通常unit suiteにはmacOS F2 root shortcut ownershipとtimezone間のcalendar GMT変換の回帰テストも含まれます。

## 公開せずに通しで確かめる

`rehearsal=true`で手動実行すると、安定版と同じジョブ（Windowsのパッケージ作成と、配布用に置いたMSIの実操作、全GUI、操作耐久、日本語IME）を同じSHAで動かします。公開のジョブは常にスキップされ、tag、GitHub Release、配布ページは作られません。ほかのジョブには書き込みの権限がありません。stable branchは要らず、PRのブランチや`master`をそのまま指定できます。Linux・macOSのパッケージも作るときは`-f build_unix_packages=true`を加えます。

```powershell
gh workflow run release-and-pages.yml --ref $branch `
  -f release_channel=stable `
  -f gui_suite=full `
  -f rehearsal=true
```

ファイルの台帳（`license-provenance.csv`）が古いときは、その検査だけがエラーと表示され、残りは先へ進みます。公開する実行では、同じ検査で止まります。実行番号を1つ使うので、次に公開する版の末尾の番号も1つ進みます。この実行で作るMSI（`windows-release-assets-<run_id>`）は配布しないため、配布するMSIの検証の代わりにはなりません。

## 安定版を一度だけ実行

open の `bug` issue と未マージ PR がともに 0 件であることを確認し、公開候補を取る直前にリモートの最新 `master` を取得します。最新のレビュー済み SHA を候補にします。公開直前にも workflow が同じ条件を確認します。以下はstable branchをローカルに作らず、`origin/master`のそのSHAを新規または既存stable branchへfast-forwardでpushする例です。まず同branchのrun一覧を確認し、queued/in-progressのReleaseがあれば新しい実行を開始しないでください。pushと手動dispatchを両方行うと二重run・異なるrun番号のversionになるため、どちらか一方だけ選びます。同じSHAが既にbranchにありpushで更新が起きない場合、再実行はpushではなく手動dispatchを使います。

```powershell
$branch = 'release/stable-0.0.25'
git fetch origin master
$candidateSha = (git rev-parse origin/master).Trim()
$existingRuns = gh run list --workflow release-and-pages.yml --branch $branch --limit 100 --json databaseId,status,headSha,displayTitle | ConvertFrom-Json
$activeRuns = @($existingRuns | Where-Object { $_.status -in @('queued','in_progress','waiting','requested','pending') })
if ($activeRuns.Count) { $activeRuns | Format-Table; throw 'A Release run is already queued or active for this branch.' }
git push origin "$($candidateSha):refs/heads/$branch"
gh run list --workflow release-and-pages.yml --branch $branch --commit $candidateSha --limit 5
```

pushの代わりに手動実行する場合は、既に存在するstable branchのSHAを確認してから一度だけdispatchします。Unix packageも明示的に有効にします。

```powershell
$branch = 'release/stable-0.0.25'
git fetch origin $branch
$candidateSha = (git rev-parse FETCH_HEAD).Trim()
$existingRuns = gh run list --workflow release-and-pages.yml --branch $branch --limit 100 --json databaseId,status,headSha,displayTitle | ConvertFrom-Json
$activeRuns = @($existingRuns | Where-Object { $_.status -in @('queued','in_progress','waiting','requested','pending') })
if ($activeRuns.Count) { $activeRuns | Format-Table; throw 'A Release run is already queued or active for this branch.' }
gh workflow run release-and-pages.yml --ref $branch `
  -f release_channel=stable `
  -f gui_suite=full `
  -f build_unix_packages=true
gh run list --workflow release-and-pages.yml --branch $branch --commit $candidateSha --limit 5
```

一覧からrun IDを選び、対象runのSHAが候補と一致することを確認して完了まで待ちます。

```powershell
$runId = Read-Host '今回のrun listに表示されたrun ID'
gh run watch $runId --exit-status
gh run view $runId --json headSha,status,conclusion,url,createdAt,updatedAt
```

stable branch pushではWindows・Linux x64・macOS Apple Siliconのpackage jobが同一runで動きます。full GUI、module tests、package、Windows launch/import確認、全platform packageが成功するまで公開されません。tagはworkflowがrun numberから作成するため、手動作成しないでください。

### open の bug と PR の件数の条件を外す

open の `bug` issue や未マージ PR が残っていても今の `master` を安定版として出すかどうかは、所有者だけが判断します。所有者の判断がない限り、この条件は外しません。条件を外すときは次の手順に従います。

1. 所有者が、残っている bug と PR を確認したうえで、安定版として出すことを issue か PR に書いて決めます。その判断へのリンクを理由に含めます。
2. 条件を外せるのは手動実行（`workflow_dispatch`）で `release_channel=stable` を選んだときだけです。stable branch への push で起きた実行では入力が渡らないため、件数の確認は今までどおり行われ、open の bug か PR があれば公開前に止まります。
3. stable branch を作るために push した場合は、その push で起きた Release run を `gh run cancel <run ID>` で取り消し、手動実行を一度だけ行います。二重 run にしないため、取り消しが完了してから dispatch します。
4. `waive_open_work_reason` に理由を入れて実行します。空のとき（空白だけのときも）は件数の確認が行われます。

```powershell
$branch = 'release/stable-0.1.0'
$reason = '所有者の判断: <issue または PR の URL>。open の bug は既知の問題として release notes に記載。'
gh workflow run release-and-pages.yml --ref $branch `
  -f release_channel=stable `
  -f gui_suite=full `
  -f build_unix_packages=true `
  -f waive_open_work_reason=$reason
```

実行すると、「Recheck the stable candidate and open work」ステップが open の bug と PR の件数と理由を `::warning::` で run の summary に出し、件数では止めません。公開する SHA が最新の `master` と一致するかの確認は、入力に関係なく行われます。そのほかのゲート（全 GUI 試験、パッケージの起動確認など）も変わりません。残っている bug は release notes の「既知の問題」に書きます。

## 公開後の確認

完了runのsummaryからtagを取得し、Release APIでassetとdigestを確認します。GitHub CLI `gh release view --json`に`isLatest`はありません。latest stableは`/releases/latest`のtagと照合します。公開するのは配布パッケージだけで、チェックサムはGitHubがassetごとに記録するSHA-256 digestを使います。バイナリは通常downloadしません。

```powershell
$tag = Read-Host '今回完了したrun summaryのtag'
$release = gh api "repos/tetsuji16/ProjectLibre/releases/tags/$tag" | ConvertFrom-Json
$latest = gh api repos/tetsuji16/ProjectLibre/releases/latest --jq .tag_name
$assets = @{}; foreach ($asset in $release.assets) { $assets[$asset.name] = $asset }
$release | Select-Object tag_name,target_commitish,html_url
"latest stable: $latest"
gh api "repos/tetsuji16/ProjectLibre/git/ref/tags/$tag"
$version = $tag -replace '^v',''
$required = @('microProject-latest.msi', 'microProject-latest-app-image.zip', "microProject-$version-linux-x64.zip", "microProject-$version-macos-aarch64.zip")
$missing = @($required | Where-Object { -not $assets.ContainsKey($_) })
if ($missing.Count) { throw "Missing release assets: $($missing -join ', ')" }
$unexpected = @($assets.Keys | Where-Object { $_ -notin $required })
if ($unexpected.Count) { throw "Unexpected release assets: $($unexpected -join ', ')" }
if ($latest -ne $tag) { throw "Latest stable tag is $latest, expected $tag" }
$required | ForEach-Object { "$($assets[$_].digest)  $_" }
```

tag refがannotated tagなら、ref objectをGit tag APIで解決し、commit SHAが対象runの`headSha`と同じことを確認します。安定版ReleaseのWindows/Linux/macOS assetとAPI digestを記録します。Linux/macOS packageを生成しない安定版では、`$required`から該当2件を除いて確認します。workflow内のWindows packaged launch/import checksも成功していることを確認してください。

成功済みexact-SHA runでplatform package生成まで成功し、Releaseへのasset追加だけ漏れた場合は、同じrunの`package-linux-x64` / `package-macos-aarch64` artifactを補充元として使えます。このasset-only修復ではfull GUIを繰り返しません。補充前にrun ID・head SHA・artifact名を照合し、追加した各ファイルの名前とSHA-256を記録します。補充後のRelease API digestがartifactのSHA-256と一致することを確認し、検証結果を同じrun ID/SHAに結び付けます。

issueを閉じる場合は公開後、凍結した各acceptance criterionをevidence packetと照合します。参照issueがopenであることだけを未達の根拠にしません。
