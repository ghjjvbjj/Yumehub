package moe.yumeyuka.yumehub.feature.workspaces

import android.net.Uri
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.TextRange
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.io.IOException
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import moe.yumeyuka.yumehub.core.model.GithubWebOrigin
import moe.yumeyuka.yumehub.core.model.codeLineOffset
import moe.yumeyuka.yumehub.core.model.githubLineRange
import moe.yumeyuka.yumehub.data.cache.CacheTag
import moe.yumeyuka.yumehub.data.cache.CachedResource
import moe.yumeyuka.yumehub.data.cache.DataDomain
import moe.yumeyuka.yumehub.data.cache.MutationKey
import moe.yumeyuka.yumehub.data.cache.MutationKind
import moe.yumeyuka.yumehub.data.cache.WritePhase
import moe.yumeyuka.yumehub.data.cache.repositoryCacheTag
import moe.yumeyuka.yumehub.data.repository.RepositoryContentRepository
import moe.yumeyuka.yumehub.data.repository.RepositoryContentTimeoutException
import moe.yumeyuka.yumehub.data.repository.RepositoryTextContent
import moe.yumeyuka.yumehub.data.repository.WorkspaceCommit
import moe.yumeyuka.yumehub.data.repository.WorkspaceCommitDraft
import moe.yumeyuka.yumehub.data.repository.WorkspaceEntry
import moe.yumeyuka.yumehub.data.repository.WorkspaceFileDraft
import moe.yumeyuka.yumehub.data.repository.WorkspacesFileNotFound
import moe.yumeyuka.yumehub.data.repository.WorkspacesGraphQlException
import moe.yumeyuka.yumehub.data.repository.WorkspacesRepository
import moe.yumeyuka.yumehub.data.repository.WorkspacesTimeoutException
import moe.yumeyuka.yumehub.data.repository.invalidatesCachedContent
import moe.yumeyuka.yumehub.data.repository.isRepositoryContentPath
import moe.yumeyuka.yumehub.data.storage.mmkv.CommentDraftStore
import moe.yumeyuka.yumehub.data.storage.mmkv.TokenStore
import moe.yumeyuka.yumehub.locale.CurrentAppStrings
import moe.yumeyuka.yumehub.locale.WorkspacesStrings
import moe.yumeyuka.yumehub.ui.component.codeLanguageForFilename
import moe.yumeyuka.yumehub.ui.component.isEmptyStateNetworkFailure
import moe.yumeyuka.yumehub.ui.navigation.EditorFileReadStatus
import moe.yumeyuka.yumehub.ui.navigation.EditorRevision
import moe.yumeyuka.yumehub.ui.navigation.EditorSession
import moe.yumeyuka.yumehub.ui.navigation.EditorSessionKind
import retrofit2.HttpException

internal sealed interface WorkspacesLoad<out T> {
    data object Loading : WorkspacesLoad<Nothing>

    data class Ready<T>(
        val value: T,
        val refreshing: Boolean = false,
        val refreshError: String? = null,
    ) : WorkspacesLoad<T>

    data class Error(val message: String, val networkFailure: Boolean = false) :
        WorkspacesLoad<Nothing>
}

private suspend fun <T : Any> CachedResource<T>.awaitOrCached(
    force: Boolean,
    loader: suspend () -> T,
): T =
    try {
        await(force, loader)
    } catch (error: Exception) {
        if (!error.isEmptyStateNetworkFailure()) throw error
        cached ?: throw error
    }

internal data class WorkspacesUiState(
    val repository: WorkspacesLoad<String> = WorkspacesLoad.Loading,
    val ref: String? = null,
    val path: String = "",
    val entries: WorkspacesLoad<List<WorkspaceEntry>> = WorkspacesLoad.Loading,
    val commit: WorkspacesLoad<WorkspaceCommit?> = WorkspacesLoad.Loading,
    val updatedAt: Map<String, String> = emptyMap(),
    val pendingEditor: EditorSession? = null,
)

private data class WorkspaceTarget(
    val ref: String,
    val path: String,
    val file: Boolean,
    val anchor: String?,
)

private fun WorkspacesRoute.target(defaultRef: String?): WorkspaceTarget? {
    val ref = ref?.takeIf(String::isNotBlank) ?: defaultRef ?: return null
    val targetPath = path.takeIf { it.isEmpty() || isRepositoryContentPath(it) }.orEmpty()
    return WorkspaceTarget(ref, targetPath, file, anchor)
}

internal sealed interface WorkspacesEvent {
    data object Saved : WorkspacesEvent
}

internal class WorkspacesViewModel(
    private val workspacesRepository: WorkspacesRepository,
    private val contentRepository: RepositoryContentRepository,
    private val tokenStore: TokenStore,
    private val route: WorkspacesRoute,
    private val draftStore: CommentDraftStore,
) : ViewModel() {
    private val strings: WorkspacesStrings
        get() = CurrentAppStrings.current.Workspaces

    private var activeAccount = currentAccount()
    private var accountGeneration = 0L
    private var directoryGeneration = 0L
    private var detailsJob: Job? = null
    private var directoryJob: Job? = null
    private var commitJob: Job? = null
    private var saveJob: Job? = null
    private val prefetchJobs = mutableMapOf<String, Job>()
    private val directoryCache =
        LinkedHashMap<Pair<String, String>, DirectorySnapshot>(MaxCachedDirectories, 0.75f, true)

    private data class DirectorySnapshot(
        val entries: List<WorkspaceEntry>,
        val commit: WorkspacesLoad<WorkspaceCommit?> = WorkspacesLoad.Loading,
        val updatedAt: Map<String, String> = emptyMap(),
        val timestampsLoaded: Boolean = false,
    )

    private val editors = mutableMapOf<EditorSession, Job?>()
    private var saving = false

    private val mutableUiState = MutableStateFlow(WorkspacesUiState())
    private val mutableEvents = MutableSharedFlow<WorkspacesEvent>(extraBufferCapacity = 4)
    val uiState = mutableUiState.asStateFlow()
    val events = mutableEvents.asSharedFlow()
    val branches =
        WorkspaceBranches(
            scope = viewModelScope,
            source = workspacesRepository,
            tokens = tokenStore,
            owner = route.owner,
            name = route.name,
            errorMessage = { it.readErrorMessage() },
        )

    init {
        viewModelScope.launch {
            tokenStore.accountLogin.state
                .map { it.trim().lowercase(Locale.ROOT) }
                .distinctUntilChanged()
                .collect { account -> if (account != activeAccount) bindAccount(account) }
        }
        loadRepository(force = !route.license)
    }

    fun openDirectory(path: String) {
        if (saving) return
        if (path.isNotEmpty() && !isRepositoryContentPath(path)) return
        if (
            path == mutableUiState.value.path &&
                mutableUiState.value.entries is WorkspacesLoad.Ready
        )
            return
        openPath(path, force = false)
    }

    fun openFile(path: String, name: String, anchor: String? = null) {
        if (saving || mutableUiState.value.pendingEditor != null) return
        if (!isRepositoryContentPath(path)) return
        val ref = mutableUiState.value.ref ?: return
        val session = openEditor(name, path, ref, anchor)
        mutableUiState.value = mutableUiState.value.copy(pendingEditor = session)
    }

    fun navigateUp(): Boolean {
        val path = mutableUiState.value.path
        if (path.isEmpty()) return false
        openDirectory(path.substringBeforeLast('/', ""))
        return true
    }

    fun refresh() {
        if (
            saving ||
                editors.values.any { it?.isActive == true } ||
                directoryJob?.isActive == true ||
                detailsJob?.isActive == true
        )
            return
        directoryCache.clear()
        val state = mutableUiState.value
        if (state.ref == null) loadRepository(force = true) else openPath(state.path, force = true)
    }

    fun retry() {
        if (saving || detailsJob?.isActive == true || directoryJob?.isActive == true) return
        val state = mutableUiState.value
        if (state.repository is WorkspacesLoad.Error) loadRepository(force = true)
        else if (state.entries is WorkspacesLoad.Error) openPath(state.path, force = true)
    }

    fun loadBranches() {
        branches.open()
    }

    fun switchBranch(branchRef: String) {
        val currentPath = mutableUiState.value.path
        if (!branches.contains(branchRef) || branchRef == mutableUiState.value.ref || saving) return
        directoryJob?.cancel()
        commitJob?.cancel()
        prefetchJobs.values.toList().forEach { it.cancel() }
        prefetchJobs.clear()
        closeEditors()
        mutableUiState.value =
            mutableUiState.value.copy(
                ref = branchRef,
                path = currentPath,
                entries = WorkspacesLoad.Loading,
                commit = WorkspacesLoad.Loading,
                updatedAt = emptyMap(),
            )
        openPath(currentPath, force = false)
    }

    private fun bindAccount(account: String) {
        activeAccount = account
        accountGeneration++
        directoryGeneration++
        detailsJob?.cancel()
        directoryJob?.cancel()
        commitJob?.cancel()
        branches.reset()
        closeEditors()
        saveJob?.cancel()
        prefetchJobs.values.toList().forEach { it.cancel() }
        prefetchJobs.clear()
        directoryCache.clear()
        saving = false
        mutableUiState.value = WorkspacesUiState()
        loadRepository()
    }

    private fun loadRepository(force: Boolean = false) {
        if (!isCurrentAccount(activeAccount)) return
        val account = activeAccount
        val generation = accountGeneration
        detailsJob?.cancel()
        mutableUiState.value = mutableUiState.value.copy(repository = WorkspacesLoad.Loading)
        detailsJob = viewModelScope.launch {
            try {
                val request = route.routeForRestoration()
                val location = request.gitObject
                val (target, repositoryUrl) =
                    if (location != null) {
                        val linked =
                            workspacesRepository.resolveGitObject(
                                account,
                                route.owner,
                                route.name,
                                location,
                            )
                        val resolved = linked?.gitObject
                        resolved?.let {
                            WorkspaceTarget(it.ref, it.path, !location.directory, it.anchor)
                        } to linked?.repositoryUrl
                    } else {
                        val details =
                            contentRepository
                                .details(account, route.owner, route.name)
                                .awaitOrCached(
                                    force,
                                ) {
                                    contentRepository.loadDetails(account, route.owner, route.name)
                                }
                        val defaultRef = details.defaultBranch?.let { "refs/heads/$it" }
                        val target =
                            if (request.license && defaultRef != null) {
                                val path =
                                    contentRepository.loadLicensePath(route.owner, route.name)
                                WorkspaceTarget(defaultRef, path, file = true, anchor = null)
                            } else if (request.license) null else request.target(defaultRef)
                        target to details.htmlUrl
                    }
                ensureActive()
                if (generation != accountGeneration || !isCurrentAccount(account)) return@launch
                if (target == null) {
                    mutableUiState.value =
                        mutableUiState.value.copy(
                            repository = WorkspacesLoad.Error(strings.LoadFailed),
                        )
                    return@launch
                }
                val url = repositoryUrl ?: "$GithubWebOrigin/${route.owner}/${route.name}"
                mutableUiState.value =
                    mutableUiState.value.copy(
                        repository = WorkspacesLoad.Ready(url),
                        ref = target.ref,
                    )
                if (target.file && target.path.isNotEmpty()) {
                    val parent = target.path.substringBeforeLast('/', "")
                    openPath(parent, force = true)
                    openFile(
                        target.path,
                        target.path.substringAfterLast('/'),
                        anchor = target.anchor,
                    )
                } else {
                    openPath(target.path, force = true)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (generation == accountGeneration && isCurrentAccount(account)) {
                    mutableUiState.value =
                        mutableUiState.value.copy(
                            repository =
                                WorkspacesLoad.Error(
                                    error.readErrorMessage(),
                                    error.isEmptyStateNetworkFailure(),
                                ),
                        )
                }
            }
        }
    }

    private fun openPath(path: String, force: Boolean) {
        val ref = mutableUiState.value.ref ?: return
        if (path.isNotEmpty() && !isRepositoryContentPath(path)) return
        route.rememberDirectory(ref, path)
        mutableUiState.value.pendingEditor?.let { pending ->
            editors.remove(pending)?.cancel()
            mutableUiState.value = mutableUiState.value.copy(pendingEditor = null)
        }
        commitJob?.cancel()
        prefetchJobs.remove(path)?.cancel()
        val cached = directoryCache[ref to path]
        if (cached != null && !force) {
            directoryGeneration++
            directoryJob?.cancel()
            mutableUiState.value =
                mutableUiState.value.copy(
                    path = path,
                    entries = WorkspacesLoad.Ready(cached.entries),
                    commit = cached.commit,
                    updatedAt = cached.updatedAt,
                )
            if (cached.commit == WorkspacesLoad.Loading) loadCommit(path)
            if (!cached.timestampsLoaded && cached.entries.any { !it.directory }) {
                val generation = directoryGeneration
                directoryJob = viewModelScope.launch {
                    applyUpdatedAt(
                        path,
                        cached.entries,
                        ref,
                        activeAccount,
                        accountGeneration,
                        generation,
                    )
                }
            }
            return
        }
        loadDirectory(path, ref, force)
    }

    private fun loadDirectory(path: String, ref: String, force: Boolean) {
        val account = activeAccount
        val generation = accountGeneration
        val directory = ++directoryGeneration
        directoryJob?.cancel()
        prefetchJobs.remove(path)?.cancel()
        mutableUiState.value =
            mutableUiState.value.copy(
                path = path,
                entries =
                    (mutableUiState.value.entries as? WorkspacesLoad.Ready)
                        ?.takeIf { mutableUiState.value.path == path }
                        ?.copy(refreshing = true, refreshError = null) ?: WorkspacesLoad.Loading,
                commit =
                    mutableUiState.value.commit.takeIf { mutableUiState.value.path == path }
                        ?: WorkspacesLoad.Loading,
                updatedAt =
                    mutableUiState.value.updatedAt
                        .takeIf { mutableUiState.value.path == path }
                        .orEmpty(),
            )
        loadCommit(path)
        directoryJob = viewModelScope.launch {
            try {
                val entries =
                    workspacesRepository.loadDirectory(
                        account,
                        route.owner,
                        route.name,
                        ref,
                        path,
                        requireTree = route.gitObject != null,
                    )
                ensureActive()
                if (!isCurrentAccount(account) || accountGeneration != generation) return@launch
                if (directory != directoryGeneration) return@launch
                if (force) directoryCache.remove(ref to path)
                // 目录先落地，提交卡与行内更新时间并发补齐，互不阻塞。
                mutableUiState.value =
                    mutableUiState.value.copy(
                        entries = WorkspacesLoad.Ready(entries),
                    )
                prefetchDirectories(entries, ref)
                retainDirectory(ref, path)
                applyUpdatedAt(path, entries, ref, account, generation, directory)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (directory != directoryGeneration) return@launch
                if (!isCurrentAccount(account) || accountGeneration != generation) return@launch
                if (error.invalidatesCachedContent()) {
                    forgetWorkspace(error)
                    return@launch
                }
                mutableUiState.value =
                    mutableUiState.value.copy(
                        entries =
                            (mutableUiState.value.entries as? WorkspacesLoad.Ready)?.copy(
                                refreshing = false,
                                refreshError = error.readErrorMessage(),
                            )
                                ?: WorkspacesLoad.Error(
                                    error.readErrorMessage(),
                                    error.isEmptyStateNetworkFailure(),
                                ),
                    )
            }
        }
    }

    private suspend fun applyUpdatedAt(
        path: String,
        entries: List<WorkspaceEntry>,
        ref: String,
        account: String,
        generation: Long,
        directory: Long,
    ) {
        if (entries.isEmpty()) return
        val updatedAt =
            try {
                workspacesRepository.loadUpdatedAt(
                    account,
                    route.owner,
                    route.name,
                    ref,
                    entries.filterNot(WorkspaceEntry::directory).map(WorkspaceEntry::path),
                )
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                return
            }
        currentCoroutineContext().ensureActive()
        if (!isCurrentAccount(account) || accountGeneration != generation) return
        if (directory != directoryGeneration || mutableUiState.value.path != path) return
        mutableUiState.value = mutableUiState.value.copy(updatedAt = updatedAt)
        retainDirectory(ref, path, timestampsLoaded = true)
    }

    private fun loadCommit(path: String) {
        val ref = mutableUiState.value.ref ?: return
        val account = activeAccount
        val generation = accountGeneration
        val previous = mutableUiState.value.commit as? WorkspacesLoad.Ready
        mutableUiState.value =
            mutableUiState.value.copy(
                commit =
                    previous?.copy(refreshing = true, refreshError = null)
                        ?: WorkspacesLoad.Loading,
            )
        commitJob?.cancel()
        commitJob = viewModelScope.launch {
            val result =
                try {
                    WorkspacesLoad.Ready(
                        workspacesRepository.loadCommit(
                            account,
                            route.owner,
                            route.name,
                            ref,
                            path.ifEmpty { null },
                        ),
                    )
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (
                        error.invalidatesCachedContent() &&
                            isCurrentAccount(account) &&
                            accountGeneration == generation &&
                            mutableUiState.value.ref == ref &&
                            mutableUiState.value.path == path
                    ) {
                        forgetWorkspace(error)
                        return@launch
                    }
                    previous?.copy(refreshing = false, refreshError = error.readErrorMessage())
                        ?: WorkspacesLoad.Error(error.readErrorMessage())
                }
            ensureActive()
            if (!isCurrentAccount(account) || accountGeneration != generation) return@launch
            if (mutableUiState.value.path != path || mutableUiState.value.ref != ref) return@launch
            mutableUiState.value = mutableUiState.value.copy(commit = result)
            retainDirectory(ref, path)
        }
    }

    private fun prefetchDirectories(entries: List<WorkspaceEntry>, ref: String) {
        entries.asSequence().filter(WorkspaceEntry::directory).take(2).forEach { entry ->
            if (
                directoryCache.containsKey(ref to entry.path) ||
                    prefetchJobs.containsKey(entry.path)
            )
                return@forEach
            if (prefetchJobs.size >= 2) return@forEach
            val account = activeAccount
            val generation = accountGeneration
            val job =
                viewModelScope.launch(start = CoroutineStart.LAZY) {
                    try {
                        val children =
                            workspacesRepository.loadDirectory(
                                account,
                                route.owner,
                                route.name,
                                ref,
                                entry.path,
                            )
                        ensureActive()
                        if (!isCurrentAccount(account) || accountGeneration != generation)
                            return@launch
                        // 未打开的子目录只预取条目，提交与逐文件历史留到目录可见时再读。
                        cacheDirectory(ref, entry.path, DirectorySnapshot(children))
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        // 预取失败留空，点击目录时再走可见的重试路径。
                    } finally {
                        if (prefetchJobs[entry.path] === currentCoroutineContext()[Job])
                            prefetchJobs.remove(entry.path)
                    }
                }
            prefetchJobs[entry.path] = job
            job.start()
        }
    }

    private fun openEditor(
        name: String,
        path: String,
        ref: String,
        anchor: String?,
    ): EditorSession {
        val language = codeLanguageForFilename(name)
        val line = githubLineRange(anchor)
        val markdownFile = language == "markdown" && line == null
        val canWrite = ref.startsWith("refs/heads/")
        val account = activeAccount
        val generation = tokenStore.sessionGeneration.value
        val url = fileHtmlUrl(ref.removePrefix("refs/heads/"), path)
        val showCommit = mutableStateOf(false)
        val commitForm = mutableStateOf<WorkspaceCommitDraft?>(null)
        var sha: String? = null
        var originalSource = ""
        var draftBase: String? = null
        val baseChanged = mutableStateOf(false)
        var commit: String? = null
        lateinit var session: EditorSession
        fun current() =
            session in editors &&
                !session.closeRequested &&
                isCurrentAccount(account) &&
                generation == tokenStore.sessionGeneration.value &&
                mutableUiState.value.ref == ref
        session =
            EditorSession(
                title = name,
                kind = if (markdownFile) EditorSessionKind.Markdown else EditorSessionKind.Code,
                source = "",
                language = language,
                editable = false,
                submitLabel = strings.CommitChanges,
                pageUrl = url,
                repositoryRootUrl = repositoryHtmlUrl(),
                scrollToAnchor = anchor,
                filePath = path,
                previewOnOpen = markdownFile,
                onOpenMarkdownLink =
                    if (markdownFile) {
                        { targetUrl, open ->
                            val linked =
                                resolveMarkdownEditorLink(targetUrl, route.owner, route.name, ref)
                            if (
                                linked == null ||
                                    !current() ||
                                    saving ||
                                    (session.editable && session.source != originalSource)
                            ) {
                                false
                            } else {
                                open(
                                    openEditor(
                                        linked.path.substringAfterLast('/'),
                                        linked.path,
                                        ref,
                                        linked.anchor,
                                    ),
                                )
                                true
                            }
                        }
                    } else null,
                onSourceChange = { source ->
                    if (current() && sha != null && !saving) {
                        val edit = WorkspaceFileDraft(draftBase, source)
                        draftStore.saveEncoded(account, fileDraftKey(ref, path)) {
                            Json.encodeToString(edit)
                        }
                        session.update(submitEnabled = source != originalSource)
                    }
                },
                onSubmit =
                    if (canWrite)
                        ({
                            if (current() && sha != null && !saving) {
                                showCommit.value = true
                                commitForm.value = null
                                viewModelScope.launch {
                                    val encoded =
                                        draftStore.loadOrNull(account, commitDraftKey(ref, path))
                                    if (current() && showCommit.value) {
                                        try {
                                            commitForm.value =
                                                encoded?.let {
                                                    Json.decodeFromString<WorkspaceCommitDraft>(it)
                                                }
                                                    ?: WorkspaceCommitDraft(
                                                        ref,
                                                        strings.UpdateFile(session.title),
                                                    )
                                        } catch (error: SerializationException) {
                                            showCommit.value = false
                                            session.update(error = error.readErrorMessage())
                                        }
                                    }
                                }
                            }
                        })
                    else null,
                submissionSheet =
                    if (!canWrite) null
                    else
                        { editor ->
                            WorkspaceCommitSheet(
                                visible = showCommit.value,
                                editor = editor,
                                draft = commitForm.value,
                                baseChanged = baseChanged.value,
                                onDraftChange = { form ->
                                    commitForm.value = form
                                    draftStore.saveEncoded(account, commitDraftKey(ref, path)) {
                                        Json.encodeToString(form)
                                    }
                                },
                                branches = branches,
                                onDismiss = { showCommit.value = false },
                                onConfirm = { form ->
                                    val originalBlob = sha
                                    if (current() && showCommit.value && originalBlob != null) {
                                        saveFile(ref, path, originalBlob, draftBase, editor, form)
                                    }
                                },
                            )
                        },
                onRequestEdit =
                    if (canWrite)
                        ({
                            val revision = commit
                            if (
                                current() &&
                                    revision != null &&
                                    !session.readingOriginal &&
                                    !session.editable
                            ) {
                                session.readingOriginal = true
                                session.update(error = null)
                                editors[session] = viewModelScope.launch {
                                    try {
                                        val raw =
                                            withTimeoutOrNull(RequestTimeoutMillis) {
                                                workspacesRepository.loadFile(
                                                    account,
                                                    route.owner,
                                                    route.name,
                                                    revision,
                                                    path,
                                                    url,
                                                    ref,
                                                )
                                            } ?: throw RepositoryContentTimeoutException()
                                        if (!current()) return@launch
                                        val text = raw.text
                                        if (text == null || raw.sha == null) {
                                            session.update(error = strings.Unavailable)
                                        } else {
                                            val encoded =
                                                draftStore.loadOrNull(
                                                    account,
                                                    fileDraftKey(ref, path),
                                                )
                                            val restored =
                                                if (encoded != null)
                                                    withContext(Dispatchers.Default) {
                                                        Json.decodeFromString<WorkspaceFileDraft>(
                                                            encoded,
                                                        )
                                                    }
                                                else
                                                    draftStore
                                                        .loadOrNull(
                                                            account,
                                                            legacyFileDraftKey(ref, path),
                                                        )
                                                        ?.let { WorkspaceFileDraft(null, it) }
                                            if (!current()) return@launch
                                            sha = raw.sha
                                            originalSource = text
                                            draftBase =
                                                if (restored == null || restored.text == text)
                                                    raw.sha
                                                else restored.blob
                                            baseChanged.value = draftBase != raw.sha
                                            val draft = restored?.text ?: text
                                            session.readHtml = null
                                            session.update(
                                                source = draft,
                                                editable = true,
                                                submitEnabled = draft != text,
                                                error =
                                                    strings.DraftBaseChanged.takeIf {
                                                        baseChanged.value
                                                    },
                                            )
                                        }
                                    } catch (error: CancellationException) {
                                        throw error
                                    } catch (error: Exception) {
                                        if (current())
                                            session.update(error = error.readErrorMessage())
                                    } finally {
                                        session.readingOriginal = false
                                    }
                                }
                            }
                        })
                    else null,
                onDismiss = { editors.remove(session)?.cancel() },
            )
        fun positionAtLine(text: String) {
            if (line == null) return
            val start = codeLineOffset(text, line.first) ?: return
            val last =
                if (line.last == line.first) start else codeLineOffset(text, line.last) ?: return
            val end = text.indexOf('\n', last).takeIf { it >= 0 } ?: text.length
            val state = session.markdownState
            // Reveal the beginning even for a selection taller than the viewport.
            state.edit(state.value.copy(selection = TextRange(end, start)))
        }
        editors[session] = null
        fun read(force: Boolean) {
            if (!current()) return
            session.fileReadStatus = EditorFileReadStatus.Loading
            editors[session] = viewModelScope.launch {
                try {
                    val resource =
                        contentRepository.preview(account, route.owner, route.name, ref, path)
                    val preview =
                        withTimeoutOrNull(RequestTimeoutMillis) {
                            resource.awaitOrCached(force) {
                                workspacesRepository.loadPreview(
                                    account,
                                    route.owner,
                                    route.name,
                                    ref,
                                    path,
                                )
                            }
                        } ?: resource.cached ?: throw RepositoryContentTimeoutException()
                    if (!current()) return@launch
                    if (preview.lines == null && (!markdownFile || preview.html == null)) {
                        session.fileReadStatus =
                            EditorFileReadStatus.Failed(strings.Unavailable, retry = null)
                    } else {
                        commit = preview.commit
                        if (!markdownFile)
                            fileHtmlUrl(preview.commit, path)?.let { permalink ->
                                session.revision =
                                    EditorRevision(route.owner, route.name, path, permalink) {
                                        if (!current()) throw CancellationException("Editor closed")
                                        workspacesRepository.loadBlame(
                                            account,
                                            route.owner,
                                            route.name,
                                            preview.commit,
                                            path,
                                        )
                                    }
                            }
                        session.readHtml = preview.html.takeIf { markdownFile }
                        session.update(source = preview.lines.orEmpty())
                        positionAtLine(session.source)
                        session.fileReadStatus = null
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    if (current())
                        session.fileReadStatus =
                            EditorFileReadStatus.Failed(
                                error.readErrorMessage(),
                                error.isEmptyStateNetworkFailure(),
                            ) {
                                read(true)
                            }
                }
            }
        }
        read(false)
        return session
    }

    fun consumeEditor(session: EditorSession): Boolean {
        if (mutableUiState.value.pendingEditor !== session || !isCurrentAccount(activeAccount))
            return false
        mutableUiState.value = mutableUiState.value.copy(pendingEditor = null)
        return true
    }

    private fun fileDraftKey(ref: String, path: String): String =
        "workspace-file-v2/${route.owner.lowercase(Locale.ROOT)}/${route.name.lowercase(Locale.ROOT)}/${ref.length}:$ref/$path"

    private fun legacyFileDraftKey(ref: String, path: String): String =
        "workspace-file/${route.owner.lowercase(Locale.ROOT)}/${route.name.lowercase(Locale.ROOT)}/$ref/$path"

    private fun commitDraftKey(ref: String, path: String): String =
        "workspace-message/${route.owner.lowercase(Locale.ROOT)}/${route.name.lowercase(Locale.ROOT)}/${ref.length}:$ref/$path"

    private fun saveFileKey(ref: String, path: String) =
        MutationKey(
            MutationKind.FILE_COMMIT,
            "${route.owner.lowercase(Locale.ROOT)}/${route.name.lowercase(Locale.ROOT)}:$ref:$path",
            String.serializer(),
        )

    private fun saveFile(
        sourceRef: String,
        path: String,
        sha: String,
        draftBase: String?,
        session: EditorSession,
        form: WorkspaceCommitDraft,
    ) {
        val (ref, headline, body) = form
        if (
            saving ||
                session.submitting ||
                !session.submitEnabled ||
                session.closeRequested ||
                !ref.startsWith("refs/heads/") ||
                headline.isBlank() ||
                !isCurrentAccount(activeAccount)
        )
            return
        val account = activeAccount
        val generation = accountGeneration
        val sessionGeneration = tokenStore.sessionGeneration.value
        val submittedText = session.source
        fun ownsSave() =
            generation == accountGeneration &&
                sessionGeneration == tokenStore.sessionGeneration.value &&
                isCurrentAccount(account) &&
                session in editors &&
                !session.closeRequested
        val draftKey = fileDraftKey(sourceRef, path)
        val legacyKey = legacyFileDraftKey(sourceRef, path)
        val formKey = commitDraftKey(sourceRef, path)
        val htmlUrl = fileHtmlUrl(ref.removePrefix("refs/heads/"), path)
        val commitKey = saveFileKey(ref, path)
        val tags =
            setOf(
                CacheTag(
                    DataDomain.Content,
                    "${route.owner.lowercase(Locale.ROOT)}/${route.name.lowercase(Locale.ROOT)}",
                ),
                repositoryCacheTag(route.owner, route.name),
            )
        saving = true
        session.update(submitting = true, submitEnabled = false, error = null)
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            val common = CurrentAppStrings.current.Common
            try {
                val encoded = Json.encodeToString(form)
                val file =
                    withContext(Dispatchers.Default) {
                        Json.encodeToString(WorkspaceFileDraft(draftBase, submittedText))
                    }
                if (
                    !draftStore.saveConfirmed(account, draftKey, file) ||
                        !draftStore.saveConfirmed(account, formKey, encoded)
                ) {
                    if (ownsSave())
                        session.update(submitEnabled = true, error = common.MutationNotSubmitted)
                    return@launch
                }
                val coord = workspacesRepository.mutations(account)
                coord.ready.first { it }
                val existing = coord.currentCommand(commitKey)
                if (
                    existing.phase == WritePhase.UNCERTAIN || existing.phase == WritePhase.PENDING
                ) {
                    if (ownsSave()) {
                        session.update(
                            error =
                                if (existing.phase == WritePhase.UNCERTAIN) common.MutationUncertain
                                else common.MutationNotSubmitted,
                        )
                    }
                    return@launch
                }
                // The coordinator marks the command as potentially sent before invoking send.
                val submit =
                    withTimeoutOrNull(RequestTimeoutMillis) {
                        workspacesRepository.prepareFileCommit(
                            account,
                            route.owner,
                            route.name,
                            ref,
                            path,
                            sha,
                            submittedText,
                            headline.trim(),
                            body,
                        )
                    } ?: throw WorkspacesTimeoutException()
                if (!ownsSave()) return@launch
                var capturedError: Exception? = null
                val receipt =
                    coord.submitCommand(
                        key = commitKey,
                        tags = tags,
                        onConfirmed = {
                            draftStore.removeIfUnchanged(account, draftKey, file)
                            draftStore.removeIfUnchanged(account, legacyKey, submittedText)
                            draftStore.removeIfUnchanged(account, formKey, encoded)
                        },
                        send = {
                            try {
                                val blob =
                                    withTimeoutOrNull(RequestTimeoutMillis) { submit() }
                                        ?: throw WorkspacesTimeoutException()
                                contentRepository.fileSaved(
                                    account,
                                    route.owner,
                                    route.name,
                                    ref,
                                    path,
                                    RepositoryTextContent(
                                        text = submittedText,
                                        htmlUrl = htmlUrl,
                                        sha = blob,
                                        path = path,
                                    ),
                                )
                                blob
                            } catch (error: Exception) {
                                capturedError = error
                                throw error
                            }
                        },
                        readBack = { null },
                    )
                val cmd = receipt?.await() ?: coord.currentCommand(commitKey)
                if (!ownsSave()) return@launch
                if (receipt != null && cmd.phase == WritePhase.IDLE) {
                    session.update(editable = false, submitEnabled = false, error = null)
                    session.complete()
                    mutableEvents.tryEmit(WorkspacesEvent.Saved)
                    if (mutableUiState.value.ref == ref) {
                        directoryCache.remove(ref to mutableUiState.value.path)
                        loadDirectory(mutableUiState.value.path, ref, force = true)
                    }
                } else {
                    val unknown = cmd.phase == WritePhase.UNCERTAIN
                    session.update(
                        submitEnabled = !unknown && cmd.phase != WritePhase.PENDING,
                        error =
                            if (unknown) common.MutationUncertain
                            else
                                capturedError?.writeErrorMessage()
                                    ?: cmd.message
                                    ?: common.MutationNotSubmitted,
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (ownsSave())
                    session.update(submitEnabled = true, error = error.writeErrorMessage())
            } finally {
                if (generation == accountGeneration) saving = false
                session.update(submitting = false)
            }
        }
    }

    private fun repositoryHtmlUrl(): String? =
        (mutableUiState.value.repository as? WorkspacesLoad.Ready)?.value

    /** 与仓库内容页一致：分支名保留 `/`，路径逐段编码；作为编辑器浏览入口的兜底链接。 */
    private fun fileHtmlUrl(
        ref: String,
        path: String,
        url: String? = repositoryHtmlUrl(),
    ): String? {
        val root = url?.trimEnd('/') ?: return null
        return "$root/blob/${Uri.encode(ref, "/")}/${Uri.encode(path, "/")}"
    }

    private fun closeEditors() {
        for ((session, job) in editors) {
            job?.cancel()
            session.complete()
        }
        editors.clear()
        mutableUiState.value = mutableUiState.value.copy(pendingEditor = null)
    }

    private fun forgetWorkspace(error: Throwable) {
        directoryGeneration++
        directoryJob?.cancel()
        commitJob?.cancel()
        prefetchJobs.values.toList().forEach { it.cancel() }
        prefetchJobs.clear()
        directoryCache.clear()
        branches.reset()
        closeEditors()
        mutableUiState.value =
            WorkspacesUiState(repository = WorkspacesLoad.Error(error.readErrorMessage()))
    }

    private fun retainDirectory(ref: String, path: String, timestampsLoaded: Boolean = false) {
        val state = mutableUiState.value
        if (state.ref != ref || state.path != path) return
        val entries = state.entries as? WorkspacesLoad.Ready ?: return
        val complete = timestampsLoaded || directoryCache[ref to path]?.timestampsLoaded == true
        cacheDirectory(
            ref,
            path,
            DirectorySnapshot(entries.value, state.commit, state.updatedAt, complete),
        )
    }

    private fun cacheDirectory(ref: String, path: String, snapshot: DirectorySnapshot) {
        directoryCache[ref to path] = snapshot
        while (directoryCache.size > MaxCachedDirectories) {
            val oldest = directoryCache.entries.iterator()
            if (!oldest.hasNext()) break
            oldest.next()
            oldest.remove()
        }
    }

    private fun currentAccount(): String =
        tokenStore.accountLogin.value.trim().lowercase(Locale.ROOT)

    private fun isCurrentAccount(account: String): Boolean =
        account.isNotBlank() && currentAccount() == account

    private fun Throwable.readErrorMessage(): String =
        when (this) {
            is RepositoryContentTimeoutException,
            is WorkspacesTimeoutException,
            is TimeoutCancellationException -> CurrentAppStrings.current.Repository.RequestTimeout
            is WorkspacesFileNotFound -> strings.Unavailable
            is moe.yumeyuka.yumehub.data.repository.WorkspaceFileConflict ->
                CurrentAppStrings.current.Repository.FileConflict
            is WorkspacesGraphQlException,
            is SerializationException -> CurrentAppStrings.current.Repository.ParseFailed
            is HttpException ->
                when (code()) {
                    401 -> CurrentAppStrings.current.Repository.SessionExpired
                    403 -> CurrentAppStrings.current.Repository.ReadForbidden
                    404 -> CurrentAppStrings.current.Repository.ReadNotFound
                    else -> CurrentAppStrings.current.Repository.HttpFailed(code())
                }
            is IOException -> CurrentAppStrings.current.Repository.NetworkFailed
            else -> strings.LoadFailed
        }

    private fun Throwable.writeErrorMessage(): String =
        when (this) {
            is moe.yumeyuka.yumehub.data.repository.WorkspaceFileConflict ->
                CurrentAppStrings.current.Repository.FileConflict
            is moe.yumeyuka.yumehub.data.repository.GithubPageException ->
                message ?: CurrentAppStrings.current.Repository.WriteRejected
            is TimeoutCancellationException,
            is WorkspacesTimeoutException -> CurrentAppStrings.current.Repository.RequestTimeout
            is HttpException ->
                when (code()) {
                    401 -> CurrentAppStrings.current.Repository.SessionExpired
                    403 -> CurrentAppStrings.current.Repository.WriteForbidden
                    404 -> CurrentAppStrings.current.Repository.WriteNotFound
                    409 -> CurrentAppStrings.current.Repository.FileConflict
                    422 -> CurrentAppStrings.current.Repository.WriteRejected
                    else -> CurrentAppStrings.current.Repository.HttpFailed(code())
                }
            is IOException -> CurrentAppStrings.current.Repository.NetworkFailed
            is SerializationException -> CurrentAppStrings.current.Repository.ParseFailed
            else -> CurrentAppStrings.current.Repository.SaveFailed
        }

    private companion object {
        const val RequestTimeoutMillis = 20_000L
        const val MaxCachedDirectories = 8
    }
}
