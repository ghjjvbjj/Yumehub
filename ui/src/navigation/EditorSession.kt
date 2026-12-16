package moe.yumeyuka.yumehub.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.UUID
import moe.yumeyuka.yumehub.data.repository.WorkspaceBlame
import moe.yumeyuka.yumehub.ui.component.MarkdownEditorState

class EditorRevision(
    val owner: String,
    val name: String,
    val path: String,
    val permalink: String,
    val loadBlame: suspend () -> WorkspaceBlame,
)

enum class EditorSessionKind {
    Markdown,
    Code,
}

sealed interface EditorFileReadStatus {
    data object Loading : EditorFileReadStatus

    data class Failed(
        val message: String,
        val networkFailure: Boolean = false,
        val retry: (() -> Unit)?,
    ) : EditorFileReadStatus
}

/** 导航中传递同一编辑会话；正文变动立即回写调用方，不在页面副本中积压草稿。 */
class EditorSession(
    val title: String,
    val kind: EditorSessionKind,
    source: String,
    language: String? = null,
    editable: Boolean = true,
    submitEnabled: Boolean = false,
    val originalSource: String? = null,
    val pageUrl: String? = null,
    val repositoryRootUrl: String? = null,
    val scrollToAnchor: String? = null,
    private val onSourceChange: (String) -> Unit = {},
    private val onSubmit: (() -> Unit)? = null,
    val onRequestEdit: (() -> Unit)? = null,
    val filePath: String? = null,
    val previewOnOpen: Boolean = false,
    val headerContent: (@Composable () -> Unit)? = null,
    val submitLabel: String? = null,
    val submissionSheet: (@Composable (EditorSession) -> Unit)? = null,
    private val onOpenMarkdownLink:
        ((url: String, openEditor: (EditorSession) -> Unit) -> Boolean)? =
        null,
    private val onDismiss: () -> Unit = {},
) {
    companion object {
        val FontSizeRange = 10..24
    }

    private var disposed = false
    var revision by mutableStateOf<EditorRevision?>(null)
    var fileReadStatus by mutableStateOf<EditorFileReadStatus?>(null)
    var readingOriginal by mutableStateOf(false)
    var readHtml by mutableStateOf<String?>(null)
    val id: String = UUID.randomUUID().toString()
    var markdownState: MarkdownEditorState = MarkdownEditorState(source)
        private set

    fun adoptMarkdownState(state: MarkdownEditorState) {
        if (kind == EditorSessionKind.Markdown && state.value.text == source) markdownState = state
    }

    var source by mutableStateOf(source)
        private set

    var language by mutableStateOf(language)
        private set

    var editable by mutableStateOf(editable)
        private set

    var submitting by mutableStateOf(false)
        private set

    var submitEnabled by mutableStateOf(submitEnabled)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    var closeRequested by mutableStateOf(false)
        private set

    var wordWrap by mutableStateOf(kind == EditorSessionKind.Markdown)
        private set

    var lineNumbers by mutableStateOf(kind == EditorSessionKind.Code)
        private set

    var fontSize by mutableStateOf(14)
        private set

    fun changeFontSize(value: Int) {
        if (!submitting && !closeRequested) fontSize = value.coerceIn(FontSizeRange)
    }

    fun changeWordWrap(value: Boolean) {
        if (!submitting) wordWrap = value
    }

    fun changeLineNumbers(value: Boolean) {
        if (!submitting) lineNumbers = value
    }

    fun changeSource(value: String) {
        if (disposed || !editable || submitting || closeRequested || value == source) return
        source = value
        markdownState.syncExternal(value)
        onSourceChange(value)
    }

    fun changeLanguage(value: String?) {
        if (submitting || closeRequested) return
        language = value
        if (editable) onSourceChange(source)
    }

    fun submit() {
        if (!disposed && !submitting && submitEnabled && !closeRequested) onSubmit?.invoke()
    }

    fun requestEdit() {
        if (!submitting && !closeRequested) onRequestEdit?.invoke()
    }

    fun update(
        source: String = this.source,
        language: String? = this.language,
        editable: Boolean = this.editable,
        submitting: Boolean = this.submitting,
        submitEnabled: Boolean = this.submitEnabled,
        error: String? = this.error,
    ) {
        this.source = source
        markdownState.syncExternal(source)
        this.language = language
        this.editable = editable
        this.submitting = submitting
        this.submitEnabled = submitEnabled
        this.error = error
    }

    fun openMarkdownLink(url: String, openEditor: (EditorSession) -> Unit): Boolean =
        !disposed && !closeRequested && onOpenMarkdownLink?.invoke(url, openEditor) == true

    fun complete() {
        closeRequested = true
    }

    /** 仅在真实路由出栈时通知草稿拥有者，页面被覆盖不代表编辑结束。 */
    fun dispose() {
        if (disposed) return
        disposed = true
        onDismiss()
    }
}
