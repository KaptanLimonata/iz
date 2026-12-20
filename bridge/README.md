# IzBridge

The PC side of the Claude bridge (architecture/claude-bridge.md): an MCP server in C# (.NET 10) with the
official C# MCP SDK (`ModelContextProtocol.AspNetCore`), reaching İz on the phone through adb and İz's content
provider, or over the tailnet through the phone entry. The provider contract is `IzBridge/Phone/ProviderContract.cs`.

- `IzBridge/`: the server. `Phone/` (contract, adb command builder, real phone), `Storage/` (DPAPI, snapshot,
  queue, operation and full backups, tokens, logs), `Core/` (config, validation, the write path), `Mcp/IzTools.cs`
  (the 18 tools of section 4), `Http/BridgeHost.cs` (three loopback entries with their own tokens: local, Duet, phone), `Cli.cs`.
- `IzBridge.Tests/`: xunit tests against a fake phone that follows the contract.
- Build output goes to `local/developer/bridge/build/` (`Directory.Build.props`), outside git.
- The bridge talks to exactly one phone over USB, by its adb serial, read from the environment variable
  `IZ_PHONE_SERIAL` (the serial `adb devices` shows: a USB serial, `emulator-5554` or `host:port`; 1-64 characters of
  `[A-Za-z0-9._:-]`). Set it once for your Windows account with `setx IZ_PHONE_SERIAL <serial>` and open a new terminal
  (`setx` reaches only processes started after it; the logon task picks it up at the next logon). Without it the server
  still runs and syncs over the tailnet, with the USB path off (`log.txt` says so); `phone pair`, `restore`,
  `cleanup-v02` and `restore-trackers` refuse to run and say what to set. `install.ps1` notes when it is unset.

## Commands

```
cd bridge
dotnet test IzBridge.Tests
dotnet build IzBridge -c Release
IzBridge.exe [--data DIR] [--adb PATH] serve | token local|duet | undo REQUESTID | restore full-YYYY-MM-DD|v02-cleanup-YYYY-MM-DD | backup export ZIP | cleanup-v02 | restore-trackers v02-cleanup-YYYY-MM-DD [FIELD ...] | setup | duet off | duet rotate-key | phone pair | phone off
```

`--data` defaults to `%LOCALAPPDATA%\IzBridge`. Tests and local trials use a folder under `local/developer/bridge/`.

`cleanup-v02` and `restore-trackers` are the one-off v0.2 cleanup (`architecture/tracking.md` section 1, "v0.2 temizliği"): only the user runs them, from this computer; they are not among Claude's tools. `cleanup-v02` lists the fields, writes the permanent `backups/v02-cleanup-YYYY-MM-DD.zip.dpapi`, reads it back and checks every record, asks for the number of fields, has İz delete in one transaction and checks the counts again. Retention never removes that file; `backup export` includes it.

## Installing on this computer

Run in your own PowerShell terminal (not from inside an app's sandbox, where `%LOCALAPPDATA%` can be a private copy):

```
powershell -ExecutionPolicy Bypass -File bridge\install.ps1
```

It publishes the server to `%LOCALAPPDATA%\IzBridge\bin`, creates the logon task `IzBridge` (Task Scheduler, limited
rights, a persistent system setting; an existing one is updated), starts the server once, registers it with Claude Code
(`claude mcp add --transport http --scope user iz http://127.0.0.1:47801/mcp` with the entry token as `Authorization`
header; the token is read into memory only, never printed or written by the script) and checks: the server listens on
`127.0.0.1:47801`, `:47802` and `:47803` only (ports from `bin\tracking.json` `bridge`), the task, `claude mcp list`. Undo:

```
powershell -ExecutionPolicy Bypass -File bridge\uninstall.ps1
```

It removes the task, the Claude Code entry, the running server and `bin`; the data in `%LOCALAPPDATA%\IzBridge`
(backups, snapshot, queue, tokens, logs) stays. Both take `-InstallRoot`, `-TaskName`, `-McpName` for a trial in
another folder, `-SkipTask`, `-SkipMcp`; `install.ps1` also `-AdbPath`.

## The Duet tunnel

`IzBridge.exe setup` checks that Tailscale is installed and signed in (else it says what to do), points Tailscale Funnel
(port 443 by `duet.json`) at the Duet entry `127.0.0.1:47802`, and prints the connector address with the Duet key in
it, `https://<DNSName>/mcp/<key>`, for claude.ai's custom connector (it has no key field); the address is shown on screen
only and written to no file or log. `IzBridge.exe duet off` turns the funnel off and closes the Duet entry (it stays
closed after a logon); `IzBridge.exe duet rotate-key` replaces the key, refuses the old one from the next request on and
prints the new address. The Duet entry accepts a request only with its key, in the path (`/mcp/<key>`) or in
`Authorization: Bearer`, compared in constant time, and with a client address, from the tunnel's `X-Forwarded-For`,
inside Anthropic's published outbound ranges (`IzBridge/duet.json`, with its source); the local entry takes its key only
in the header. `access.log` has the entry, address, MCP method and tool and the result, never a path, a key or content.

İz can open and close Duet too (architecture/claude-bridge.md section 7, "Claude bağlantısı İz'de"): its round carries
`duetRequest` (`{"id","want":"on"|"off"}`) and `duetUrlSha256`; the bridge applies a request once (`duet-request` keeps
the last one with its result code: `done`, `tailscale`, `ranges` or `funnel`), runs setup's and duet off's steps without
the screen, and answers the round's `duet` part: `open`, `funnel` (`on`, `off`, `unknown`, read from
`tailscale funnel status --json` at start, after a request, when the `duet-off` mark changes and every
`bridge.duetCheckMinutes`), `url` (the address with the key, left out while İz holds the same one, `null` when closed),
`lastAccessAt` (`duet-last`: the last Duet request that got 200) and `request`. log.txt gets only
`duet on (phone): <code>`; Tailscale's own text never reaches the answer or a log.

## The phone entry (tailnet sync, architecture/claude-bridge.md section 7)

The third loopback entry, `127.0.0.1:47803` (`bridge.phonePort`), is not MCP: it takes only `POST /phone/sync` from İz,
which Tailscale Serve forwards from the tailnet (`https://<computer>.<tailnet>.ts.net:8443`, `bridge.servePort`). It wants
the phone key (`token-phone`; the local and Duet keys do not pass there, the phone key passes nowhere else), Serve's
`Tailscale-User-Login` header (`bridge.phoneRequireIdentityHeader`, default true) and a body within `bridge.syncMaxBytes`.
A round writes the snapshot (with İz's `backupSha256`), the `days` that `get_day` answers from, and the results of
queued writes; the answer hands out the queue's first `bridge.syncMaxOps` writes. Off the cable an edit takes its
operation backup from the snapshot and carries it to İz as `expectedBefore`.

`IzBridge.exe phone pair` (phone on USB) checks Tailscale, opens Serve (`tailscale serve --bg --https=8443
http://127.0.0.1:47803`), writes host, port and a new key to İz's `pair` path and waits for İz's trial round; the key is
never printed. `IzBridge.exe phone off` closes Serve (`tailscale serve --https=8443 off`) and leaves the `phone-off` mark:
the phone entry then refuses every request. At start the server compares this computer's tailnet name with the paired
one; when it changed, `get_status` carries `phoneNotice` (run `phone pair` again). The tests use a fake `tailscale`.
