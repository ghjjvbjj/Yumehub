package moe.yumeyuka.yumehub.data.api

import kotlinx.serialization.json.JsonObject
import moe.yumeyuka.yumehub.data.api.dto.EditableProfile
import moe.yumeyuka.yumehub.data.api.dto.ForkRepositoryRequest
import moe.yumeyuka.yumehub.data.api.dto.ProfileSocialAccountDto
import moe.yumeyuka.yumehub.data.api.dto.RepositoryDto
import moe.yumeyuka.yumehub.data.api.dto.RepositoryLicenseDto
import moe.yumeyuka.yumehub.data.markdown.GithubMarkdownRequest
import moe.yumeyuka.yumehub.data.network.SingleSubmission
import okhttp3.ResponseBody
import retrofit2.Call
import retrofit2.SkipCallbackExecutor
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.Header
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Streaming
import retrofit2.http.Tag

interface GitHubApi {
    @GET("user")
    suspend fun editableProfile(@Header("Authorization") authorization: String): EditableProfile

    @PATCH("user")
    suspend fun updateProfile(
        @Header("Authorization") authorization: String,
        @Body changes: JsonObject,
        @Tag policy: SingleSubmission = SingleSubmission,
    ): EditableProfile

    @GET("user/social_accounts")
    suspend fun socialAccounts(
        @Header("Authorization") authorization: String,
    ): List<ProfileSocialAccountDto>

    @POST("user/social_accounts")
    suspend fun addSocialAccount(
        @Header("Authorization") authorization: String,
        @Body body: JsonObject,
        @Tag policy: SingleSubmission = SingleSubmission,
    ): List<ProfileSocialAccountDto>

    @HTTP(method = "DELETE", path = "user/social_accounts", hasBody = true)
    suspend fun removeSocialAccount(
        @Header("Authorization") authorization: String,
        @Body body: JsonObject,
        @Tag policy: SingleSubmission = SingleSubmission,
    )

    @SkipCallbackExecutor
    @Streaming
    @POST("markdown")
    fun renderMarkdown(@Body request: GithubMarkdownRequest): Call<ResponseBody>

    @POST("repos/{owner}/{repo}/forks")
    suspend fun forkRepository(
        @Path("owner") owner: String,
        @Path("repo") repository: String,
        @Body request: ForkRepositoryRequest,
        @Header("Authorization") authorization: String? = null,
        @Tag policy: SingleSubmission = SingleSubmission,
    ): RepositoryDto

    @GET("repos/{owner}/{repo}/license")
    suspend fun getRepositoryLicense(
        @Path("owner") owner: String,
        @Path("repo") repository: String,
    ): RepositoryLicenseDto
}
