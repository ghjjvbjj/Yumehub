package moe.yumeyuka.yumehub.data.api.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** REST /user 只取编辑表单需要的公开字段，不把整个账号响应写入缓存。 */
@Serializable
data class EditableProfile(
    val login: String,
    val name: String? = null,
    val bio: String? = null,
    val company: String? = null,
    val location: String? = null,
    val blog: String? = null,
    val email: String? = null,
    @SerialName("twitter_username") val twitter: String? = null,
    val hireable: Boolean? = null,
) {
    /** GitHub 部分空字段返回 null；表单清空后不能遗漏显式清除操作。 */
    fun changesFrom(original: EditableProfile): JsonObject = buildJsonObject {
        require(login == original.login)
        fun field(key: String, value: String?, previous: String?) {
            val text = value.orEmpty().trim()
            if (text != previous.orEmpty().trim()) put(key, text)
        }
        field("name", name, original.name)
        field("bio", bio, original.bio)
        field("company", company, original.company)
        field("location", location, original.location)
        field("blog", blog, original.blog)
        field("email", email, original.email)
        val handle = twitter.orEmpty().trim().removePrefix("@")
        if (handle != original.twitter.orEmpty()) {
            if (handle.isEmpty()) put("twitter_username", JsonNull)
            else put("twitter_username", handle)
        }
        if ((hireable == true) != (original.hireable == true)) put("hireable", hireable == true)
    }
}
