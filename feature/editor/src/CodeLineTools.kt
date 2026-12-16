package moe.yumeyuka.yumehub.feature.editor

import android.content.ClipData
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioTopBar
import io.github.yumeyucca.lucide.Lucide
import io.github.yumeyucca.lucide.X
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import moe.yumeyuka.yumehub.core.model.codeLineOffset
import moe.yumeyuka.yumehub.core.model.githubLineAnchor
import moe.yumeyuka.yumehub.data.repository.WorkspaceBlame
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.*
import moe.yumeyuka.yumehub.ui.navigation.EditorRevision
import moe.yumeyuka.yumehub.ui.navigation.EditorSession

internal class CodeLineTools {
    var jumping by mutableStateOf(false)
    var lines by mutableStateOf<IntRange?>(null)
    var blame by mutableStateOf<WorkspaceBlame?>(null)
}

internal fun selectedLines(text: String, selection: TextRange): IntRange {
    val start = selection.min.coerceIn(0, text.length)
    val end = (selection.max - 1).coerceIn(start, text.length)
    var first = 1
    for (index in 0 until start) if (text[index] == '\n') first++
    var last = first
    for (index in start until end) if (text[index] == '\n') last++
    return first..last
}

@Composable
internal fun GoToLineDialog(session: EditorSession, onDismiss: () -> Unit) {
    val strings = LocalAppStrings.current
    val count = remember(session.source) { session.source.count { it == '\n' } + 1 }
    var input by remember { mutableStateOf("") }
    val number = input.toIntOrNull()?.takeIf { it in 1..count }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(strings.EditorMenu.GoToLine) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = { if (it.length <= 9 && it.all(Char::isDigit)) input = it },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                isError = input.isNotEmpty() && number == null,
                label = { Text("1 – $count") },
            )
        },
        confirmButton = {
            TextButton(
                enabled = number != null,
                onClick = {
                    val state = session.markdownState
                    codeLineOffset(session.source, number ?: return@TextButton)?.let {
                        state.edit(state.value.copy(selection = TextRange(it)))
                    }
                    onDismiss()
                },
            ) {
                Text(strings.Common.Confirm)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(strings.Common.Cancel) } },
    )
}

@Composable
internal fun BlameSheet(
    file: EditorRevision,
    tools: CodeLineTools,
    onCommit: (EditorRevision, String) -> Unit,
    onPrevious: (EditorRevision, String) -> Unit,
) {
    val lines = tools.lines ?: return
    val strings = LocalAppStrings.current
    val menu = strings.EditorMenu
    val colors = GlasmioTheme.colors
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val dismiss = { tools.lines = null }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(file, attempt) {
        if (tools.blame != null) return@LaunchedEffect
        failed = false
        try {
            tools.blame = file.loadBlame()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            failed = true
        }
    }
    val title = "${menu.Blame} · ${menu.Line(lines.first)}"
    AppBottomSheet(
        title,
        dismiss,
        fitContent = true,
        topBar = {
            GlasmioTopBar(
                title = title,
                navigation = {
                    GlasmioIconButton(onClick = dismiss) {
                        AppIcon(Lucide.X, contentDescription = strings.Common.Close)
                    }
                },
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            val entry = tools.blame?.at(lines.first)
            when {
                failed ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(menu.BlameError, Modifier.weight(1f), color = colors.secondaryContent)
                        TextButton(onClick = { attempt++ }) { Text(strings.Common.Retry) }
                    }
                tools.blame == null ->
                    CircularProgressIndicator(
                        Modifier.align(Alignment.CenterHorizontally).size(24.dp),
                        color = colors.accent,
                    )
                entry == null -> Text(menu.NoBlame, color = colors.secondaryContent)
                else -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        UserAvatar(entry.avatar, entry.author, size = 36.dp)
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.author ?: "—",
                                style = GlasmioTheme.textStyles.headline,
                                color = colors.content,
                            )
                            Text(
                                formatActivityTime(entry.time),
                                style = GlasmioTheme.textStyles.footnote,
                                color = colors.secondaryContent,
                            )
                        }
                        Text(
                            githubLineAnchor(entry.first..entry.last),
                            color = colors.secondaryContent,
                        )
                    }
                    Text(
                        entry.message,
                        Modifier.padding(vertical = 12.dp),
                        color = colors.content,
                        style = GlasmioTheme.textStyles.body,
                    )
                    TextButton(
                        onClick = {
                            dismiss()
                            onCommit(file, entry.oid)
                        },
                    ) {
                        Text("${menu.ViewCommit} · ${entry.oid.take(8)}", color = colors.accent)
                    }
                    entry.parent?.let { parent ->
                        TextButton(
                            onClick = {
                                dismiss()
                                onPrevious(file, parent)
                            },
                        ) {
                            Text(menu.PreviousVersion, color = colors.accent)
                        }
                    }
                }
            }
            val anchor = githubLineAnchor(lines)
            TextButton(
                onClick = {
                    scope.launch {
                        clipboard.setClipEntry(
                            ClipEntry(
                                ClipData.newPlainText(file.path, "${file.permalink}#$anchor"),
                            ),
                        )
                        dismiss()
                    }
                },
            ) {
                Text("${menu.CopyLines} · $anchor", color = colors.accent)
            }
        }
    }
}

// Observe two fingers before the text field scrolls. A single pointer stays with selection and
// scrolling.
internal fun Modifier.codeFontZoom(session: EditorSession): Modifier =
    pointerInput(session) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            var zooming = false
            var sizeSp = session.fontSize.toFloat()
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.changes.count { it.pressed } >= 2) {
                    zooming = true
                    val scale = event.calculateZoom()
                    if (scale.isFinite() && scale > 0f) {
                        val limits = EditorSession.FontSizeRange
                        sizeSp =
                            (sizeSp * scale).coerceIn(limits.first.toFloat(), limits.last.toFloat())
                        if (sizeSp.roundToInt() != session.fontSize)
                            session.changeFontSize(sizeSp.roundToInt())
                    }
                }
                if (zooming) event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
        }
    }
