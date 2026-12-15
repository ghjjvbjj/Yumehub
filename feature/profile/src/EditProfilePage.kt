package moe.yumeyuka.yumehub.feature.profile

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonRole
import io.github.neoruaa.glasmio.ui.GlasmioAlertButtonSpec
import io.github.neoruaa.glasmio.ui.GlasmioAlertDialog
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioGroupedTableFooter
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
import io.github.neoruaa.glasmio.ui.glasmioGroupedListSeparator
import io.github.yumeyucca.lucide.Check
import io.github.yumeyucca.lucide.Lucide
import moe.yumeyuka.yumehub.core.model.GithubWebOrigin
import moe.yumeyuka.yumehub.locale.LocalAppStrings
import moe.yumeyuka.yumehub.ui.component.ReadFailureRow
import moe.yumeyuka.yumehub.ui.component.ToolbarActions
import moe.yumeyuka.yumehub.ui.component.rememberFormTextFieldState
import moe.yumeyuka.yumehub.ui.component.toolbarIcon
import moe.yumeyuka.yumehub.ui.navigation.AppBackHandler
import moe.yumeyuka.yumehub.ui.navigation.AppPage
import moe.yumeyuka.yumehub.ui.navigation.AppRoute
import moe.yumeyuka.yumehub.ui.navigation.LocalAppPageHost
import moe.yumeyuka.yumehub.ui.platform.rememberExternalUriHandler
import org.koin.androidx.compose.koinViewModel

data object EditProfileRoute : AppRoute

@Composable
fun EditProfilePage(onSocialLinks: () -> Unit) {
    val viewModel: EditProfileViewModel = koinViewModel()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current.Profile
    val common = LocalAppStrings.current.Common
    val host = requireNotNull(LocalAppPageHost.current)
    val context = LocalContext.current
    val openExternal = rememberExternalUriHandler()
    var confirmDiscard by remember { mutableStateOf(false) }
    val back = {
        if (state.dirty) confirmDiscard = true else host.onBack()
    }
    AppBackHandler(enabled = state.dirty && !state.saving, onBack = back)
    LaunchedEffect(state.saved, host.backEnabled) {
        if (state.saved && host.backEnabled) {
            Toast.makeText(context, strings.ProfileSaved, Toast.LENGTH_SHORT).show()
            host.onBack()
        }
    }
    val draft = state.draft
    val enabled = !state.saving && !state.saved
    Box(Modifier.imePadding()) {
        AppPage(
            title = strings.EditProfile,
            titleSubtitle = draft?.let { "@${it.login}" },
            onBack = back,
            locked = state.saving,
            actions = {
                ToolbarActions(
                    toolbarIcon(
                        Lucide.Check,
                        common.Save,
                        enabled = state.canSave,
                        onClick = viewModel::save,
                    ),
                )
            },
        ) {
            if (draft == null) {
                item {
                    if (state.loadFailed) ReadFailureRow(strings.LoadFailed, viewModel::load)
                    else GlasmioGroupedTableFooter(text = strings.LoadingProfile)
                }
            } else {
                item(key = "identity") {
                    GlasmioGroupedList {
                        ProfileField(strings.DisplayName, draft.name, enabled, first = true) {
                            viewModel.edit { copy(name = it) }
                        }
                        ProfileField(
                            strings.Biography,
                            draft.bio,
                            enabled,
                            multiline = true,
                            counter = "${state.bioLength} / 160",
                            error = strings.InvalidBio.takeIf { state.invalidBio },
                        ) {
                            viewModel.edit { copy(bio = it) }
                        }
                    }
                }
                item(key = "work") {
                    GlasmioGroupedList {
                        ProfileField(strings.Company, draft.company, enabled, first = true) {
                            viewModel.edit { copy(company = it) }
                        }
                        ProfileField(strings.Location, draft.location, enabled) {
                            viewModel.edit { copy(location = it) }
                        }
                        GlasmioListRow(
                            title = strings.Hireable,
                            systemName = null,
                            trailing = {
                                GlasmioSwitch(
                                    checked = draft.hireable == true,
                                    enabled = enabled,
                                    onTintColor = GlasmioTheme.colors.accent,
                                    onCheckedChange = { viewModel.edit { copy(hireable = it) } },
                                )
                            },
                        )
                    }
                }
                item(key = "contact") {
                    GlasmioGroupedList {
                        ProfileField(
                            strings.Website,
                            draft.blog,
                            enabled,
                            first = true,
                            type = KeyboardType.Uri,
                            error = strings.InvalidWebsite.takeIf { state.invalidWebsite },
                        ) {
                            viewModel.edit { copy(blog = it) }
                        }
                        ProfileField(
                            strings.Twitter,
                            draft.twitter,
                            enabled,
                            type = KeyboardType.Ascii,
                            error = strings.InvalidTwitter.takeIf { state.invalidTwitter },
                        ) {
                            viewModel.edit { copy(twitter = it) }
                        }
                        ProfileField(
                            strings.PublicEmail,
                            draft.email,
                            enabled,
                            type = KeyboardType.Email,
                            error =
                                when {
                                    state.invalidEmail -> strings.InvalidEmail
                                    state.error == ProfileSaveError.EmailUnchanged ->
                                        strings.EmailUnchanged
                                    else -> null
                                },
                        ) {
                            viewModel.edit { copy(email = it) }
                        }
                    }
                    GlasmioGroupedTableFooter(text = strings.PublicEmailHint)
                }
            }
            item(key = "social-links") {
                GlasmioGroupedList {
                    GlasmioListRow(
                        title = strings.SocialLinks,
                        showTopSeparator = false,
                        enabled = enabled,
                        onClick = onSocialLinks,
                    )
                }
            }
            item(key = "web") {
                GlasmioGroupedList {
                    GlasmioListRow(
                        title = strings.EditOnWeb,
                        showTopSeparator = false,
                        enabled = enabled,
                        showDisclosure = true,
                        onClick = { openExternal("$GithubWebOrigin/settings/profile") },
                    )
                }
            }
        }
    }
    LaunchedEffect(state.error, state.saving) {
        val message =
            when (state.error) {
                ProfileSaveError.EmailUnchanged -> strings.EmailUnchanged
                ProfileSaveError.Denied -> strings.ProfileDenied
                ProfileSaveError.Rejected -> strings.ProfileRejected
                ProfileSaveError.Failed -> strings.ProfileSaveFailed
                ProfileSaveError.Unconfirmed -> common.MutationUncertain
                null -> if (state.saving) common.MutationPending else return@LaunchedEffect
            }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
    GlasmioAlertDialog(
        visible = confirmDiscard,
        title = strings.DiscardTitle,
        message = strings.DiscardMessage,
        onDismissRequest = { confirmDiscard = false },
        buttons =
            listOf(
                GlasmioAlertButtonSpec(
                    common.Cancel,
                    { confirmDiscard = false },
                    GlasmioAlertButtonRole.Cancel,
                ),
                GlasmioAlertButtonSpec(
                    strings.Discard,
                    {
                        confirmDiscard = false
                        host.onBack()
                    },
                    GlasmioAlertButtonRole.Destructive,
                ),
            ),
    )
}

@Composable
internal fun ProfileField(
    label: String,
    value: String?,
    enabled: Boolean,
    first: Boolean = false,
    multiline: Boolean = false,
    counter: String? = null,
    type: KeyboardType = KeyboardType.Text,
    error: String? = null,
    onChange: (String) -> Unit,
) {
    val colors = GlasmioTheme.colors
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp)
            .glasmioGroupedListSeparator(colors.separator, visible = !first)
            .padding(top = 10.dp),
    ) {
        Row(Modifier.fillMaxWidth()) {
            Text(
                label,
                modifier = Modifier.weight(1f),
                style = GlasmioTheme.textStyles.footnote,
                color = colors.secondaryContent,
            )
            if (counter != null)
                Text(
                    counter,
                    style = GlasmioTheme.textStyles.footnote,
                    color = if (error == null) colors.secondaryContent else colors.destructive,
                )
        }
        BasicTextField(
            state = rememberFormTextFieldState(value.orEmpty(), onChange),
            enabled = enabled,
            lineLimits =
                if (multiline) TextFieldLineLimits.MultiLine(minHeightInLines = 2)
                else TextFieldLineLimits.SingleLine,
            keyboardOptions = KeyboardOptions(keyboardType = type),
            textStyle = GlasmioTheme.textStyles.body.copy(color = colors.content),
            cursorBrush = SolidColor(colors.accent),
            modifier =
                Modifier.fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .semantics { contentDescription = label }
                    .padding(top = 5.dp, bottom = 10.dp),
        )
        if (error != null)
            Text(
                error,
                Modifier.padding(bottom = 10.dp),
                style = GlasmioTheme.textStyles.footnote,
                color = colors.destructive,
            )
    }
}
