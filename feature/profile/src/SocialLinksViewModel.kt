package moe.yumeyuka.yumehub.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.net.URI
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import moe.yumeyuka.yumehub.data.repository.ProfileRepository
import retrofit2.HttpException

/** Only HTTP(S) links may be passed to the platform URI handler. */
internal fun profileWebUrl(input: String): String? {
    val text = input.trim()
    val url = if ("://" in text) text else "https://$text"
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    if (
        uri.scheme?.lowercase() !in setOf("http", "https") ||
            uri.host.isNullOrBlank() ||
            uri.userInfo != null ||
            uri.port !in -1..65535 ||
            uri.port == 0
    )
        return null
    return uri.scheme.lowercase() + url.substring(uri.scheme.length)
}

internal fun socialKey(url: String): String {
    val uri = URI(profileWebUrl(url) ?: return url)
    return uri.scheme +
        "://" +
        uri.rawAuthority.lowercase() +
        uri.rawPath.trimEnd('/') +
        (uri.rawQuery?.let { "?$it" } ?: "") +
        (uri.rawFragment?.let { "#$it" } ?: "")
}

internal enum class SocialError {
    Load,
    Denied,
    Rejected,
    Unconfirmed,
}

internal data class SocialLinksState(
    val links: List<String>? = null,
    val input: String = "",
    val saving: Boolean = false,
    val error: SocialError? = null,
) {
    val url = profileWebUrl(input)
    val duplicate = url != null && links.orEmpty().any { socialKey(it) == socialKey(url) }
    val invalid = input.isNotBlank() && (url == null || !URI(url).host.contains('.'))
    val hasRoom = links != null && links.size < 4
    val canAdd = hasRoom && !saving && url != null && !invalid && !duplicate
}

internal class SocialLinksViewModel(repository: ProfileRepository) : ViewModel() {
    val login = repository.account
    private val editor = repository.editor()
    private val mutable = MutableStateFlow(SocialLinksState())
    val state = mutable.asStateFlow()

    init {
        load()
    }

    fun load() {
        val current = state.value
        if (current.saving) return
        mutable.value = SocialLinksState(input = current.input)
        viewModelScope.launch {
            try {
                val links = editor.socialLinks()
                mutable.value = SocialLinksState(links, current.input)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                mutable.value = mutable.value.copy(error = SocialError.Load)
            }
        }
    }

    fun edit(value: String) {
        val current = state.value
        if (!current.saving) mutable.value = current.copy(input = value, error = null)
    }

    fun add() {
        val current = state.value
        if (current.canAdd) submit(requireNotNull(current.url), remove = false)
    }

    fun remove(url: String) {
        val current = state.value
        if (!current.saving && url in current.links.orEmpty()) submit(url, remove = true)
    }

    private fun submit(url: String, remove: Boolean) {
        val current = state.value
        mutable.value = current.copy(saving = true, error = null)
        viewModelScope.launch {
            try {
                editor.changeSocialLink(url, remove)
            } catch (e: Exception) {
                currentCoroutineContext().ensureActive()
                mutable.value =
                    when ((e as? HttpException)?.code()) {
                        401,
                        403 -> current.copy(error = SocialError.Denied)
                        422 -> current.copy(error = SocialError.Rejected)
                        else ->
                            SocialLinksState(input = current.input, error = SocialError.Unconfirmed)
                    }
                return@launch
            }
            // The write is acknowledged. If the subsequent GET fails, retry only the read.
            val input = if (remove) current.input else ""
            mutable.value =
                try {
                    SocialLinksState(editor.socialLinks(), input)
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    SocialLinksState(input = input, error = SocialError.Load)
                }
        }
    }
}
