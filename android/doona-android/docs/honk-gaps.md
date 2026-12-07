# honk gaps in the Android client

Keep the control or field in place until the client can populate it. Each row lists the Kotlin files that carry its `honk-gap:<id>` comment, relative to `app/src/main/kotlin/dev/doona/android`. When a site is wired, remove its marker and path together. Multiple occurrences in one file count as one site. Check the ledger with `python3 tools/check-honk-gaps.py` from `android/doona-android`.

## Release blockers

`tun-reload` has no client marker: honk can refuse a reload under TUN. A generic apply or refresh failure does not identify that cause. honk (2026-12-07): wave 1, a synchronous 422.

| ID | Sites | Current behavior and wiring condition |
| --- | --- | --- |

## Approved scope

The owner approved these capabilities. A proposed route or payload below is not part of honk's current contract.

| ID | Sites | Current behavior and wiring condition |
| --- | --- | --- |
| local-network | `app/AppContainer.kt` | The running tunnel asks for nothing: honk reports no per-connection local-network cause, so a connection through a node on the local network that Android refused cannot prompt the permission. Imports, refreshes and probes are judged by Android without honk: while access is not allowed, a fetch that failed at `connection_failed` or `download_timeout`, or a probe that failed, whose dialled host is on the local network (the link's host, or the server of the node honk names, an address literal or a name the system resolver resolves to a local address) asks, and after a grant only that import, refresh or node runs again. honk names no dialled address, so a name honk resolves differently from the system resolver is judged by the system's answer; a `local_network` cause or the dialled address in the failure would make this exact. honk (2026-12-07): wave 2, `{dialed_ip, os_error}`. |
| daily-usage | `feature/model/RvUsage.kt` `feature/stats/RvStatsScreen.kt` | 今日用量, 已用流量 and the 下載 and 上傳 tiles draw honk's bytes per hour (`/x-honk/runtime/usage`, `granularity=hour`) by the phone's local hour. honk keeps no per-hour connection count, so 連線次數 keeps its empty state and 「—」. Fill it when an hour bucket carries one. honk (2026-12-07): wave 2, usage `connections`. |

## Deferred

| ID | Sites | Current behavior and wiring condition |
| --- | --- | --- |
| score-evidence | `feature/nodes/ui/RvScoreCard.kt` `feature/policies/RvGroupPage.kt` `feature/stats/StatsMapping.kt` | 統計's 綜合評分 card shows honk's `runtime.score` trial totals, summed over the Score groups, and the group page shows the group's `evaluated/candidates` coverage on its combined Score card and each member's coverage state (已比較, 評估中, 未比較, 已排除) on its rows and that card. honk gives these summed over TCP and UDP, with no per-network settled state, waits, challengers or relative speed, so split cards keep 「—」 and each network's choice has no settled state. Fill them when honk reports evidence per network. honk (2026-12-07): the TCP and UDP split is deferred. |

## Proposals and other client gaps

These rows record client behavior and wiring conditions, not approved API changes. Existing optional fields can also be absent from a response.

| ID | Sites | Current behavior and wiring condition |
| --- | --- | --- |
| node-history | `designsystem/rv/RvLatency.kt` `feature/model/HonkNodes.kt` `feature/nodes/RvNodeDetail.kt` `feature/nodes/RvNodesPage.kt` `feature/nodes/ui/RvNodeChips.kt` `feature/policies/RvPolicyScreen.kt` | Latest latency and its moving average can give a delta, not a sequence of samples. Stability ranking and history need per-node measurements over time. honk (2026-12-07): wave 4, the last 10 successes in the node detail. |
| node-order | `feature/policies/PoliciesViewModel.kt` | Policies keeps its own display order. honk will not add a native order (2026-12-07). |
| group-create | `feature/policies/RvGroupEditPage.kt` | The new-group form cannot commit its policy, members and outbounds. Enable Create when the client can write and validate the new group. honk (2026-12-07): wave 2, `POST /api/v1/groups` with non-empty `member_ids`. |
| sub-import-progress | `feature/subscriptions/RvSubAdd.kt` | The import indicator is indeterminate. Show downloaded bytes and a fraction only when the operation reports progress and a total. honk (2026-12-07): deferred. |
| sub-refresh-state | `feature/subscriptions/SubDetailViewModel.kt` | 立即更新 is disabled only while this page's own refresh runs; a refresh started from the list is refused by honk (409, Busy banner). Show it as running when a provider reports its refresh in flight. honk (2026-12-07): wave 1, `refreshing` and `refresh_operation_id`. |
| node-link-preview | `feature/subscriptions/RvAddNode.kt` | Local checks do not give parsed names, importable counts, skipped lines or core diagnostics. Fill these from a read-only preview, not a create call. honk (2026-12-07): wave 3. |
| config-compat | `feature/config/RvConfigOverviewPage.kt` | The skipped and partly applied counts show no value. The 已略過 list maps the warnings honk reports for omitted DNS rules, unparsed node and subscription entries, ignored group filters and unknown statements, each in its file; a row opens its line only when honk gives one. Other warnings (for example an ignored node option) are not listed, so the list is not complete. honk will not report what it skipped or applied in part (2026-12-07), so the counts stay empty and the warnings list is what doona shows. |
| config-create-include | `feature/config/ConfigRoutes.kt` | honk adds a file (`POST /config/sources`) only at a path an include already loads, and refuses any other path as an invalid value. 新增檔案 then names the include to add to the entry file and opens it there. Proposal: let one call create the file together with its include line, checked as one change, so a first-run configuration with no include can add a file. honk (2026-12-07): wave 3, `include_in` with `partial_replace`. |
| config-template-create | `feature/config/ConfigRoutes.kt` | Template and draft choices remain visible. honk will not add template creation (2026-12-07), so Create stays disabled; 範本's review applies a template to an existing configuration by replacing its file. |
| rev-restored-from | `feature/config/ConfigMapping.kt` `feature/config/RvConfigHistoryPage.kt` `honk/NativeRevisions.kt` | honk does not record which revision a restore activated: the restore's parent is the head before it. doona notes the source of each restore it makes in `no_backup/restored-revisions`; a restore it did not note names the one older revision with the same content hash, and shows 復原 alone when none or several match. Use the source revision when honk reports it. honk (2026-12-07): wave 2, `restored_from`. |
| dns-stats | `feature/diagnostics/DiagRoutes.kt` | Honk keeps no DNS statistics, so DNS 統計 counts the newest five pages of `/dns/log` (up to 1,000 records) and its caption says how many of the retained records that is. Use honk's totals when it serves them. honk (2026-12-07): wave 1, `GET /x-honk/dns/stats`. |
| dns-log-demand | `feature/diagnostics/DiagReads.kt` | Reading `/dns/log` does not start honk's DNS recorder, so in its automatic mode the log and DNS 統計 stay empty. When a read returns no record, doona reads `recording.dns_log.active` from the settings and, if it is false, says honk is not recording DNS queries. Record on demand needs honk to start the recorder in automatic mode when the log is read. |
| log-bodies | `feature/diagnostics/RvStreamScreens.kt` | 日誌檢視 shows each message as `/logs` sends it. honk discloses only audited static messages and bounded typed fields: any other message arrives as `[message withheld: not audited for native disclosure]`, so its record says only the time, level, target and typed fields. Show the text when `/logs` carries it. |
| runtime-mode | `feature/activity/RvActivityScreen.kt`, `feature/policies/RvPolicyScreen.kt`, `feature/policies/RvEffectiveConfigPage.kt` | 活動, 策略 and 生效設定 take the mode (and 活動 and 策略 全域's pin) from honk's `/x-honk/runtime/mode` only, not from the engine's or the settings' mode. Until honk answers that read, or after it fails, 活動's hero caption, its outbound card's 出站模式 row and main node, 策略's mode line and 生效設定's mode row show 「—」; 活動's card and 策略 keep 規則's rows, 策略's segmented control picks none, and the mode action stays disabled. They fill in once honk answers. |

## honk's other answers of 2026-12-07

These items have no client marker.

| ID | Sites | Current behavior and wiring condition |
| --- | --- | --- |
| effective-export | — | honk will not add a credential-free export: `GET /x-honk/config/export` masks only the listener secret. 生效設定's 複製 and 匯出 warn that the text holds node passwords, keys and subscription URLs, then give it. |
| sub-interval | — | Wave 1, `update_interval`. |
| log-level | — | Wave 1, `level_version` with If-Match. |
| statement-span | — | Wave 3, a statement `span`. |
| dns-upstreams | — | Wave 3, `dns/upstreams`. |
| template-impact | — | Wave 4, a diff on full validation. |
| exit-ip | — | Not in honk's reply; still open. |

Geo status and the update schedule are available whenever the embedded management API is ready, including in Standby. Only a running VPN arms the Android update timer.
