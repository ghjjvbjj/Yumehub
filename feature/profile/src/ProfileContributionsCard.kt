package moe.yumeyuka.yumehub.feature.profile

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import java.time.LocalDate
import java.time.format.TextStyle
import kotlin.math.roundToInt
import moe.yumeyuka.yumehub.data.api.dto.ProfileDto
import moe.yumeyuka.yumehub.data.cache.RemoteFetch
import moe.yumeyuka.yumehub.data.repository.*
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import org.koin.compose.koinInject

internal fun LazyListScope.profileContributionItem(profile: ProfileDto?) {
    if (profile == null || profile.isOrganization || profile.login.isBlank()) return
    item(key = "contributions:${profile.login}") {
        val repository = koinInject<ProfileRepository>()
        val account = repository.account
        if (account.isNotBlank())
            key(account, profile.login) {
                ContributionCard(repository, account, profile.login)
            }
    }
}

@Composable
private fun ContributionCard(repository: ProfileRepository, account: String, login: String) {
    var year by rememberSaveable { mutableStateOf<Int?>(null) }
    val strings = LocalAppStrings.current
    val colors = GlasmioTheme.colors
    val resource = remember(year) { repository.contributions(account, login, year) }
    val selectedYear = year
    val load =
        remember(resource) {
            suspend { repository.loadContributions(account, login, selectedYear) }
        }
    val flow = remember(resource) { resource.observe { RemoteFetch.Fresh(load()) } }
    GlasmioGroupedList(modifier = Modifier.padding(bottom = 12.dp)) {
        key(resource) {
            val state by flow.collectAsStateWithLifecycle(initialValue = resource.state.value)
            val data = state.data
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                if (data != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            strings.Profile.Contributions(data.total),
                            Modifier.weight(1f),
                            color = colors.content,
                            style = GlasmioTheme.textStyles.headline,
                        )
                        Box {
                            var expanded by remember { mutableStateOf(false) }
                            Text(
                                (year?.toString() ?: strings.Profile.RecentYear) + "  ▾",
                                Modifier.clickable { expanded = true }.padding(vertical = 10.dp),
                                color = colors.accent,
                                style = GlasmioTheme.textStyles.footnote,
                            )
                            DropdownMenu(
                                expanded,
                                { expanded = false },
                                Modifier.heightIn(max = 320.dp),
                            ) {
                                (listOf(null) + data.years).forEach { option ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(option?.toString() ?: strings.Profile.RecentYear)
                                        },
                                        onClick = {
                                            expanded = false
                                            year = option
                                        },
                                    )
                                }
                            }
                        }
                    }
                    CalendarGrid(data.days)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
                        val labels = strings.Profile
                        listOf(
                                labels.Commits to data.commits,
                                labels.Issues to data.issues,
                                labels.Pulls to data.pulls,
                                labels.Reviews to data.reviews,
                            )
                            .forEach { (label, count) ->
                                Column(
                                    Modifier.weight(1f),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        count.toString(),
                                        color = colors.content,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 16.sp,
                                    )
                                    Text(label, color = colors.secondaryContent, fontSize = 12.sp)
                                }
                            }
                    }
                } else if (state.error == null) {
                    Box(
                        Modifier.fillMaxWidth().height(244.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(
                            Modifier.size(22.dp),
                            color = colors.accent,
                            strokeWidth = 2.dp,
                        )
                    }
                }
                if (state.error != null)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            if (data == null) strings.Profile.ContributionError
                            else strings.Common.CacheSyncFailed,
                            Modifier.weight(1f),
                            color = colors.secondaryContent,
                            fontSize = 13.sp,
                        )
                        TextButton(onClick = { resource.refresh(true, load) }) {
                            Text(strings.Common.Retry)
                        }
                        if (year != null)
                            TextButton(onClick = { year = null }) {
                                Text(strings.Profile.RecentYear)
                            }
                    }
            }
        }
    }
}

internal class ContributionGrid(val days: List<ContributionDay>) {
    val first = LocalDate.parse(days.first().date)
    val offset = first.dayOfWeek.value % 7
    val columns = (offset + days.size + 6) / 7
    val active = days.count { it.count > 0 }
    val longest = days.runningFold(0) { streak, day -> if (day.count > 0) streak + 1 else 0 }.max()

    fun index(column: Int, row: Int): Int? =
        (column * 7 + row - offset).takeIf { row in 0..6 && it in days.indices }
}

@Composable
private fun CalendarGrid(days: List<ContributionDay>) {
    val grid = remember(days) { ContributionGrid(days) }
    val colors = GlasmioTheme.colors
    val strings = LocalAppStrings.current.Profile
    val palette =
        remember(colors.isDark) {
            if (colors.isDark)
                listOf(0xff30363d, 0xff0e4429, 0xff006d32, 0xff26a641, 0xff39d353).map { Color(it) }
            else
                listOf(0xffebedf0, 0xff9be9a8, 0xff40c463, 0xff30a14e, 0xff216e39).map { Color(it) }
        }
    val locale = LocalConfiguration.current.locales[0]
    val months =
        remember(grid, locale) {
            (0 until grid.columns).mapNotNull { week ->
                val start = grid.first.plusDays((week * 7 - grid.offset).toLong())
                val end = start.plusDays(6)
                if ((start.dayOfMonth == 1 || start.month != end.month) && week < grid.columns - 1)
                    week to end.month.getDisplayName(TextStyle.SHORT, locale)
                else null
            }
        }
    var selection by rememberSaveable { mutableIntStateOf(-1) }
    val day = days.getOrNull(selection)
    val summary =
        if (day == null)
            "${strings.ActiveDays(grid.active)} · ${strings.LongestStreak(grid.longest)}"
        else "${day.date} · ${strings.Contributions(day.count)}"
    val cell = 13.dp
    val scroll = rememberScrollState(Int.MAX_VALUE)
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(grid) { reveal.animateTo(1f, tween(340)) }
    Column(Modifier.horizontalScroll(scroll).width(cell * grid.columns)) {
        Box(Modifier.fillMaxWidth().height(22.dp)) {
            months.forEach { (column, month) ->
                Text(
                    month,
                    Modifier.offset(x = cell * column),
                    color = colors.secondaryContent,
                    fontSize = 11.sp,
                )
            }
        }
        Canvas(
            Modifier.fillMaxWidth()
                .height(cell * 7)
                .semantics {
                    contentDescription = summary
                    progressBarRangeInfo =
                        ProgressBarRangeInfo(
                            (selection.takeIf { it >= 0 } ?: days.lastIndex).toFloat(),
                            0f..days.lastIndex.toFloat(),
                            (days.size - 2).coerceAtLeast(0),
                        )
                    setProgress {
                        selection = it.roundToInt().coerceIn(days.indices)
                        true
                    }
                }
                .pointerInput(grid) {
                    detectTapGestures { position ->
                        grid
                            .index(
                                (position.x * grid.columns / size.width).toInt(),
                                (position.y * 7 / size.height).toInt(),
                            )
                            ?.let {
                                selection = if (selection == it) -1 else it
                            }
                    }
                },
        ) {
            val dx = size.width / grid.columns
            val dy = size.height / 7
            val gap = 2.dp.toPx()
            val radius = CornerRadius(2.dp.toPx())
            val box = Size(dx - gap, dy - gap)
            val progress = reveal.value
            days.forEachIndexed { i, item ->
                val pos = grid.offset + i
                val origin = Offset(pos / 7 * dx + gap / 2, pos % 7 * dy + gap / 2)
                drawRoundRect(palette[item.level], origin, box, radius, alpha = progress)
                if (i == selection)
                    drawRoundRect(
                        colors.content,
                        origin,
                        box,
                        radius,
                        style = Stroke(1.5.dp.toPx()),
                    )
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(summary, Modifier.weight(1f), color = colors.secondaryContent, fontSize = 11.sp)
        Text(strings.Less, color = colors.secondaryContent, fontSize = 10.sp)
        palette.forEach {
            Box(
                Modifier.padding(horizontal = 1.dp)
                    .size(9.dp)
                    .background(it, RoundedCornerShape(2.dp)),
            )
        }
        Text(strings.MoreActivity, color = colors.secondaryContent, fontSize = 10.sp)
    }
}
