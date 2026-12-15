package moe.yumeyuka.yumehub.feature.profile

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import moe.yumeyuka.yumehub.data.cache.DataDomain
import moe.yumeyuka.yumehub.data.cache.WritePhase
import moe.yumeyuka.yumehub.data.storage.mmkv.AccountAvatar
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.navigation.AppPage
import moe.yumeyuka.yumehub.ui.navigation.AppRoute
import moe.yumeyuka.yumehub.ui.navigation.PageRefreshEffect
import org.koin.androidx.compose.koinViewModel

data object ProfileRoute : AppRoute

@Composable
fun ProfilePage(
    accounts: List<AccountAvatar>,
    onAddAccount: () -> Unit,
    onSwitchAccount: (String) -> Unit,
    onEditProfile: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFollowing: () -> Unit,
    onOpenRepositories: (String, Boolean) -> Unit,
    onOpenStarred: (String) -> Unit,
    onOpenOrganizations: (String) -> Unit,
) {
    val strings = LocalAppStrings.current
    val viewModel: ProfileViewModel = koinViewModel()
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val statusEditor by viewModel.statusEditor.collectAsStateWithLifecycle()
    val readmeRetrying by viewModel.readmeRetrying.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LaunchedEffect(viewModel, context) {
        viewModel.statusMessages.collect { message ->
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
        }
    }
    PageRefreshEffect(
        viewModel,
        DataDomain.Profile,
        DataDomain.Relationships,
        enabled = statusEditor?.blocksRefresh != true,
    ) {
        viewModel.refresh()
    }
    val profile = (state as? ProfileUiState.Content)?.profile
    val readmeDocument = rememberProfileReadmeDocument(profile)
    AppPage(
        title = strings.Profile.Title,
        showTitle = false,
        back = true,
        horizontalPadding = 12.dp,
        itemSpacing = 0.dp,
        actions = { ProfileAccountMenu(accounts, onAddAccount, onSwitchAccount) },
        backgroundColor = GlasmioTheme.colors.groupedBackground,
    ) {
        ProfileAccountContent(
            state = state,
            strings = strings.Profile,
            readmeDocument = readmeDocument,
            readmeRetrying = readmeRetrying,
            onRetryProfile = viewModel::refresh,
            onRetryReadme = viewModel::retryReadme,
            onEditStatus = viewModel::openStatusEditor,
            onEditProfile = onEditProfile,
            onOpenSettings = onOpenSettings,
            onOpenFollowing = onOpenFollowing,
            onOpenRepositories = onOpenRepositories,
            onOpenStarred = onOpenStarred,
            onOpenOrganizations = onOpenOrganizations,
        )
    }
    ProfileStatusSheet(
        state = statusEditor,
        uncertain = (state as? ProfileUiState.Content)?.statusPhase == WritePhase.UNCERTAIN,
        strings = strings.Profile,
        common = strings.Common,
        onDismiss = viewModel::dismissStatusEditor,
        onEmojiChange = viewModel::setStatusEmoji,
        onMessageChange = viewModel::setStatusMessage,
        onLimitedAvailabilityChange = viewModel::setStatusLimitedAvailability,
        onExpiryChange = viewModel::setStatusExpiry,
        onOrganizationChange = viewModel::setStatusOrganization,
        onSave = viewModel::saveStatus,
        onClear = viewModel::clearStatus,
    )
}
