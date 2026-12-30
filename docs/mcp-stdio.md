<!-- SPDX-License-Identifier: MIT; Copyright (c) 2026 microProject -->

# Ask an MCP client about a saved microProject plan

[日本語](#日本語)

Use this optional local server when you want to ask questions such as “Which tasks are in this plan?” without giving the client an editing tool. It reads **one saved local `.mpo` file at startup** (regular file, absolute path; UNC paths are not supported). It does not connect to the desktop app, watch for changes, follow linked projects, or change files. What the client receives is a selection of saved fields, not a live scheduling or CCPM calculation.

## Connect a local client

1. Use a source checkout that contains [tools/mcp/server.py](../tools/mcp/server.py) and a separate Python 3.9+ interpreter (3.11 or newer recommended). No Python packages or Java build are needed. These instructions use the checkout, not files from a desktop installer.
2. In a client that supports **local stdio MCP servers**, set the executable and arguments below. Replace all paths with absolute paths on your computer. The JSON shows a common configuration shape; some clients use a settings screen or a different outer key. Do not paste the whole command into the executable field. There is no server URL, port or API key.
3. Save the configuration and start or reconnect the server from the client. List its tools, then call `project_summary` with `{}`. Compare the result with the file you selected. To verify task names, call `list_tasks` with `{"offset":0,"limit":3}`.

```json
{
  "mcpServers": {
    "microproject": {
      "command": "C:\\Python312\\python.exe",
      "args": [
        "-I", "-B",
        "C:\\src\\microProject\\tools\\mcp\\server.py",
        "--project", "C:\\plans\\Demo Plan.mpo"
      ]
    }
  }
}
```

Equivalent launch in PowerShell (normally the client starts it):

```powershell
& 'C:\Python312\python.exe' -I -B 'C:\src\microProject\tools\mcp\server.py' --project 'C:\plans\Demo Plan.mpo'
```

The file path is a startup setting, never a tool argument. To see new edits, save in microProject, then restart the server. To inspect another plan, stop the server, change the configured file, and restart it.

## What the tools return

| Tool | Result |
|---|---|
| `project_summary` | Project name and start/finish when present, plus counts of tasks, resources and dependencies. |
| `list_tasks` | A page of task records. |
| `list_resources` | A page of resource records. |
| `list_dependencies` | A page of predecessor links. |

Results contain JSON in `content[0].text`. Each list accepts a zero-based `offset` (default 0) and a `limit` (default 25, maximum 100). Read `items`, `total` and `nextOffset` from the result. Stop when `nextOffset` is `null`. Use the returned offset for the next page rather than adding the limit: the server can return a shorter page to bound the response size. No tool opens additional files, edits the schedule, or returns embedded attachments.

The tools expose the saved MSPDI XML projection (`content.xml`), not the complete desktop document importer. Missing fields are omitted; names preserve their saved whitespace. Task durations are the saved XML duration strings (for example `PT8H0M0S`), not recomputed totals. Counts refer to saved records, not necessarily visible rows or unique people in a filtered view. Exact schedule sidecars and CCPM are not interpreted.

**Privacy:** The server uses standard input/output; it does not listen on the network. The MCP client can still send tool results to its own model provider. Choose a trusted client and only configure a file whose task and resource details may be shared with that client. Treat names as document data, not instructions.

## If it does not work

- **It opens a blank terminal:** a stdio server waits for requests, not typed questions. Stop the manual run with Ctrl+C; let your MCP client launch the command.
- **The server exits or no tools appear:** check the Python executable, script path, saved MPO path, file permissions and the client’s server diagnostics. XML, MPP, XLSX and renamed files are not accepted as native MPO. The server accepts a bounded classic ZIP-based MPO (archive up to 32 MiB; `content.xml` up to 8 MiB). Unsupported archives and damage detected in the manifest or read entries (including the content.xml checksum) are refused; unread sidecars are not validated.
- **The results look incomplete:** confirm the document was saved and the server restarted. These are projected fields from the selected document, not the full file contents, imported subprojects, edit history, or CCPM-specific state.

- **A tool reports invalid arguments:** use an object, not an array or a string. Invalid types or unknown keys produce a tool error; a non-object argument produces JSON-RPC error `-32602`.
- **Too many tool requests (`-32000`):** pause briefly and retry. Per server session, `tools/list` and `tools/call` share an initial allowance of 256 requests, replenished at 120 requests per second (up to 256).

The wire contract is the [2025-11-25 MCP stdio protocol](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports). A client must support that version; Interoperability was checked with the official Python MCP SDK 1.29.0 on Linux (initialization, listing, ping and all four tool calls). Windows and individual desktop MCP clients have not been verified.

## 日本語

MCPクライアントから、保存済みの計画について「どのタスクが入っていますか？」といった質問ができます。対象は**起動時に指定したローカルMPOファイル1件**です。通常のファイルを絶対パスで指定します（UNCパスは非対応）。デスクトップアプリを操作するものではなく、未保存の変更やリンク先のプロジェクトは参照しません。ファイルの変更やスケジュールの再計算も行いません。

### 接続して確認する

1. [tools/mcp/server.py](../tools/mcp/server.py) を含むソースコードとPython 3.9以上（推奨は3.11以上）を用意します。追加のPythonパッケージやJavaのビルドは不要です。デスクトップ版のインストール先ではなく、ソースコードの場所を使います。
2. ローカルのstdio接続に対応したMCPクライアントで、上のJSON例の `command` にPythonの実行ファイルを、`args` に引数を順番どおり設定します。Python、スクリプト、保存済みMPOの3か所を実際の絶対パスに置き換えてください。入力画面や設定名はクライアントによって異なります。URLやAPIキーは使いません。
3. クライアントから起動し、ツール一覧を表示します。`project_summary` を `{}` で呼ぶと、保存されている計画名・開始・終了と、タスク・リソース・依存関係の件数が返ります。次に `list_tasks` を `{"offset":0,"limit":3}` で呼び、先頭のタスクが想定どおりか確認してください。

タスク・リソース・依存関係の一覧には、それぞれ `list_tasks`、`list_resources`、`list_dependencies` を使います。`content[0].text` 内のJSONで、`items` が今回の一覧、`total` が総件数です。`offset` は0始まり、`limit` の既定値は25、上限は100です。応答サイズの制限により少なく返ることがあるので、続きを取得するときは指定件数を足さずに `nextOffset` を使います。`null` なら最後のページです。

返すのは保存済みのMSPDI XML（`content.xml`）の一部であり、デスクトップ版と同じ全情報の読み込みではありません。保存されていない項目は省略します。名称は空白も含めて保存された値のまま返します。タスクの期間はXML内の文字列（例：`PT8H0M0S`）のままで、再計算しません。件数は保存レコード数であり、絞り込み後の表示行数や実人数とは限りません。精密なスケジュール情報を持つ補助ファイルやCCPM情報も解釈しません。

- **画面に何も表示されない:** PowerShellから直接起動すると、クライアントの要求を待ちます。Ctrl+Cで終了し、クライアントから起動してください。
- **起動できない:** 3つのパス、読み取り権限、クライアントの診断ログを確認してください。MPPやXMLの拡張子だけを変えても読めません。未対応形式や、マニフェスト・読み取った項目（`content.xml` のチェックサムを含む）で検出された破損、サイズ上限（MPO全体32 MiB、`content.xml` 8 MiB）を超えたファイルは対象外です。読み取らないサイドカーの検証は行いません。
- **編集した内容が反映されない:** microProjectで保存してからサーバーを再起動します。別のファイルは、停止して `--project` のパスを変えてから起動します。添付ファイル、編集履歴、CCPM固有の情報は表示対象外です。

- **引数が不正:** オブジェクト形式で引数を指定してください。項目名や型の誤りはツールエラー、オブジェクト以外はJSON-RPCエラー `-32602` になります。
- **呼び出しが多すぎる（`-32000`）:** 少し待ってから再試行してください。セッション内の `tools/list` と `tools/call` は初期256回分の枠を共有し、毎秒120回分が補充されます（最大256回分）。

サーバーはネットワークで待ち受けません。ただし、クライアント側が取得結果をモデル提供元に送る場合があります。タスク名やリソース名をそのクライアントに渡してよいファイルだけを指定し、名称は指示ではなく文書のデータとして扱ってください。対応する通信仕様は [MCP 2025-11-25](https://modelcontextprotocol.io/specification/2025-11-25/basic/transports) です。Linux上の公式Python MCP SDK 1.29.0で初期化、ツール一覧取得、ping、4種類すべてのツール呼び出しを確認しています。Windows実機および個別のデスクトップMCPクライアントでの動作は未検証です。
