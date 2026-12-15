package moe.yumeyuka.yumehub.feature.profile

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import moe.yumeyuka.yumehub.data.api.GitHubApi
import moe.yumeyuka.yumehub.data.network.SingleSubmission
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class ProfileApiTest {
    @Test
    fun socialLinkRequestsUseAccountUrlsAndAcceptNoContentOnDelete() = runBlocking {
        val json = Json { ignoreUnknownKeys = true }
        val type = "application/json".toMediaType()
        val url = "https://example.org/me"
        val payload = json.parseToJsonElement("""{"account_urls":["$url"]}""").jsonObject
        val methods = mutableListOf<String>()
        val client =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    val request = chain.request()
                    methods.add(request.method)
                    assertEquals("/user/social_accounts", request.url.encodedPath)
                    if (request.method != "GET") {
                        assertSame(SingleSubmission, request.tag(SingleSubmission::class.java))
                        val buffer = Buffer()
                        request.body!!.writeTo(buffer)
                        assertEquals(payload, json.parseToJsonElement(buffer.readUtf8()))
                    }
                    val status =
                        when (request.method) {
                            "GET" -> 200
                            "POST" -> 201
                            else -> 204
                        }
                    val response =
                        if (status == 204) "" else """[{"provider":"generic","url":"$url"}]"""
                    Response.Builder()
                        .request(request)
                        .protocol(Protocol.HTTP_1_1)
                        .message("test")
                        .code(status)
                        .body(response.toResponseBody(type))
                        .build()
                }
                .build()
        val api =
            Retrofit.Builder()
                .baseUrl("https://example.invalid/")
                .client(client)
                .addConverterFactory(json.asConverterFactory(type))
                .build()
                .create(GitHubApi::class.java)
        assertEquals(url, api.socialAccounts("test").single().url)
        assertEquals(url, api.addSocialAccount("test", payload).single().url)
        api.removeSocialAccount("test", payload)
        assertEquals(listOf("GET", "POST", "DELETE"), methods)
    }
}
