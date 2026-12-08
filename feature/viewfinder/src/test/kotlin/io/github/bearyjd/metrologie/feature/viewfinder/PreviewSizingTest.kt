package io.github.bearyjd.metrologie.feature.viewfinder

import org.junit.Test
import kotlin.test.assertEquals

class PreviewSizingTest {
    @Test fun portraitKeepsThreeByFour() = assertEquals(400f, PreviewSizing.heightDp(300f, 1000f))
    @Test fun wideIsCappedToViewport() = assertEquals(850f, PreviewSizing.heightDp(1000f, 1000f))
    @Test fun degenerateIsZero() { assertEquals(0f, PreviewSizing.heightDp(0f, 500f)); assertEquals(0f, PreviewSizing.heightDp(300f, 0f)) }
}
