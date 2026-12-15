package moe.yumeyuka.yumehub.feature.profile

import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import moe.yumeyuka.yumehub.data.api.dto.EditableProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EditProfileStateTest {
    private val original = EditableProfile(login = "viewer", name = "Alice", twitter = "alice")

    @Test
    fun unchangedAndRevertedFieldsDoNotEnableSave() {
        val state = EditProfileState(original)
        assertFalse(state.canSave)
        assertFalse(
            state.copy(draft = original.copy(bio = "", hireable = false, twitter = "@alice")).dirty,
        )
        assertFalse(state.copy(draft = original.copy(name = "Bob"), saving = true).canSave)
    }

    @Test
    fun patchOnlyIncludesEditedFieldsAndExplicitClears() {
        val edited = original.copy(name = "", twitter = "", hireable = true, bio = "  Hello  ")
        assertEquals(
            mapOf(
                "name" to JsonPrimitive(""),
                "twitter_username" to JsonNull,
                "hireable" to JsonPrimitive(true),
                "bio" to JsonPrimitive("Hello"),
            ),
            edited.changesFrom(original),
        )
        assertEquals(
            JsonPrimitive("bob"),
            original.copy(twitter = "@bob").changesFrom(original)["twitter_username"],
        )
        assertEquals(
            JsonPrimitive(false),
            original.copy(hireable = false).changesFrom(original.copy(hireable = true))["hireable"],
        )
    }

    @Test
    fun rejectsDifferentAccounts() {
        assertThrows(IllegalArgumentException::class.java) {
            original.copy(login = "other").changesFrom(original)
        }
    }

    @Test
    fun validatesChangesWithoutBlockingExistingValues() {
        fun valid(draft: EditableProfile) = EditProfileState(original, draft).canSave
        assertTrue(
            valid(
                original.copy(
                    bio = "🌙".repeat(160),
                    blog = "example.com",
                    email = "a+b@example.com",
                ),
            ),
        )
        assertFalse(valid(original.copy(bio = "🌙".repeat(161))))
        assertFalse(valid(original.copy(email = "a@")))
        assertFalse(valid(original.copy(blog = "javascript:alert(1)")))
        assertFalse(valid(original.copy(twitter = "@")))
        val existing = original.copy(blog = "my home")
        assertTrue(EditProfileState(existing, existing.copy(name = "Bob")).canSave)
    }

    @Test
    fun privateEmailDoesNotHideSuccessfulChangesOrDiscardUnsavedEmail() {
        val draft = original.copy(name = "New", email = "public@example.org")
        val response = draft.copy(email = null)
        val state = EditProfileState(original, draft).afterSave(response)
        assertFalse(state.saved)
        assertEquals(ProfileSaveError.EmailUnchanged, state.error)
        assertEquals(setOf("email"), state.draft!!.changesFrom(state.original!!).keys)
        assertTrue(state.afterSave(draft).saved)
        assertTrue(EditProfileState(draft, response).afterSave(response).saved)
    }

    @Test
    fun biographyCounterMatchesSubmittedUnicodeText() {
        val state = EditProfileState(original, original.copy(bio = "  你好🌙  "))
        assertEquals(3, state.bioLength)
        assertTrue(state.canSave)
    }

    @Test
    fun socialLinksRequireAValidWebsiteAndRoomOnTheProfile() {
        val state = SocialLinksState(emptyList(), " example.com/Alice ")
        assertEquals("https://example.com/Alice", state.url)
        assertTrue(state.canAdd)
        assertFalse(state.copy(links = null).canAdd)
        assertFalse(state.copy(saving = true).canAdd)
        assertFalse(state.copy(links = List(4) { "https://example.com/$it" }).canAdd)
        for (input in
            listOf(
                "",
                "not a url",
                "not-a-url",
                "javascript:alert(1)",
                "file:///photo",
                "https://a@b.org",
                "https://example.com:65536",
            )) {
            assertFalse(input, state.copy(input = input).canAdd)
        }
    }

    @Test
    fun socialLinkDuplicatesIgnoreCaseOfHostButNotOfPath() {
        val state = SocialLinksState(listOf("https://EXAMPLE.com/Alice/"), "example.com/Alice")
        assertTrue(state.duplicate)
        assertFalse(state.canAdd)
        assertTrue(state.copy(input = "example.com/alice").canAdd)
        assertTrue(state.copy(input = "example.com/Alice?id=1").canAdd)
    }
}
