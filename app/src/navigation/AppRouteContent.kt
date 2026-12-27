package moe.yumeyuka.yumehub.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop
import io.github.neoruaa.glasmio.scaffold.GlasmioAdaptiveNavigationState
import io.github.neoruaa.glasmio.scaffold.LocalGlasmioSidebarExpanded
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBarStyle
import kotlinx.coroutines.flow.StateFlow
import moe.yumeyuka.yumehub.core.model.RepositoryActivityKind
import moe.yumeyuka.yumehub.core.model.WorkTarget
import moe.yumeyuka.yumehub.core.model.githubWebUri
import moe.yumeyuka.yumehub.data.api.dto.RepositoryDto
import moe.yumeyuka.yumehub.data.storage.mmkv.AccountAvatar
import moe.yumeyuka.yumehub.feature.actions.ActionsPage
import moe.yumeyuka.yumehub.feature.actions.ActionsRoute
import moe.yumeyuka.yumehub.feature.commitdetail.*
import moe.yumeyuka.yumehub.feature.discovery.DiscoveryPage
import moe.yumeyuka.yumehub.feature.discovery.DiscoveryRoute
import moe.yumeyuka.yumehub.feature.discussiondetail.*
import moe.yumeyuka.yumehub.feature.editor.EditorPage
import moe.yumeyuka.yumehub.feature.editor.EditorRoute
import moe.yumeyuka.yumehub.feature.explore.ExplorePage
import moe.yumeyuka.yumehub.feature.home.HomePage
import moe.yumeyuka.yumehub.feature.issuesearch.IssueSearchPage
import moe.yumeyuka.yumehub.feature.issuesearch.IssueSearchRoute
import moe.yumeyuka.yumehub.feature.notifications.NotificationsPage
import moe.yumeyuka.yumehub.feature.profile.EditProfilePage
import moe.yumeyuka.yumehub.feature.profile.EditProfileRoute
import moe.yumeyuka.yumehub.feature.profile.FollowingPage
import moe.yumeyuka.yumehub.feature.profile.FollowingRoute
import moe.yumeyuka.yumehub.feature.profile.ProfilePage
import moe.yumeyuka.yumehub.feature.profile.ProfileRoute
import moe.yumeyuka.yumehub.feature.profile.SocialLinksPage
import moe.yumeyuka.yumehub.feature.profile.SocialLinksRoute
import moe.yumeyuka.yumehub.feature.profile.UserProfilePage
import moe.yumeyuka.yumehub.feature.profile.UserProfileRoute
import moe.yumeyuka.yumehub.feature.profilecollections.ProfileCollectionsPage
import moe.yumeyuka.yumehub.feature.profilecollections.ProfileCollectionsRoute
import moe.yumeyuka.yumehub.feature.pullrequestcommits.PullRequestCommitsPage
import moe.yumeyuka.yumehub.feature.pullrequestcommits.PullRequestCommitsRoute
import moe.yumeyuka.yumehub.feature.pullrequestdiff.PullRequestDiffPage
import moe.yumeyuka.yumehub.feature.pullrequestdiff.PullRequestDiffRoute
import moe.yumeyuka.yumehub.feature.releases.ReleasesPage
import moe.yumeyuka.yumehub.feature.releases.ReleasesRoute
import moe.yumeyuka.yumehub.feature.repositories.MyRepositoriesPage
import moe.yumeyuka.yumehub.feature.repositories.MyRepositoriesRoute
import moe.yumeyuka.yumehub.feature.repository.RepositoryPage
import moe.yumeyuka.yumehub.feature.repository.RepositoryRoute
import moe.yumeyuka.yumehub.feature.repositoryactivity.*
import moe.yumeyuka.yumehub.feature.search.ExploreSearchPage
import moe.yumeyuka.yumehub.feature.search.ExploreSearchRoute
import moe.yumeyuka.yumehub.feature.settings.LiquidGlassPage
import moe.yumeyuka.yumehub.feature.settings.LiquidGlassRoute
import moe.yumeyuka.yumehub.feature.settings.SettingsPage
import moe.yumeyuka.yumehub.feature.settings.SettingsRoute
import moe.yumeyuka.yumehub.feature.starred.StarredPage
import moe.yumeyuka.yumehub.feature.starred.StarredRoute
import moe.yumeyuka.yumehub.feature.workdetail.WorkDetailPage
import moe.yumeyuka.yumehub.feature.workdetail.WorkDetailRoute
import moe.yumeyuka.yumehub.feature.worklist.WorkListPage
import moe.yumeyuka.yumehub.feature.worklist.WorkListRoute
import moe.yumeyuka.yumehub.feature.workspaces.CommitHistoryPage
import moe.yumeyuka.yumehub.feature.workspaces.CommitHistoryRoute
import moe.yumeyuka.yumehub.feature.workspaces.WorkspacesPage
import moe.yumeyuka.yumehub.feature.workspaces.WorkspacesRoute
import moe.yumeyuka.yumehub.ui.navigation.AppPageHost
import moe.yumeyuka.yumehub.ui.navigation.AppRoute
import moe.yumeyuka.yumehub.ui.navigation.EditorSession
import moe.yumeyuka.yumehub.ui.navigation.LocalAppPageHost
import moe.yumeyuka.yumehub.ui.platform.LocalPageLinkHandler
import moe.yumeyuka.yumehub.ui.platform.rememberExternalUriOpener

/**
 * 外壳提供给全部路由的环境。
 *
 * 外壳按会变的入参整体记住这个对象，路由内容经 [LocalNavigationShellArgs] 读取。栈宿主的内容 lambda 因此不必捕获外壳 状态，外壳重组也不会波及栈内页面。
 */
@Immutable
internal class NavigationShellArgs(
    val component: AppNavigationComponent,
    val pageReports: PageInteractionLocks,
    val adaptiveNavigation: GlasmioAdaptiveNavigationState,
    val topTabs: Boolean,
    val bottomBarStyle: GlasmioNavigationBarStyle,
    /** 系统导航栏 inset；标签根另加底栏留白。 */
    val navigationInset: Dp,
    val bottomBarInset: Dp,
    val currentLogin: String,
    val accounts: StateFlow<List<AccountAvatar>>,
    val onAddAccount: () -> Unit,
    val onSwitchAccount: (String) -> Unit,
    val keepBottomBarExpanded: Boolean,
    val navigationBackdrop: LayerBackdrop,
    val onSignOut: () -> Unit,
)

internal val LocalNavigationShellArgs =
    compositionLocalOf<NavigationShellArgs> { error("LocalNavigationShellArgs 未提供") }

/** 锁按 owner 集合归属：多个页面同时上报时按集合合并，只有全部释放才解锁； 旧页面退出或上报 false 时只能释放自己那一条，不会误清别的页面的锁。 */
internal class PageInteractionLocks(private val state: AppNavigationState) {
    private val lockedOwners = mutableSetOf<Any>()

    fun setLocked(owner: Any, locked: Boolean) {
        if (locked) lockedOwners.add(owner) else lockedOwners.remove(owner)
        state.locked = lockedOwners.isNotEmpty()
    }

    fun release(owner: Any) {
        if (lockedOwners.remove(owner)) state.locked = lockedOwners.isNotEmpty()
    }
}

/**
 * 路由表：只负责把路由键映射到 feature 的整页组件，并向页面注入 [AppPageHost]。
 *
 * 外壳环境经 [LocalNavigationShellArgs] 读取，页面自己持有 `AppPage`、标题与操作。
 */
@Composable
internal fun AppRouteContent(entry: RouteEntry, navigator: AppNavigator, isCurrent: () -> Boolean) {
    val route = entry.route
    val args = LocalNavigationShellArgs.current
    val openInBrowser = rememberExternalUriOpener()
    val latestArgs by rememberUpdatedState(args)
    val tab = route.mainTab()
    val pageOwner = remember(entry) { Any() }
    val releasePage =
        remember(args.pageReports, pageOwner) { { args.pageReports.release(pageOwner) } }
    // 返回按钮只随提交锁禁用，栈顶校验由 host.backEnabled 在动作执行时补上，避免退场灰化。
    // 页面自身发起的跳转只要求仍在栈顶，避免事件回调早于锁释放的重组时被丢弃。
    val canNavigateBack: () -> Boolean = remember { { !latestArgs.component.state.locked } }
    val canNavigate = isCurrent
    val tryOpenLink: (String) -> Boolean =
        remember(entry, navigator, openInBrowser) {
            { url ->
                canNavigate() &&
                    (latestArgs.component.openLink(url) ||
                        openInBrowser(githubWebUri(url)?.toASCIIString() ?: url))
            }
        }
    val openLink: (String) -> Unit = remember(tryOpenLink) { { tryOpenLink(it) } }
    val openRoute: (AppRoute) -> Unit = { target -> if (canNavigate()) navigator.push(target) }
    val openRepository: (RepositoryDto) -> Unit = { repository ->
        repository.toRoute()?.let(openRoute)
    }
    val openProfileRepositories: (String, Boolean) -> Unit = { login, organization ->
        openRoute(
            ProfileCollectionsRoute(
                login,
                ProfileCollectionsRoute.Kind.Repositories,
                organization,
            ),
        )
    }
    val openProfileStarred: (String) -> Unit = { login ->
        openRoute(ProfileCollectionsRoute(login, ProfileCollectionsRoute.Kind.Starred))
    }
    val openProfileOrganizations: (String) -> Unit = { login ->
        openRoute(ProfileCollectionsRoute(login, ProfileCollectionsRoute.Kind.Organizations))
    }
    val openWork: (WorkTarget) -> Unit = { target ->
        openRoute(WorkDetailRoute(target.owner, target.repository, target.kind, target.number))
    }
    // 只有标签根且底栏可见时在这里预留悬浮底栏的空间。
    val bottomPadding =
        if (tab != null && !args.topTabs) {
            args.bottomBarInset + mainBottomBarClearance(args.bottomBarStyle)
        } else args.navigationInset
    // host 只能按真正会变的入参重建，否则 CompositionLocal 每次都换人。
    val hasTopTabs = tab != null && args.topTabs && !LocalGlasmioSidebarExpanded.current
    val host =
        remember(entry, navigator, bottomPadding, hasTopTabs, args.pageReports, pageOwner) {
            AppPageHost(
                bottomPadding = bottomPadding,
                backEnabled = tab == null,
                isCurrentPage = isCurrent,
                canNavigateBack = canNavigateBack,
                canNavigate = canNavigate,
                onBack = { if (canNavigate()) navigator.pop() },
                onListState = { listState ->
                    // 底栏只跟随主页列表，详情列表不上报。
                    if (tab != null && isCurrent()) {
                        latestArgs.component.state.mainListStates[tab] = listState
                    }
                },
                hasTopTabs = hasTopTabs,
                onOpenEditor = { session ->
                    if (canNavigate()) navigator.push(EditorRoute(session))
                },
                onLocked = { locked ->
                    if (isCurrent()) latestArgs.pageReports.setLocked(pageOwner, locked)
                },
                onDispose = releasePage,
            )
        }
    CompositionLocalProvider(
        LocalAppPageHost provides host,
        LocalPageLinkHandler provides openLink,
    ) {
        val renderEditor: @Composable (EditorSession) -> Unit = { session ->
            EditorPage(
                session,
                onCommit = { file, oid ->
                    openRoute(CommitDetailRoute(file.owner, file.name, oid))
                },
                onPrevious = { file, oid ->
                    openRoute(WorkspacesRoute(file.owner, file.name, oid, file.path, file = true))
                },
            )
        }
        when (route) {
            HomeTabRoute ->
                HomePage(
                    login = args.currentLogin,
                    onOpenProjects = {
                        openRoute(
                            RepositoryActivityRoute(
                                args.currentLogin,
                                "",
                                RepositoryActivityKind.PersonalProjects,
                            ),
                        )
                    },
                    onOpenDiscussions = {
                        openRoute(
                            RepositoryActivityRoute(
                                args.currentLogin,
                                "",
                                RepositoryActivityKind.PersonalDiscussions,
                            ),
                        )
                    },
                    onOpenRepositories = { openRoute(MyRepositoriesRoute) },
                    onOpenWork = { kind -> openRoute(IssueSearchRoute(kind)) },
                    onOpenStarred = { openRoute(StarredRoute) },
                    onOpenRepository = openRepository,
                    onOpenOrganizations = { openProfileOrganizations(args.currentLogin) },
                )
            NotificationsTabRoute ->
                NotificationsPage(
                    onOpenWork = { owner, name, kind, number, anchor, onEntered ->
                        if (canNavigate())
                            navigator.push(
                                WorkDetailRoute(owner, name, kind, number, anchor = anchor),
                                onEntered,
                            )
                    },
                    onOpenWeb = { url -> canNavigateBack() && tryOpenLink(url) },
                )
            ExploreTabRoute ->
                ExplorePage(
                    onOpenTrending = { openRoute(DiscoveryRoute.Trending) },
                    onOpenFeatured = { openRoute(DiscoveryRoute.Featured) },
                    onOpenRepository = openRepository,
                    onOpenWork = openWork,
                    onOpenUser = { user ->
                        user.login
                            ?.takeIf { it.isNotBlank() }
                            ?.let { login ->
                                openRoute(
                                    UserProfileRoute(
                                        login = login,
                                        avatarUrl = user.avatarUrl,
                                        name = user.name,
                                        organization = user.type == "Organization",
                                    ),
                                )
                            }
                    },
                )
            is DiscoveryRoute -> DiscoveryPage(route, args.currentLogin, openRepository)
            EditProfileRoute -> EditProfilePage { openRoute(SocialLinksRoute) }
            SocialLinksRoute -> SocialLinksPage()
            ProfileRoute ->
                ProfilePage(
                    accounts = args.accounts.collectAsStateWithLifecycle().value,
                    onAddAccount = {
                        if (canNavigate() && canNavigateBack()) latestArgs.onAddAccount()
                    },
                    onSwitchAccount = { login ->
                        if (canNavigate() && canNavigateBack()) latestArgs.onSwitchAccount(login)
                    },
                    onEditProfile = { openRoute(EditProfileRoute) },
                    onOpenSettings = { openRoute(SettingsRoute) },
                    onOpenFollowing = { openRoute(FollowingRoute(args.currentLogin)) },
                    onOpenRepositories = openProfileRepositories,
                    onOpenStarred = openProfileStarred,
                    onOpenOrganizations = openProfileOrganizations,
                )
            is ExploreSearchRoute ->
                ExploreSearchPage(
                    onOpenRepository = openRepository,
                    onOpenWork = openWork,
                    onOpenUser = { user ->
                        user.login?.let {
                            openRoute(
                                UserProfileRoute(
                                    it,
                                    user.avatarUrl,
                                    user.name,
                                    organization = user.type == "Organization",
                                ),
                            )
                        }
                    },
                    onOpenFile = { file, line ->
                        openRoute(
                            WorkspacesRoute(
                                file.owner,
                                file.repository,
                                file.ref,
                                file.path,
                                true,
                                line?.let { "L$it" },
                            ),
                        )
                    },
                )
            is EditorRoute -> renderEditor(route.session)
            is FollowingRoute ->
                FollowingPage(
                    route.login,
                    initialFollowing = route.initialFollowing,
                    onOpenUser = { login, avatarUrl, name, nodeId ->
                        openRoute(UserProfileRoute(login, avatarUrl, name, nodeId))
                    },
                )
            is UserProfileRoute ->
                UserProfilePage(
                    login = route.login,
                    avatarUrl = route.avatarUrl,
                    name = route.name,
                    nodeId = route.nodeId,
                    organization = route.organization,
                    onOpenFollowing = { openRoute(FollowingRoute(it)) },
                    onOpenRepositories = openProfileRepositories,
                    onOpenStarred = openProfileStarred,
                    onOpenOrganizations = openProfileOrganizations,
                )
            is ProfileCollectionsRoute ->
                ProfileCollectionsPage(
                    route = route,
                    onOpenRepository = openRepository,
                    onOpenOrganization = { login, avatarUrl, name ->
                        openRoute(UserProfileRoute(login, avatarUrl, name, organization = true))
                    },
                )
            SettingsRoute ->
                SettingsPage(
                    onOpenLiquidGlass = { openRoute(LiquidGlassRoute) },
                    onSignOut = { if (canNavigate()) latestArgs.onSignOut() },
                )
            LiquidGlassRoute -> LiquidGlassPage()
            MyRepositoriesRoute ->
                MyRepositoriesPage(
                    login = args.currentLogin,
                    onOpenRepository = openRepository,
                )
            StarredRoute ->
                StarredPage(
                    login = args.currentLogin,
                    onOpenRepository = openRepository,
                )
            is IssueSearchRoute ->
                IssueSearchPage(
                    login = args.currentLogin,
                    kind = route.kind,
                    onOpenWork = openWork,
                )
            is RepositoryRoute ->
                RepositoryPage(
                    owner = route.owner,
                    name = route.name,
                    onOpenWorkList = { owner, name, kind, createInitially ->
                        openRoute(WorkListRoute(owner, name, kind, createInitially))
                    },
                    onCreateDiscussion = { owner, name ->
                        openRoute(
                            RepositoryActivityRoute(
                                owner,
                                name,
                                RepositoryActivityKind.Discussions,
                                createInitially = true,
                            ),
                        )
                    },
                    onOpenLicense = { owner, name ->
                        openRoute(WorkspacesRoute(owner, name, license = true))
                    },
                    onOpenWorkspaces = { owner, name, ref, path, file, anchor ->
                        openRoute(WorkspacesRoute(owner, name, ref, path, file, anchor))
                    },
                    onOpenRepository = { owner, name -> openRoute(RepositoryRoute(owner, name)) },
                    onExit = host.onBack,
                    readme = route.readme,
                )
            is WorkspacesRoute ->
                WorkspacesPage(
                    route = route,
                    renderEditor = renderEditor,
                    onOpenCommitHistory = { ref ->
                        openRoute(CommitHistoryRoute(route.owner, route.name, ref))
                    },
                )
            is RepositoryActivityRoute ->
                RepositoryActivityPage(
                    route = route,
                    account = args.currentLogin,
                    onOpenDiscussion = { owner, name, number ->
                        openRoute(DiscussionDetailRoute(owner, name, number))
                    },
                )
            is ActionsRoute ->
                ActionsPage(
                    route,
                    args.currentLogin,
                    open = openRoute,
                )
            is PullRequestDiffRoute -> PullRequestDiffPage(route, args.currentLogin)
            is PullRequestCommitsRoute ->
                PullRequestCommitsPage(route, args.currentLogin) { oid ->
                    openRoute(CommitDetailRoute(route.owner, route.name, oid))
                }
            is CommitDetailRoute -> CommitDetailPage(route, args.currentLogin)
            is ReleasesRoute ->
                ReleasesPage(
                    route,
                    args.currentLogin,
                    onOpenRepository = { openRoute(RepositoryRoute(route.owner, route.name)) },
                    onOpenUser = { login, avatar -> openRoute(UserProfileRoute(login, avatar)) },
                )
            is DiscussionDetailRoute ->
                DiscussionDetailPage(route, args.currentLogin) { id, anchor ->
                    openRoute(route.copy(parentId = id, anchor = anchor))
                }
            is CommitHistoryRoute ->
                CommitHistoryPage(owner = route.owner, name = route.name, ref = route.ref)
            is WorkListRoute ->
                WorkListPage(
                    owner = route.owner,
                    name = route.name,
                    kind = route.kind,
                    login = args.currentLogin,
                    createInitially = route.createInitially,
                    onOpenDetail = { number, title ->
                        openRoute(
                            WorkDetailRoute(route.owner, route.name, route.kind, number, title),
                        )
                    },
                )
            is WorkDetailRoute ->
                WorkDetailPage(
                    owner = route.owner,
                    name = route.name,
                    kind = route.kind,
                    number = route.number,
                    title = route.title,
                    anchor = route.anchor,
                    login = args.currentLogin,
                    onOpenFiles = {
                        openRoute(PullRequestDiffRoute(route.owner, route.name, route.number))
                    },
                    onOpenCommits = {
                        openRoute(PullRequestCommitsRoute(route.owner, route.name, route.number))
                    },
                    onOpenCommitGroup = { commits ->
                        openRoute(
                            PullRequestCommitsRoute(
                                route.owner,
                                route.name,
                                route.number,
                                activityCommits = commits,
                            ),
                        )
                    },
                    onOpenCommit = { oid ->
                        openRoute(CommitDetailRoute(route.owner, route.name, oid))
                    },
                    onOpenWork = { owner, name, kind, number ->
                        openRoute(WorkDetailRoute(owner, name, kind, number))
                    },
                    onResolveKind = { kind ->
                        if (canNavigate()) {
                            navigator.replaceTop(entry, route.copy(kind = kind, title = null))
                        }
                    },
                )
            else -> Unit
        }
    }
}

private fun RepositoryDto.toRoute(): RepositoryRoute? {
    val fullName = fullName?.split('/', limit = 3)
    val owner = owner?.login ?: fullName?.getOrNull(0)
    val name = fullName?.getOrNull(1)
    val resolvedName = this.name ?: name
    return if (!owner.isNullOrBlank() && !resolvedName.isNullOrBlank()) {
        RepositoryRoute(owner, resolvedName)
    } else {
        null
    }
}
