package moe.yumeyuka.yumehub.feature.profile

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.imePadding
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.*
import io.github.yumeyucca.lucide.*
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.AppIcon
import moe.yumeyuka.yumehub.ui.component.ReadFailureRow
import moe.yumeyuka.yumehub.ui.navigation.AppPage
import moe.yumeyuka.yumehub.ui.navigation.AppRoute
import org.koin.androidx.compose.koinViewModel

data object SocialLinksRoute : AppRoute

@Composable
fun SocialLinksPage() {
    val viewModel: SocialLinksViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current.Profile
    val common = LocalAppStrings.current.Common
    val links = state.links
    var removing by remember { mutableStateOf<String?>(null) }
    Box(Modifier.imePadding()) {
        AppPage(
            title = strings.SocialLinks,
            titleSubtitle = "@${viewModel.login}",
            locked = state.saving,
        ) {
            if (links == null) {
                item {
                    when (state.error) {
                        null -> GlasmioGroupedTableFooter(text = strings.LoadingProfile)
                        SocialError.Unconfirmed ->
                            ReadFailureRow(strings.SocialUnconfirmed, viewModel::load)
                        else -> ReadFailureRow(strings.SocialLoadFailed, viewModel::load)
                    }
                }
            } else {
                item(key = "links") {
                    if (links.isNotEmpty())
                        GlasmioGroupedList {
                            links.forEachIndexed { index, url ->
                                GlasmioListRow(
                                    title = url,
                                    showTopSeparator = index > 0,
                                    enabled = !state.saving,
                                    onClick = { removing = url },
                                    trailing = {
                                        AppIcon(
                                            Lucide.Trash2,
                                            contentDescription = strings.SocialRemove,
                                            tint = GlasmioTheme.colors.destructive,
                                        )
                                    },
                                )
                            }
                        }
                    GlasmioGroupedTableFooter(text = strings.SocialHint)
                }
                if (state.hasRoom)
                    item(key = "new-link") {
                        GlasmioGroupedList {
                            ProfileField(
                                strings.SocialUrl,
                                state.input,
                                !state.saving,
                                first = true,
                                counter = "${links.size} / 4",
                                type = KeyboardType.Uri,
                                error =
                                    when {
                                        state.duplicate -> strings.SocialDuplicate
                                        state.invalid -> strings.InvalidWebsite
                                        else -> null
                                    },
                                onChange = viewModel::edit,
                            )
                            GlasmioListRow(
                                title = strings.SocialAdd,
                                enabled = state.canAdd,
                                leading = { AppIcon(Lucide.Plus, contentDescription = null) },
                                showDisclosure = false,
                                onClick = viewModel::add,
                            )
                        }
                    }
                item(key = "status") {
                    val message =
                        when {
                            state.saving -> common.MutationPending
                            state.error == SocialError.Denied -> strings.ProfileDenied
                            state.error == SocialError.Rejected -> strings.SocialRejected
                            else -> null
                        }
                    if (message != null) GlasmioGroupedTableFooter(text = message)
                }
            }
        }
    }
    GlasmioAlertDialog(
        visible = removing != null,
        title = strings.SocialRemoveTitle,
        message = removing.orEmpty(),
        onDismissRequest = { removing = null },
        buttons =
            listOf(
                GlasmioAlertButtonSpec(
                    common.Cancel,
                    { removing = null },
                    GlasmioAlertButtonRole.Cancel,
                ),
                GlasmioAlertButtonSpec(
                    strings.SocialRemove,
                    {
                        removing?.let(viewModel::remove)
                        removing = null
                    },
                    GlasmioAlertButtonRole.Destructive,
                ),
            ),
    )
}
