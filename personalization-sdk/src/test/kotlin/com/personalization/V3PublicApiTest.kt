package com.personalization

import android.content.Context
import com.personalization.popups.PopupsV3
import com.personalization.ui.widgets.PersonalizationStories
import com.personalization.ui.widgets.PersonalizationStoriesViewer
import java.lang.reflect.Modifier
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v3 is public API (DEV-4960): stories on API v3, links to stories and popups v3 need no opt-in, and Java
 * sees them. The former marker is kept, deprecated, so the apps that opted in still compile.
 */
class V3PublicApiTest {

    @After
    fun tearDown() {
        PersonalizationStories.apiV3Domain = null
    }

    @Test
    fun `java sees handleLink with a context and a url, static and returning a boolean`() {
        val handleLink = PersonalizationStories::class.java.getMethod("handleLink", Context::class.java, String::class.java)
        assertTrue(Modifier.isStatic(handleLink.modifiers))
        assertFalse(handleLink.isSynthetic)
        assertEquals(Boolean::class.javaPrimitiveType, handleLink.returnType)
    }

    @Test
    fun `java sees the v3 members of the SDK, the stories widget and its viewer`() {
        fun public(type: Class<*>, name: String) =
            type.declaredMethods.any { it.name == name && Modifier.isPublic(it.modifiers) && !it.isSynthetic }

        assertTrue(public(SDK::class.java, "getPopups"))
        assertTrue(public(PersonalizationStories::class.java, "getApiV3Domain"))
        assertTrue(public(PersonalizationStories::class.java, "setPollsTransport"))
        assertTrue(public(PersonalizationStories.Companion::class.java, "setApiV3Domain"))
        assertTrue(public(PersonalizationStories::class.java, "enableApiV3"))
        assertTrue(public(PersonalizationStoriesViewer::class.java, "setShareUrlTransform"))
        assertEquals(PopupsV3::class.java, SDK::class.java.getMethod("getPopups").returnType)
    }

    @Test
    fun `the kit show is there for java, and the one with the v3 parameters too`() {
        val shows = PersonalizationStories::class.java.declaredMethods
            .filter { it.name == "show" && Modifier.isStatic(it.modifiers) && !it.isSynthetic }
        // @JvmOverloads: context and code, then one more parameter at a time up to soundOffLabel; the one whose
        // startStoryId is a string, with all of them; and the one with the parameters of API v3.
        assertEquals((2..18).toList() + 18 + 25, shows.map { it.parameterCount }.sorted())
    }

    @Test
    fun `api v3 is off until the app turns it on, with the default host or its own`() {
        assertNull(PersonalizationStories.apiV3Domain)
        PersonalizationStories.enableApiV3()
        assertEquals("app.rees46.ru", PersonalizationStories.apiV3Domain)
        assertEquals(PersonalizationStories.DEFAULT_API_V3_DOMAIN, PersonalizationStories.apiV3Domain)
        PersonalizationStories.enableApiV3("app.cluster.example")
        assertEquals("app.cluster.example", PersonalizationStories.apiV3Domain)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `the former marker is still there and requires nothing`() {
        val marker = InternalPersonalizationV3Api::class.java
        assertTrue(marker.isAnnotation)
        assertTrue(marker.isAnnotationPresent(Deprecated::class.java))
    }
}
