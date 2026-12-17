package io.github.bearyjd.metrologie

import org.junit.Test
import kotlin.test.assertEquals

class PhoneWizardCloseTest {
    @Test fun openedFromHomeReturnsHome() = assertEquals(Dest.HOME, phoneWizardCloseDest(Dest.HOME))

    @Test fun openedFromLibraryStaysOnLibrary() {
        assertEquals(Dest.PROJECTS, phoneWizardCloseDest(Dest.PROJECTS))
        assertEquals(Dest.PROJECTS, phoneWizardCloseDest(null))
    }
}
