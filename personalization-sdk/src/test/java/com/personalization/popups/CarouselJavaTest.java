package com.personalization.popups;

import java.util.Collections;
import org.junit.Test;

import static org.junit.Assert.*;

/** The Kotlin internal type is visible to Java. Keep the v2.60.0 constructor and component order. */
public class CarouselJavaTest {
    @Test public void originalConstructorAndCopy() {
        PopupV3Specs.Carousel c = new PopupV3Specs.Carousel(
            Collections.emptyList(), 220, true, 4100L, false, true, "cover", 1, 2, 3, 4, 5,
            "center", 16, 600, 1.35, null, 6, 7, 10
        );
        assertTrue(c.component3());
        assertEquals(4100L, c.component4());
        assertEquals(c, c.copy(
            c.component1(), c.component2(), c.component3(), c.component4(), c.component5(),
            c.component6(), c.component7(), c.component8(), c.component9(), c.component10(),
            c.component11(), c.component12(), c.component13(), c.component14(), c.component15(),
            c.component16(), c.component17(), c.component18(), c.component19(), c.component20()
        ));
    }
}
