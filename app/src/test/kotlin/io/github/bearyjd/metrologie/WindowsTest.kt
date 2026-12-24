package io.github.bearyjd.metrologie

import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Test

/** Every dialog, sheet and menu is opened through `:ui:design`, which hands its keys to the keyboard-type caliper first. Reads the sources only. */
class WindowsTest {
    @Test fun noScreenOpensAWindowOfItsOwn() {
        val root = File("..").canonicalFile
        val own = "ui/design/src/main/kotlin/io/github/bearyjd/metrologie/ui/design/Windows.kt"
        val sources = listOf("app", "feature", "ui").flatMap { d -> File(root, d).walkTopDown().filter { it.extension == "kt" && "/src/main/" in it.path || it.extension == "kt" && "/src/arcore/" in it.path || it.extension == "kt" && "/src/foss/" in it.path } }
        assertTrue(sources.any { it.name == "PhoneWizard.kt" } && File(root, own).isFile, "sources not found")
        val raw = Regex("""androidx\.compose\.(material3|ui\.window)\.(\*|\w*AlertDialog|Dialog|\w*DropdownMenu|\w*BottomSheet|\w*PickerDialog|Popup)\b(?!Item)|[^.\w](Popup|ModalBottomSheet|BasicAlertDialog|ExposedDropdownMenuBox|DatePickerDialog)\(|android\.app\.\w*Dialog""")
        val found = sources.filter { it.relativeTo(root).path != own }.flatMap { f -> f.readLines().withIndex().filter { raw.containsMatchIn(it.value) }.map { "${f.relativeTo(root)}:${it.index + 1}" } }
        assertEquals(emptyList(), found)
    }
}
