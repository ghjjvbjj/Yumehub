package moe.yumeyuka.yumehub.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioIconButton
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioTopBar
import io.github.yumeyucca.lucide.*
import java.text.DateFormat
import java.util.Date
import moe.yumeyuka.yumehub.core.model.CollaborationKind
import moe.yumeyuka.yumehub.data.api.dto.RepositoryDto
import moe.yumeyuka.yumehub.data.cache.DataDomain
import moe.yumeyuka.yumehub.data.cache.MutationKind
import moe.yumeyuka.yumehub.data.cache.PendingMutationSummary
import moe.yumeyuka.yumehub.locale.AppStrings
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.AppBottomSheet
import moe.yumeyuka.yumehub.ui.component.AppIcon
import moe.yumeyuka.yumehub.ui.component.ListSection
import moe.yumeyuka.yumehub.ui.component.MutationAcknowledgementDialog
import moe.yumeyuka.yumehub.ui.component.RepositoryRow
import moe.yumeyuka.yumehub.ui.component.isEmptyStateNetworkFailure
import moe.yumeyuka.yumehub.ui.component.placeholders.ListRowPlaceholder
import moe.yumeyuka.yumehub.ui.component.placeholders.LoadingContent
import moe.yumeyuka.yumehub.ui.navigation.AppPage
import moe.yumeyuka.yumehub.ui.navigation.PageRefreshEffect
import org.koin.androidx.compose.koinViewModel
import org.koin.core.parameter.parametersOf

@Composable
fun HomePage(
    login: String,
    onOpenRepositories: () -> Unit,
    onOpenWork: (CollaborationKind) -> Unit,
    onOpenStarred: () -> Unit,
    onOpenRepository: (RepositoryDto) -> Unit,
    onOpenOrganizations: () -> Unit,
    onOpenProjects: () -> Unit,
    onOpenDiscussions: () -> Unit,
) {
    // 收藏模型跟随登录会话；AppRoot 的 key(login) 负责切号时重建，本地快照按账号隔离。
    val viewModel: HomeFavoritesViewModel =
        koinViewModel(
            key = "home-favorites-$login",
            parameters = { parametersOf(login) },
        )
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val pendingMutations by viewModel.pendingMutations.collectAsStateWithLifecycle()
    var creating by rememberSaveable(login) { mutableStateOf(false) }
    if (creating)
        moe.yumeyuka.yumehub.ui.component.NewRepositorySheet(
            login,
            { creating = false },
            onOpenRepository,
        )
    var pendingSheetVisible by remember { mutableStateOf(false) }
    var acknowledgeCandidate by remember { mutableStateOf<PendingMutationSummary?>(null) }
    PageRefreshEffect(
        viewModel,
        DataDomain.Repositories,
        refreshOnFirstActivation = false,
        pollWhileVisible = true,
        checksFreshness = true,
        onRefresh = viewModel::refresh,
    )
    val work: HomeWorkViewModel = koinViewModel()
    val currentLayout by work.layout.collectAsStateWithLifecycle()
    var draftOrder by rememberSaveable(login) { mutableStateOf(emptyList<String>()) }
    val workDraft = remember(draftOrder) { HomeWorkLayout.decode(draftOrder, emptyList()) }
    val allStrings = LocalAppStrings.current
    val strings = allStrings.Home
    val common = allStrings.Common
    var editingWork by rememberSaveable(login) { mutableStateOf(false) }
    val onEditWork = {
        draftOrder = currentLayout.encode()
        editingWork = true
    }
    AppPage(
        title = strings.Title,
        back = false,
        actions = {
            moe.yumeyuka.yumehub.ui.component.ToolbarActions(
                moe.yumeyuka.yumehub.ui.component.toolbarIcon(
                    Lucide.Plus,
                    LocalAppStrings.current.Repository.NewRepository,
                ) {
                    creating = true
                },
                moe.yumeyuka.yumehub.ui.component.toolbarIcon(
                    Lucide.Pencil,
                    strings.EditHome,
                    key = "edit",
                    onClick = onEditWork,
                ),
            )
        },
    ) {
        if (pendingMutations.isNotEmpty()) {
            item(key = "home-pending-mutations") {
                GlasmioGroupedList {
                    GlasmioListRow(
                        title = common.MutationUncertain,
                        detail = "${pendingMutations.size}",
                        onClick = { pendingSheetVisible = true },
                    )
                }
            }
        }
        HomeScreen(
            items = currentLayout.shown,
            strings = strings,
            onEdit = onEditWork,
            onOpenRepositories = onOpenRepositories,
            onOpenWork = onOpenWork,
            onOpenStarred = onOpenStarred,
            onOpenOrganizations = onOpenOrganizations,
            onOpenProjects = onOpenProjects,
            onOpenDiscussions = onOpenDiscussions,
        )
        val favorites = state as? HomeFavoritesState.Content
        item(key = "home-favorites") {
            ListSection(strings.Favorites) {
                val failure = (state as? HomeFavoritesState.Error)?.cause
                if (failure != null) {
                    GlasmioListRow(
                        title =
                            if (failure.isEmptyStateNetworkFailure()) common.NoOfflineData
                            else strings.FavoritesLoadFailed,
                        detail = common.Retry,
                        showDisclosure = false,
                        showTopSeparator = false,
                        onClick = viewModel::retry,
                    )
                }
                LoadingContent(
                    loading = state == HomeFavoritesState.Loading,
                    placeholder = { ListRowPlaceholder() },
                ) {
                    if (favorites == null) return@LoadingContent
                    if (favorites.repositories.isEmpty()) {
                        GlasmioListRow(
                            title = strings.NoFavorites,
                            subtitle = strings.FavoritesHint,
                            showDisclosure = false,
                            showTopSeparator = false,
                        )
                    } else
                        Column {
                            favorites.repositories.forEachIndexed { index, repository ->
                                androidx.compose.runtime.key(repository.fullName) {
                                    RepositoryRow(
                                        repository = repository,
                                        onClick = { onOpenRepository(repository) },
                                        compact = true,
                                        showTopSeparator = index > 0,
                                    )
                                }
                            }
                        }
                }
            }
        }
    }
    HomeWorkSheet(
        visible = editingWork,
        draft = workDraft,
        favorites = viewModel,
        onDismiss = { editingWork = false },
        onChange = { draftOrder = it.encode() },
        onConfirm = {
            work.save(workDraft)
            editingWork = false
        },
    )
    if (pendingMutations.isNotEmpty()) {
        PendingMutationsSheet(
            visible = pendingSheetVisible,
            pending = pendingMutations,
            allStrings = allStrings,
            onDismiss = { pendingSheetVisible = false },
            onAcknowledge = { acknowledgeCandidate = it },
        )
    }
    acknowledgeCandidate?.let { candidate ->
        MutationAcknowledgementDialog(
            onDismiss = { acknowledgeCandidate = null },
            onAcknowledge = {
                acknowledgeCandidate = null
                viewModel.acknowledgeMutation(candidate.operationId)
            },
        )
    }
}

@Composable
private fun PendingMutationsSheet(
    visible: Boolean,
    pending: List<PendingMutationSummary>,
    allStrings: AppStrings,
    onDismiss: () -> Unit,
    onAcknowledge: (PendingMutationSummary) -> Unit,
) {
    val common = allStrings.Common
    val context = LocalContext.current
    val timeFormat =
        remember(context) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    AppBottomSheet(
        visible = visible,
        onDismissRequest = onDismiss,
        fitContent = true,
        title = common.MutationUncertain,
        topBar = {
            GlasmioTopBar(
                title = common.MutationUncertain,
                navigation = {
                    GlasmioIconButton(onClick = onDismiss) {
                        AppIcon(Lucide.X, contentDescription = common.Close)
                    }
                },
            )
        },
    ) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlasmioGroupedList {
                pending.forEachIndexed { index, summary ->
                    val label = mutationKindLabel(summary.kind, allStrings)
                    val time =
                        if (summary.startedAtMillis > 0L) {
                            timeFormat.format(Date(summary.startedAtMillis))
                        } else null
                    val subtitle = listOfNotNull(summary.target, time).joinToString(" · ")
                    GlasmioListRow(
                        title = label,
                        subtitle = subtitle,
                        detail = common.MutationAcknowledged,
                        showTopSeparator = index > 0,
                        showDisclosure = false,
                        onClick = { onAcknowledge(summary) },
                    )
                }
            }
        }
    }
}

private fun mutationKindLabel(kind: MutationKind, strings: AppStrings): String =
    when (kind) {
        MutationKind.STAR -> strings.Repository.Star
        MutationKind.FOLLOW -> strings.Profile.FollowUser
        MutationKind.REACTION -> strings.Activity.AddReaction
        MutationKind.VIEWER_STATUS -> strings.Profile.EditStatus
        MutationKind.DASHBOARD_PINS -> strings.Home.Favorites
        MutationKind.REPO_SUBSCRIPTION,
        MutationKind.WORK_SUBSCRIPTION -> strings.Repository.Watchers
        MutationKind.REPO_DESCRIPTION -> strings.Repository.Description
        MutationKind.REPO_LISTS -> strings.Profile.AddToList
        MutationKind.NOTIFICATION -> strings.Notifications.Done
        MutationKind.DISCUSSION_UPVOTE,
        MutationKind.DISCUSSION_ANSWER,
        MutationKind.DISCUSSION_VOTE,
        MutationKind.DISCUSSION_CREATE -> strings.Repository.NewDiscussion
        MutationKind.WORK_FIELD,
        MutationKind.ISSUE_FIELD,
        MutationKind.WORK_PROPERTY -> strings.WorkDetail.SaveChanges
        MutationKind.COMMENT -> strings.WorkDetail.Comment
        MutationKind.REVIEW -> strings.WorkDetail.Review
        MutationKind.MERGE -> strings.WorkDetail.MergePullRequest
        MutationKind.WORK_CREATE -> strings.Repository.NewIssue
        MutationKind.LIST_CREATE -> strings.Profile.NewList
        MutationKind.FILE_COMMIT -> strings.Workspaces.CommitChanges
        MutationKind.REPOSITORY_CREATE -> strings.Repository.NewRepository
        MutationKind.FORK -> strings.Repository.ForkRepository
        MutationKind.WORKFLOW_DISPATCH -> strings.Activity.RunWorkflow
        MutationKind.CHECK_RERUN -> strings.Repository.ActionsTitle
        MutationKind.FEED_FILTERS -> strings.Common.MutationUncertain
        MutationKind.TWO_FACTOR_DECISION -> strings.TwoFactor.NotificationTitle
    }
