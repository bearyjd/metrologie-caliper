package io.github.bearyjd.metrologie.feature.export

import io.github.bearyjd.metrologie.core.model.FitProfile
import io.github.bearyjd.metrologie.session.ExportReadiness
import io.github.bearyjd.metrologie.session.ExportView
import io.github.bearyjd.metrologie.session.SessionViewState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.regex.Pattern

class FitFormTest {
    private val all = ExportGroup.entries.toSet()
    private val profile = FitForm(printer = "P", material = "M", fit = "0.2")

    private fun problems(form: FitForm, groups: Set<ExportGroup> = all) = readFit(form, groups).problems
    private fun said(form: FitForm, part: String, groups: Set<ExportGroup> = all) =
        assertTrue("$part not in ${problems(form, groups)}", problems(form, groups).any { part in it })

    private fun state(phoneCase: Boolean) =
        SessionViewState.EMPTY.copy(export = ExportView(ExportReadiness(true, emptyList(), false, "", phoneCase)))

    @Test fun anEmptyFormAsksForNothing() {
        assertEquals(FitChoice(null, null, emptyList()), readFit(FitForm(), all))
        assertEquals(FitChoice(null, null, emptyList()), readFit(FitForm(), emptySet()))
    }

    @Test fun whatIsTypedIsWhatIsAskedFor() {
        val choice = readFit(profile.copy(printer = " P ", wall = "2,0", lip = " 1 ", coupon = "-0.2 0; 0,2"), all)
        assertEquals(emptyList<String>(), choice.problems)
        assertEquals(FitProfile("P", "M", 0.2, 2.0, 1.0), choice.profile)
        assertEquals(listOf(-0.2, 0.0, 0.2), choice.couponMm)
    }

    @Test fun blankWallAndLipStayUnset() {
        assertEquals(FitProfile("P", "M", 0.2, null, null), readFit(profile, all).profile)
    }

    /**
     * Android's `\\d` is any Unicode decimal digit, which `toDouble` rejects with an exception. The desktop's is ASCII
     * only, so the pattern is also run here as Android reads it.
     */
    @Test fun digitsOfOtherScriptsAreNotNumbers() {
        val android = Pattern.compile(DECIMAL.pattern, Pattern.UNICODE_CHARACTER_CLASS)
        // Extended Arabic-Indic, Arabic-Indic and full-width digits, as their keyboards type them.
        for (typed in listOf("\u06F0.\u06F2", "\u0660,\u0662", "\uFF10.\uFF12", "\uFF10\uFF0E\uFF12", "0.\uFF12")) {
            assertFalse(typed, android.matcher(typed).matches())
            said(profile.copy(fit = typed), "case clearance: '$typed' is not a number")
            said(profile.copy(wall = typed), "wall: '$typed' is not a number")
            said(profile.copy(lip = typed), "lip: '$typed' is not a number")
            said(FitForm(coupon = "0.1 $typed"), "coupon clearance: '$typed' is not a number")
        }
    }

    @Test fun aCouponNeedsNoProfile() {
        val choice = readFit(FitForm(coupon = "0.1 0.3"), all)
        assertEquals(emptyList<String>(), choice.problems)
        assertNull(choice.profile)
        assertEquals(listOf(0.1, 0.3), choice.couponMm)
    }

    @Test fun aPartialProfileSaysWhatIsMissing() {
        said(FitForm(wall = "2"), "case clearance")
        said(FitForm(wall = "2"), "printer")
        said(FitForm(wall = "2"), "material")
        said(FitForm(printer = "P"), "case clearance")
        said(profile.copy(material = "  "), "material")
    }

    @Test fun whatIsNotANumberSaysSo() {
        for (text in listOf("thin", "NaN", "Infinity", "1e0", "2f", "0x1p1", "1.2.3")) {
            said(profile.copy(fit = text), "'$text' is not a number")
            said(profile.copy(wall = text), "'$text' is not a number")
            said(profile.copy(lip = text), "'$text' is not a number")
            said(FitForm(coupon = "0.1 $text"), "'$text' is not a number")
        }
    }

    @Test fun aValueTheWritersDoNotAcceptSaysWhy() {
        said(profile.copy(fit = "3"), "clearance must be between")
        said(profile.copy(wall = "0.5"), "wall must be between")
        said(profile.copy(lip = "0"), "lip must be between")
        said(profile.copy(printer = "x".repeat(81)), "printer must be")
        said(FitForm(coupon = "0.1"), "2 to 6 clearances")
        said(FitForm(coupon = "0.3 0.1"), "must increase")
        said(FitForm(coupon = "0.1 3"), "clearances must be between")
    }

    @Test fun aCommaIsADecimalPointNotAListSeparator() {
        said(FitForm(coupon = "0.1, 0.3"), "spaces or semicolons")
    }

    @Test fun aChoiceWithNoFileForItSaysSo() {
        said(FitForm(coupon = "0.1 0.3"), "Meshes", all - ExportGroup.MESHES)
        said(profile, "Scripts or Meshes", setOf(ExportGroup.READINGS))
        assertTrue(problems(profile, setOf(ExportGroup.SCRIPTS)).isEmpty())
    }

    @Test fun nothingWithProblemsIsAskedFor() {
        val choice = readFit(profile.copy(fit = "3", coupon = "0.1 0.3"), all)
        assertNull(choice.profile)
        assertNull(choice.couponMm)
    }

    @Test fun theRequestCarriesTheChoiceForAPhoneCaseOnly() {
        val selection = ExportSelection(fit = profile.copy(coupon = "0.1 0.3"))
        val request = toRequest(selection, phoneCase = true)
        assertEquals(FitProfile("P", "M", 0.2), request.fitProfile)
        assertEquals(listOf(0.1, 0.3), request.fitCouponMm)
        val other = toRequest(selection, phoneCase = false)
        assertNull(other.fitProfile)
        assertNull(other.fitCouponMm)
    }

    @Test fun anInvalidFormStopsAPhoneCaseExportOnly() {
        val bad = ExportSelection(fit = FitForm(coupon = "x"))
        assertFalse(canTrigger(state(phoneCase = true), bad))
        assertTrue(canTrigger(state(phoneCase = false), bad))
        assertTrue(canTrigger(state(phoneCase = true), ExportSelection(fit = profile)))
    }

    @Test fun piecesAreNamedByTheirHoles() {
        assertEquals(listOf(1 to "-0.2", 2 to "0", 3 to "0.25"), couponPieces(listOf(-0.2, 0.0, 0.25)))
    }
}
