package moe.yumeyuka.yumehub.feature.profile

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.LocalGlasmioSidebarPressReset
import io.github.neoruaa.glasmio.ui.glasmioGroupedListSeparator
import io.github.yumeyucca.lucide.*
import moe.yumeyuka.yumehub.core.model.GithubWebOrigin
import moe.yumeyuka.yumehub.data.api.dto.ProfileDto
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.locale.ProfileStrings
import moe.yumeyuka.yumehub.ui.component.*
import moe.yumeyuka.yumehub.ui.component.placeholders.*
import moe.yumeyuka.yumehub.ui.platform.rememberExternalUriHandler

/** 静态居中资料头部、三个操作卡、资料卡、主页列表入口与直接渲染的 README。 */
internal fun LazyListScope.ProfileAccountContent(
    state: ProfileUiState,
    strings: ProfileStrings,
    readmeDocument: MarkdownBlockDocument?,
    readmeRetrying: Boolean,
    onRetryProfile: () -> Unit,
    onRetryReadme: () -> Unit,
    onEditStatus: () -> Unit,
    onEditProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFollowing: () -> Unit,
    onOpenRepositories: (String, Boolean) -> Unit,
    onOpenStarred: (String) -> Unit,
    onOpenOrganizations: (String) -> Unit,
) {
    val content = state as? ProfileUiState.Content
    val profile = content?.profile
    if (state !is ProfileUiState.Error) {
        item(key = "profile-header") {
            Box(Modifier.padding(bottom = 12.dp)) {
                ProfileHeader(profile, strings, onEditStatus, onOpenFollowing)
            }
        }
    }
    item(key = "profile-actions") {
        Box(Modifier.padding(bottom = 12.dp)) {
            ProfileActionCards(strings, onEditProfile, onOpenSettings)
        }
    }
    if (state is ProfileUiState.Error) {
        item(key = "profile-error") {
            ReadFailureState(
                offline = state.cause.isEmptyStateNetworkFailure(),
                message = strings.LoadFailed,
                retry = onRetryProfile,
                modifier = Modifier.fillParentMaxHeight(),
            )
        }
    }
    if (state !is ProfileUiState.Error) {
        item(key = "profile-details") {
            Box(Modifier.padding(bottom = 12.dp)) { ProfileDetailsSection(profile, strings) }
        }
        item(key = "profile-collections") {
            Box(Modifier.padding(bottom = 12.dp)) {
                ProfileCollectionsCard(
                    profile,
                    strings,
                    onOpenRepositories,
                    onOpenStarred,
                    onOpenOrganizations,
                )
            }
        }
        profileContributionItem(profile)
        profileReadmeItems(profile, readmeDocument, readmeRetrying, onRetryReadme)
    }
}

/** 三个操作卡：设置头像、编辑信息、设置，横向等分。 */
@Composable
private fun ProfileActionCards(
    strings: ProfileStrings,
    onEditProfile: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val openExternal = rememberExternalUriHandler()
    val profileEditUrl = "$GithubWebOrigin/settings/profile"
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProfileActionButton(
            label = strings.SetAvatar,
            icon = Lucide.Camera,
            modifier = Modifier.weight(1f),
            onClick = { openExternal(profileEditUrl) },
        )
        ProfileActionButton(
            label = strings.EditProfile,
            icon = Lucide.Pencil,
            modifier = Modifier.weight(1f),
            onClick = onEditProfile,
        )
        ProfileActionButton(
            label = strings.Settings,
            icon = Lucide.Settings,
            modifier = Modifier.weight(1f),
            onClick = onOpenSettings,
        )
    }
}

@Composable
private fun ProfileActionButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    GlassSurface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 58.dp),
        shape = Capsule(),
        pressResetKey = LocalGlasmioSidebarPressReset.current,
    ) {
        Column(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AppIcon(icon, contentDescription = null)
            Text(
                label,
                style = GlasmioTheme.textStyles.footnote.copy(fontSize = 12.sp),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** 资料卡统一 60dp 行高，图标放左侧，组织在第一行、地点在第二行。 */
@Composable
internal fun ProfileDetailsSection(
    profile: ProfileDto?,
    strings: ProfileStrings,
) {
    // 外壳保留；已知资料按实际行数测量，未知时的估算仅用于加载阶段。
    LoadingCard(
        loading = profile == null,
        placeholder = { ProfileDetailsPlaceholder() },
    ) {
        if (profile != null) ProfileDetailsRows(profile, strings)
    }
}

@Composable
private fun ProfileDetailsRows(profile: ProfileDto, strings: ProfileStrings) {
    val open = rememberExternalUriHandler()
    val bio = profile.bio?.trim().orEmpty()
    Column {
        if (bio.isNotEmpty())
            ProfileDetailRow(bio, strings.Biography, false, Lucide.User, multiline = true)
        ProfileDetailRow(profile.login, strings.Username, bio.isNotEmpty(), Lucide.AtSign)
        profile.company
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let {
                ProfileDetailRow(it, strings.Company, true, Lucide.Building2)
            }
        profile.location
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let {
                ProfileDetailRow(it, strings.Location, true, Lucide.MapPin)
            }
        if (profile.isHireable) ProfileDetailRow(strings.Hireable, null, true, Lucide.Briefcase)
        profile.email
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { address ->
                ProfileDetailRow(address, strings.PublicEmail, true, Lucide.Mail) {
                    open(Uri.fromParts("mailto", address, null).toString())
                }
            }
        val seen = mutableSetOf<String>()
        profile.websiteUrl
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { site ->
                val url = profileWebUrl(site)
                if (url != null) seen.add(socialKey(url))
                ProfileDetailRow(
                    site,
                    strings.Website,
                    true,
                    Lucide.Globe,
                    onClick = url?.let { { open(it) } },
                )
            }
        profile.twitterUsername
            ?.takeIf { it.matches(Regex("[A-Za-z0-9_]{1,15}")) }
            ?.let { handle ->
                seen.add("https://x.com/$handle")
                seen.add("https://twitter.com/$handle")
                ProfileDetailRow("@$handle", strings.Twitter, true, Lucide.AtSign) {
                    open("https://x.com/$handle")
                }
            }
        profile.socialAccounts.forEach { account ->
            val url = profileWebUrl(account.url)
            if (url != null && seen.add(socialKey(url))) {
                ProfileDetailRow(url, strings.SocialLinks, true, Lucide.Link) { open(url) }
            }
        }
    }
}

@Composable
internal fun rememberProfileReadmeDocument(profile: ProfileDto?): MarkdownBlockDocument? {
    val readme = profile?.readmeHtml?.takeIf(String::isNotBlank)
    val repositoryUrl = profile?.let {
        "$GithubWebOrigin/${it.login}/${if (it.isOrganization) ".github" else it.login}"
    }
    val pageUrl = profile?.let {
        val path = it.readmePath ?: if (it.isOrganization) "profile/README.md" else "README.md"
        "$repositoryUrl/blob/HEAD/${Uri.encode(path, "/")}"
    }
    return rememberMarkdownBlockDocument(
        text = "",
        enabled = readme != null,
        pageUrl = pageUrl,
        repositoryRootUrl = repositoryUrl,
        html = readme,
        readme = true,
        transparentBackground = true,
    )
}

/** README 正文：官方 HTML 按顶层块虚拟化渲染，走共享阅读分组。 */
internal fun LazyListScope.profileReadmeItems(
    profile: ProfileDto?,
    readmeDocument: MarkdownBlockDocument?,
    retrying: Boolean,
    onRetry: () -> Unit,
) {
    val readme = profile?.readmeHtml?.takeIf(String::isNotBlank)
    if (profile != null && readme == null) {
        if (!profile.readmeResolved) {
            item(key = "profile-readme:retry") {
                val strings = LocalAppStrings.current
                GlasmioGroupedList {
                    GlasmioListRow(
                        title = strings.Profile.ReadmeLoadFailed,
                        detail = strings.Common.Retry,
                        systemName = null,
                        enabled = !retrying,
                        onClick = onRetry,
                    )
                }
            }
        }
        return
    }
    markdownReadingGroup(
        keyPrefix = "profile-readme",
        document = readmeDocument,
        loading = profile == null,
        placeholder = { ReadmePlaceholder() },
    )
}

/** 只调整资料行文字大小，卡片圆角、底色和分隔线仍使用 Glasmio。 */
@Composable
private fun ProfileDetailRow(
    title: String,
    subtitle: String?,
    showSeparator: Boolean,
    icon: ImageVector,
    multiline: Boolean = false,
    onClick: (() -> Unit)? = null,
) {
    val colors = GlasmioTheme.colors
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AppIcon(icon, contentDescription = null, size = 22.dp, tint = colors.secondaryContent)
        Column(
            Modifier.weight(1f)
                .glasmioGroupedListSeparator(colors.separator, visible = showSeparator)
                .heightIn(min = 60.dp)
                .padding(vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        ) {
            Text(
                title,
                style = GlasmioTheme.textStyles.body.copy(fontSize = 16.sp, lineHeight = 22.sp),
                color = colors.content,
                maxLines = if (multiline) Int.MAX_VALUE else 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style =
                        GlasmioTheme.textStyles.footnote.copy(fontSize = 13.sp, lineHeight = 18.sp),
                    color = colors.secondaryContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (onClick != null)
            AppIcon(
                Lucide.ExternalLink,
                contentDescription = null,
                size = 16.dp,
                tint = colors.secondaryContent,
            )
    }
}
