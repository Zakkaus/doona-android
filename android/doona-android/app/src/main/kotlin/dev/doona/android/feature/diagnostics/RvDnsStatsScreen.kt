package dev.doona.android.feature.diagnostics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import dev.doona.android.R
import dev.doona.android.designsystem.rv.RV_NO_VALUE
import dev.doona.android.designsystem.rv.Rv
import dev.doona.android.designsystem.rv.RvCard
import dev.doona.android.designsystem.rv.RvCardNote
import dev.doona.android.designsystem.rv.RvControlLine
import dev.doona.android.designsystem.rv.RvEndValue
import dev.doona.android.designsystem.rv.RvFadeThrough
import dev.doona.android.designsystem.rv.RvFigure
import dev.doona.android.designsystem.rv.RvFootnote
import dev.doona.android.designsystem.rv.RvGutter
import dev.doona.android.designsystem.rv.RvLatencyScale
import dev.doona.android.designsystem.rv.RvLatencySpread
import dev.doona.android.designsystem.rv.RvLegendItem
import dev.doona.android.designsystem.rv.RvMeter
import dev.doona.android.designsystem.rv.RvMeterTrack
import dev.doona.android.designsystem.rv.RvProgress
import dev.doona.android.designsystem.rv.RvRow
import dev.doona.android.designsystem.rv.RvSegmented
import dev.doona.android.designsystem.rv.RvSpace
import dev.doona.android.designsystem.rv.RvStatRow
import dev.doona.android.designsystem.rv.RvStatsSize
import dev.doona.android.designsystem.rv.RvText
import dev.doona.android.designsystem.rv.RvUsageSize
import dev.doona.android.designsystem.rv.rememberRvFormat
import dev.doona.android.feature.stats.RvStatsFigure
import kotlin.math.ceil

/**
 * DNS 統計 (doona web's DNS › 統計, `features/dns/Analysis.tsx`): the rates and outcomes from honk's counters
 * ([totals], 「—」 without them), the latencies and rankings over the loaded pages of `GET /dns/log`, and the cache's
 * `usage` from `GET /dns/cache`. The key-stats card's closing lines say since when honk counts and how many of the
 * [retained] records were loaded. Then the web's
 * cards in the library's parts: its fact strip as key-stats rows (中位數, P95, 快取命中率, 失敗率 of the uncached);
 * 上游查詢的延遲, the web's beeswarm as the library's latency dots ([RvLatencySpread]) on the web's log axis, each lookup
 * that reached an upstream in its outcome's colour, the outcomes' key,
 * a row per upstream with its count and median, and 開啟 DNS 設定檔; 回應結果, 統計's 分流比例 card
 * body under a section title, over the four outcomes ([RvMeter]); 查詢排行 by device or by domain, the [TOP] most asked, a row each with its count
 * and the web's bar under it ([RvMeterTrack], against the most asked), the rest counted under the card; and 快取狀態, the entries against the
 * capacity as the progress bar, what the cache keeps, and 檢視快取.
 */
@Composable
internal fun RvDnsStatsScreen(
    records: List<RvDnsLogRecord>,
    retained: Int,
    cache: RvDnsCacheUsage?,
    byDomain: Boolean,
    onByDomain: (Boolean) -> Unit,
    onBack: () -> Unit,
    onDnsConfig: () -> Unit,
    onViewCache: () -> Unit,
    unrecorded: Boolean = false,
    totals: RvDnsTotals? = null,
) {
    val s = remember(records) { RvDnsStats(records) }
    val samples = s.upstreams.flatMap { it.second }.sortedBy { it.ms }
    val all = samples.map { it.ms }
    val upstream = samples.size
    val unit = stringResource(R.string.rv_stats_ms)
    val fmt = rememberRvFormat()
    val since = totals?.let { stringResource(R.string.rv_diag_stats_since_note, "${fmt.date(it.sinceMs)} ${fmt.time(it.sinceMs)}") }
    val loaded = if (records.isEmpty()) null else stringResource(R.string.rv_diag_stats_samples_note, s.loaded, retained)
    RvDiagPage(stringResource(R.string.rv_diag_dns_statistics), onBack) {
        // Without a record or a counter every figure would be 「—」: say why instead, and keep the cache's own state.
        if (records.isEmpty() && totals == null) {
            RvGutter { RvDnsLogEmpty(unrecorded) }
            Cache(cache, onViewCache)
            return@RvDiagPage
        }
        val keyStats: @Composable () -> Unit = {
            RvCard {
                RvStatRow(stringResource(R.string.rv_diag_median), rvMs(median(all)))
                RvStatRow(stringResource(R.string.rv_diag_p95), rvMs(all.getOrNull(ceil(all.size * P95).toInt() - 1)))
                RvStatRow(stringResource(R.string.rv_diag_cache_hit_rate), percent(totals?.cached, totals?.lookups))
                RvStatRow(stringResource(R.string.rv_diag_failure_rate), percent(totals?.failed, totals?.resolved))
                val noLatency = if (samples.isEmpty()) stringResource(R.string.rv_diag_stats_no_latency) else null
                val notes = listOfNotNull(noLatency, since, loaded)
                if (notes.isNotEmpty()) Column(Modifier.padding(bottom = RvSpace.rowPadding)) { notes.forEach { RvCardNote(it) } }
            }
        }
        if (records.isEmpty()) {
            RvGutter { keyStats() }
            Outcomes(totals) { RvDnsLogEmpty(unrecorded) }
            Cache(cache, onViewCache)
            return@RvDiagPage
        }
        RvGutter { keyStats() }
        RvDiagSection(pluralStringResource(R.plurals.rv_diag_upstream_latency, upstream, upstream))
        RvGutter {
            RvCard {
                val ink = outcomeInk()
                // With no upstream's row under it the legend keeps the card's padding itself.
                val foot = if (s.upstreams.isEmpty()) RvSpace.rowPadding else RvSpace.none
                Column(Modifier.padding(start = RvSpace.rowPadding, top = RvSpace.rowPadding, end = RvSpace.rowPadding, bottom = foot), verticalArrangement = Arrangement.spacedBy(RvSpace.tight)) {
                    RvLatencySpread(all, null, "", median(all), unit, dotColors = samples.map { ink.getValue(it.outcome) }, scale = RvLatencyScale.Log)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(RvUsageSize.legendItemGap)) {
                        listOf(RvDnsOutcome.Answered, RvDnsOutcome.NoSuchName, RvDnsOutcome.Failed).forEach { RvLegendItem(ink.getValue(it), outcomeLabel(it)) }
                    }
                }
                s.upstreams.forEach { (name, values) ->
                    val m = median(values.map { it.ms })
                    RvStatRow(name, pluralStringResource(R.plurals.rv_diag_upstream_median, values.size, values.size, rvMs(m)))
                }
            }
            RvCard { RvDiagNavRow(R.drawable.rv_sym_dns, stringResource(R.string.rv_diag_open_dns_configuration), onClick = onDnsConfig) }
        }
        Outcomes(totals)
        Ranking(s, byDomain, onByDomain)
        Cache(cache, onViewCache)
    }
}

/**
 * 回應結果, in 統計's 分流比例 grammar: honk's cache hit rate as the figure, and a meter each for the four outcomes with
 * its count since honk started counting, filled to its share of the four; 「—」 and empty tracks without [totals]. The
 * meters stand beside the figure, or under it where their labels would wrap there. [after] follows the card.
 */
@Composable
private fun Outcomes(totals: RvDnsTotals?, after: @Composable ColumnScope.() -> Unit = {}) {
    val ink = outcomeInk()
    val outcomes = listOf(RvDnsOutcome.Cached to totals?.cached, RvDnsOutcome.Answered to totals?.answered, RvDnsOutcome.NoSuchName to totals?.nxdomain, RvDnsOutcome.Failed to totals?.failed)
    val all = outcomes.sumOf { it.second ?: 0 }.coerceAtLeast(1)
    val figure: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            RvStatsFigure(RvFigure(percent(totals?.cached, totals?.lookups), ""))
            RvText(stringResource(R.string.rv_diag_from_the_cache), Rv.type.rowSub, color = Rv.colors.textSecondary)
        }
    }
    val texts = outcomes.map { (o, n) -> (n?.let(::rvCount) ?: RV_NO_VALUE) to meterLabel(o) }
    val meters: @Composable (Modifier, Dp) -> Unit = { modifier, labelWidth ->
        Column(modifier) {
            outcomes.forEachIndexed { i, (o, n) ->
                RvMeter((n ?: 0).toFloat() / all, texts[i].first, texts[i].second, ink.getValue(o), known = n != null, labelWidth = labelWidth)
            }
        }
    }
    val measurer = rememberTextMeasurer()
    val style = Rv.type.rowSub
    val widest = with(LocalDensity.current) { texts.maxOf { (n, label) -> measurer.measure("$n $label", style).size.width }.toDp() }
    RvDiagSection(stringResource(R.string.rv_diag_outcomes))
    RvGutter {
        RvCard {
            BoxWithConstraints(Modifier.padding(RvSpace.rowPadding)) {
                // The labels take at most this share of the meters' column, so the tracks keep the rest; longer ones wrap.
                val whole = maxWidth * LABEL_SHARE
                val half = whole / 2
                val label = maxOf(widest, RvStatsSize.ratingLabel)
                if (widest <= half) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        figure(Modifier.weight(1f))
                        meters(Modifier.weight(1f), minOf(label, half))
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(RvSpace.rowPadding)) {
                        figure(Modifier)
                        meters(Modifier, minOf(label, whole))
                    }
                }
            }
        }
        after()
    }
}

/**
 * What each outcome is drawn in: a cache hit and an answer the library's two series, first and second as 分流比例's
 * meters are, no such name the fair hue and a failure the error's.
 */
@Composable
private fun outcomeInk(): Map<RvDnsOutcome, Color> = mapOf(
    RvDnsOutcome.Cached to Rv.colors.down.line,
    RvDnsOutcome.Answered to Rv.colors.up.line,
    RvDnsOutcome.NoSuchName to Rv.colors.fair,
    RvDnsOutcome.Failed to Rv.colors.error,
)

/** An outcome's short name for its meter, as short as 分流比例's 代理 and 直連. */
@Composable
private fun meterLabel(o: RvDnsOutcome): String = when (o) {
    RvDnsOutcome.Cached -> stringResource(R.string.rv_diag_cached)
    RvDnsOutcome.Answered -> stringResource(R.string.rv_diag_upstream)
    RvDnsOutcome.NoSuchName -> stringResource(R.string.rv_diag_nxdomain)
    RvDnsOutcome.Failed -> stringResource(R.string.rv_score_trial_failed)
}

@Composable
private fun outcomeLabel(o: RvDnsOutcome): String = when (o) {
    RvDnsOutcome.Cached -> stringResource(R.string.rv_diag_from_the_cache_2)
    RvDnsOutcome.Answered -> stringResource(R.string.rv_diag_answered_upstream)
    RvDnsOutcome.NoSuchName -> stringResource(R.string.rv_diag_no_such_name)
    RvDnsOutcome.Failed -> stringResource(R.string.rv_score_trial_failed)
}

/**
 * 查詢排行: devices or domains, the most asked first, each with its count and its bar against the first, in the web's two
 * series' colours (devices the first, domains the second), the first [TOP]; the rest in one line under the card.
 */
@Composable
private fun Ranking(s: RvDnsStats, byDomain: Boolean, onByDomain: (Boolean) -> Unit) {
    val shown = (if (byDomain) s.domains else s.devices).sumOf { it.second }
    RvDiagSection(stringResource(R.string.rv_diag_top_queries))
    RvGutter {
        RvCard {
            RvSegmented(listOf(stringResource(R.string.rv_diag_devices), stringResource(R.string.rv_diag_domains)), if (byDomain) 1 else 0, { onByDomain(it == 1) }, Modifier.padding(start = RvSpace.rowPadding, top = RvSpace.rowPadding, end = RvSpace.rowPadding))
            // The control stays; the other ranking fades through this one under it.
            RvFadeThrough(byDomain, "ranking", alignment = Alignment.TopCenter) { domains ->
                val ranking = if (domains) s.domains else s.devices
                val top = ranking.firstOrNull()?.second?.toFloat() ?: 1f
                val ink = if (domains) Rv.colors.up.line else Rv.colors.down.line
                Column(Modifier.fillMaxWidth()) {
                    ranking.forEach { (key, n) ->
                        val name = key ?: stringResource(R.string.rv_diag_the_resolver_itself)
                        RvRow(null, name, null, titleKeepWords = false, trailing = { RvEndValue(count(n)) })
                        RvMeterTrack(n / top, ink, Modifier.padding(start = RvSpace.rowPadding, end = RvSpace.rowPadding, bottom = RvSpace.rowPadding))
                    }
                }
            }
        }
    }
    if (shown < s.loaded) RvFootnote(pluralStringResource(R.plurals.rv_diag_more_lookups, s.loaded - shown, s.loaded - shown))
}

/** 快取狀態: the entries against the capacity, as figures and as the bar, what the cache keeps, and 檢視快取; 「—」 without [cache]. */
@Composable
private fun Cache(cache: RvDnsCacheUsage?, onViewCache: () -> Unit) {
    RvDiagSection(stringResource(R.string.rv_diag_cache_2))
    RvGutter {
        RvCard {
            RvStatRow(stringResource(R.string.rv_diag_entries), cache?.entries?.let(::rvCount) ?: RV_NO_VALUE)
            RvStatRow(stringResource(R.string.rv_diag_capacity), cache?.capacity?.let(::rvCount) ?: RV_NO_VALUE)
            Column(Modifier.padding(bottom = RvSpace.rowPadding)) {
                cache?.let { c -> c.capacity?.let { RvProgress(c.entries.toFloat() / it, Modifier.padding(horizontal = RvSpace.rowPadding)) } }
                // The line says what honk reports on a phone; another scope has no line yet.
                if (cache != null && cache.positive && cache.negative && !cache.persistent) {
                    RvControlLine(stringResource(R.string.rv_diag_caches_positive_answers_negative_answers), Modifier.padding(horizontal = RvSpace.rowPadding))
                }
            }
        }
        RvCard { RvDiagNavRow(R.drawable.rv_sym_memory, stringResource(R.string.rv_diag_view_cache), onClick = onViewCache) }
    }
}

@Composable
private fun count(n: Int): String = pluralStringResource(R.plurals.rv_diag_n_lookups, n, n)

@Composable
private fun percent(n: Long?, of: Long?): String = if (n == null || of == null || of == 0L) RV_NO_VALUE else rememberRvFormat().percent(n.toDouble() / of)

private fun median(values: List<Int>): Int? = values.sorted().takeIf { it.isNotEmpty() }?.let { (it[(it.size - 1) / 2] + it[it.size / 2]) / 2 }

private const val LABEL_SHARE = 0.7f
private const val P95 = 0.95

/** How many devices or domains 查詢排行 lists. */
private const val TOP = 10

/** Statistics over the same loaded page shown in the DNS log. */
private class RvDnsStats(records: List<RvDnsLogRecord>) {
    val loaded = records.size
    val upstreams = records.filter { !it.cached && it.upstream != null }.groupBy({ it.upstream!! }) {
        RvDnsSample(
            it.elapsedMs,
            when (it.status) {
                DNS_OK -> RvDnsOutcome.Answered
                "NXDOMAIN" -> RvDnsOutcome.NoSuchName
                else -> RvDnsOutcome.Failed
            },
        )
    }.toList()
    val domains: List<Pair<String?, Int>> = records.groupingBy { it.name }.eachCount().toList().sortedByDescending { it.second }.take(TOP)
    val devices: List<Pair<String?, Int>> = records.groupingBy { it.src?.substringBeforeLast(':') }.eachCount().toList().sortedByDescending { it.second }.take(TOP)
}

/** How a lookup ended, as the web's DNS statistics split them: a cache hit, an answer, no such name, or no answer. */
internal enum class RvDnsOutcome { Cached, Answered, NoSuchName, Failed }

/** A lookup that reached an upstream: how long it took and how it ended. */
internal class RvDnsSample(val ms: Int, val outcome: RvDnsOutcome)

/**
 * `GET /x-honk/dns/stats` since [sinceMs]: lookups served from the cache (stale ones too) and missed by it, and how the
 * lookups honk resolved ended; an answer without records counts as answered, a rejected or broken one as failed.
 */
internal class RvDnsTotals(val sinceMs: Long, val cached: Long, val missed: Long, val answered: Long, val nxdomain: Long, val failed: Long) {
    val lookups get() = cached + missed
    val resolved get() = answered + nxdomain + failed
}

/** What `GET /dns/cache` says of the whole cache: its entries and capacity (null when honk sets none), and what it keeps. */
internal class RvDnsCacheUsage(val entries: Long, val capacity: Long?, val positive: Boolean, val negative: Boolean, val persistent: Boolean)
