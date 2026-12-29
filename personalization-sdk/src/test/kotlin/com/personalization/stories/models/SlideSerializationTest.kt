package com.personalization.stories.models

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.ObjectInputStream
import java.io.ObjectOutputStream
import java.io.ObjectStreamClass
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class SlideSerializationTest {
    @Test fun `v2_60_0 saved slide restores with contain and no migration`() {
        // ObjectOutputStream.writeObject(new Slide(new JSONObject().put("id", "old")))
        // written with the release AAR built from v2.60.0 (69999f9c), not this SDK.
        val stream = requireNotNull(javaClass.getResourceAsStream("/fixtures/slide-v2.60.0.ser"))
        val slide = ObjectInputStream(stream).use { it.readObject() as Slide }
        assertEquals(-4946404514854407198L, ObjectStreamClass.lookup(Slide::class.java).serialVersionUID)
        assertEquals("old", slide.id)
        assertEquals(5000L, slide.duration)
        assertFalse(slide.coverBackground)
        assertTrue(slide.getElements().isEmpty())
    }

    @Test fun `current streams preserve cover`() {
        val slide = Slide(JSONObject().put("background_fit", "cover"))
        val bytes = ByteArrayOutputStream()
        ObjectOutputStream(bytes).use { it.writeObject(slide) }
        val copy = ObjectInputStream(ByteArrayInputStream(bytes.toByteArray())).use { it.readObject() as Slide }
        assertTrue(copy.coverBackground)
    }
}
