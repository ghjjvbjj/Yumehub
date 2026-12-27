package moe.yumeyuka.yumehub.feature.explore

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.flowWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.yumeyucca.lucide.ListFilter
import io.github.yumeyucca.lucide.Lucide
import io.github.yumeyucca.lucide.Search
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import moe.yumeyuka.yumehub.core.model.WorkTarget
import moe.yumeyuka.yumehub.data.api.dto.RepositoryDto
import moe.yumeyuka.yumehub.data.api.dto.UserDto
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.EmptyScene
import moe.yumeyuka.yumehub.ui.component.EmptyState
import moe.yumeyuka.yumehub.ui.component.IdlePagingRevalidation
import moe.yumeyuka.yumehub.ui.component.PagingContent
import moe.yumeyuka.yumehub.ui.component.ReadFailureState
import moe.yumeyuka.yumehub.ui.component.collaborationPagingStatus
import moe.yumeyuka.yumehub.ui.component.rememberPagingSlots
import moe.yumeyuka.yumehub.ui.navigation.AppPage
import moe.yumeyuka.yumehub.ui.platform.rememberPageLinkHandler
import org.koin.androidx.compose.koinViewModel

@OptIn(FlowPreview::class)
@Composable
fun ExplorePage(
    onOpenTrending: () -> Unit,
    onOpenFeatured: () -> Unit,
    onOpenRepository: (RepositoryDto) -> Unit,
    onOpenWork: (WorkTarget) -> Unit,
    onOpenUser: (UserDto) -> Unit,
) {
    val feed: FeedViewModel = koinViewModel()
    val openUri = rememberPageLinkHandler()
    val session by feed.session.collectAsStateWithLifecycle()
    val options = feed.options.collectAsStateWithLifecycle().value
    val login = session?.login
    val filters = options?.filters.orEmpty()
    val settingsFailed by feed.settingsFailed.collectAsStateWithLifecycle()
    val feedKey = remember(options) { options?.let { feedPagingKey(it.filters, it.sort) } }
    val strings = LocalAppStrings.current
    var filtersVisible by remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val eventsWhileVisible =
        remember(feed, session, options, lifecycle) {
            feed.eventsFor(login, options).flowWithLifecycle(lifecycle, Lifecycle.State.RESUMED)
        }
    val revalidation =
        remember(feed, session, feedKey) {
            if (login != null && feedKey != null) feed.revalidation(login, feedKey)
            else IdlePagingRevalidation
        }
    PagingContent(
        source = eventsWhileVisible,
        contentKey = session to feedKey,
        revalidation = revalidation,
        onRetryRevalidation =
            if (login != null && feedKey != null) ({ feed.retryRevalidation(login, feedKey) })
            else null,
    ) { paging ->
        val events = paging.items
        val slots =
            rememberPagingSlots(
                events,
                "dashboard-feed",
                paging.initialLoading,
                pollWhileVisible =
                    options?.sort == FeedSort.Newest &&
                        FeedFilter.entries.all { it == FeedFilter.Suggestions || it in filters },
            ) {
                it.id
            }
        val latestSlots by rememberUpdatedState(slots)
        LaunchedEffect(feed, lifecycle, paging.listState) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                try {
                    snapshotFlow { latestSlots.visibleItems(paging.listState) }
                        .debounce(100L)
                        .collect(feed::setVisible)
                } finally {
                    feed.setVisible(emptyList())
                }
            }
        }
        AppPage(
            title = strings.Explore.Title,
            back = false,
            listState = paging.listState,
            contentHeader = {
                ExploreDiscoverSection(onOpenTrending, onOpenFeatured)
            },
            itemSpacing = 12.dp,
            actions = {
                moe.yumeyuka.yumehub.ui.component.ToolbarActions(
                    moe.yumeyuka.yumehub.ui.component.toolbarIcon(
                        Lucide.ListFilter,
                        strings.WorkList.SortAndFilter,
                        enabled = options != null,
                        key = "filter",
                    ) {
                        filtersVisible = true
                    },
                )
            },
        ) {
            item(key = "explore-activity-spacing") { Spacer(Modifier.height(12.dp)) }
            if (options == null) {
                if (settingsFailed)
                    item(key = "explore-options-error") {
                        ReadFailureState(
                            offline = false,
                            message = strings.Activity.LoadFailed,
                            retry = feed::restoreOptions,
                            modifier = Modifier.fillParentMaxHeight(),
                        )
                    }
                return@AppPage
            }
            if (filters.isEmpty()) {
                item(key = "explore-feed-empty") {
                    EmptyState(
                        scene = EmptyScene.Search,
                        title = strings.Explore.EmptyFeed,
                        modifier = Modifier.fillParentMaxHeight(),
                    )
                }
                return@AppPage
            }
            FeedScreen(
                slots = slots,
                cardState = feed::cardState,
                initialCard = feed::initialDisplayCard,
                openUri = openUri,
                onRetry = feed::retry,
                onToggle = feed::toggle,
                onOpenRepository = onOpenRepository,
                onOpenWork = onOpenWork,
                onOpenUser = onOpenUser,
            )
            collaborationPagingStatus(
                slots,
                strings.Explore.Title,
                emptyMessage = strings.Explore.EmptyFeed,
                emptyScene =
                    if (filters.size < FeedFilter.entries.size) EmptyScene.Search
                    else EmptyScene.Inbox,
            )
        }
    }
    if (options != null) {
        ExploreFiltersSheet(
            visible = filtersVisible,
            options = options,
            onDismiss = { filtersVisible = false },
            onApply = feed::applyOptions,
        )
    }
}
