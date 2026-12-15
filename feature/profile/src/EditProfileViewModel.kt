package moe.yumeyuka.yumehub.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.yumeyuka.yumehub.data.api.dto.EditableProfile
import moe.yumeyuka.yumehub.data.repository.ProfileRepository
import retrofit2.HttpException

internal enum class ProfileSaveError {
    Denied,
    Rejected,
    Failed,
    Unconfirmed,
    EmailUnchanged,
}

internal data class EditProfileState(
    val original: EditableProfile? = null,
    val draft: EditableProfile? = original,
    val loadFailed: Boolean = false,
    val saving: Boolean = false,
    val saved: Boolean = false,
    val error: ProfileSaveError? = null,
) {
    private val changes =
        if (draft != null && original != null) draft.changesFrom(original) else emptyMap()
    val dirty = changes.isNotEmpty()
    val bioLength = draft?.bio.orEmpty().trim().let { it.codePointCount(0, it.length) }
    val invalidBio = "bio" in changes && bioLength > 160
    val invalidEmail =
        "email" in changes &&
            draft?.email.orEmpty().trim().let {
                it.isNotEmpty() && !it.matches(Regex("""[^\s@]+@[^\s@]+\.[^\s@]+"""))
            }
    val invalidWebsite =
        "blog" in changes &&
            draft?.blog.orEmpty().trim().let {
                it.isNotEmpty() && profileWebUrl(it) == null
            }
    val invalidTwitter =
        draft?.twitter.orEmpty().trim().let {
            it != original?.twitter.orEmpty() &&
                it.isNotEmpty() &&
                !it.matches(Regex("@?[A-Za-z0-9_]{1,15}"))
        }

    // GitHub can accept the PATCH but keep the email private. Do not report a full save.
    fun afterSave(result: EditableProfile): EditProfileState {
        if (
            "email" in changes &&
                !result.email.orEmpty().equals(draft?.email.orEmpty().trim(), true)
        ) {
            return EditProfileState(
                original = result,
                draft = result.copy(email = draft?.email),
                error = ProfileSaveError.EmailUnchanged,
            )
        }
        return EditProfileState(original = result, saved = true)
    }

    val canSave =
        dirty &&
            !saving &&
            !saved &&
            !invalidBio &&
            !invalidEmail &&
            !invalidWebsite &&
            !invalidTwitter
}

internal class EditProfileViewModel(repository: ProfileRepository) : ViewModel() {
    private val editor = repository.editor()
    private val mutableState = MutableStateFlow(EditProfileState())
    val state = mutableState.asStateFlow()

    init {
        load()
    }

    fun load() {
        mutableState.value = EditProfileState()
        viewModelScope.launch {
            mutableState.value =
                try {
                    EditProfileState(original = editor.load())
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    EditProfileState(loadFailed = true)
                }
        }
    }

    fun edit(change: EditableProfile.() -> EditableProfile) {
        val current = state.value
        if (current.saving || current.saved) return
        val draft = current.draft ?: return
        mutableState.value = current.copy(draft = draft.change(), error = null)
    }

    fun save() {
        val current = state.value
        if (!current.canSave) return
        mutableState.value = current.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                val result =
                    editor.save(requireNotNull(current.original), requireNotNull(current.draft))
                mutableState.value = current.afterSave(result)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                val error =
                    when ((e as? HttpException)?.code()) {
                        401,
                        403 -> ProfileSaveError.Denied
                        422 -> ProfileSaveError.Rejected
                        null -> ProfileSaveError.Unconfirmed
                        else -> ProfileSaveError.Failed
                    }
                mutableState.value = current.copy(error = error)
            }
        }
    }
}
