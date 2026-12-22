package depaudit

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PermissionInventoryTest {
    private val id = "org.example.app"
    private val camera = "uses-permission: name='android.permission.CAMERA'"
    private val own = "permission: $id.OWN"
    private val dump = "package: $id\n$camera\n$own\n"

    private fun doc(vararg rows: String, flavour: String = "foss") = buildString {
        appendLine("text")
        appendLine("<!-- permissions:$flavour -->")
        appendLine("| aapt2 line | Why |")
        appendLine("|---|---|")
        rows.forEach { appendLine(it) }
        appendLine("<!-- /permissions:$flavour -->")
    }

    private val cameraRow = "| `$camera` | photos |"
    private val ownRow = "| `permission: \${applicationId}.OWN` | own receivers |"

    private fun problems(document: String, output: String = dump) = PermissionInventory.problems(document, "foss", id, output)

    @Test fun equalSetsPassInAnyOrder() {
        assertEquals(emptyList<String>(), problems(doc(cameraRow, ownRow)))
        assertEquals(emptyList<String>(), problems(doc(ownRow, cameraRow)))
    }

    @Test fun aPermissionOnlyInTheApkFails() {
        val found = problems(doc(cameraRow, ownRow), dump + "uses-permission: name='android.permission.INTERNET'\n")
        assertEquals(listOf("in the APK, not in the foss table: uses-permission: name='android.permission.INTERNET'"), found)
    }

    @Test fun aPermissionOnlyInTheDocumentFails() {
        val found = problems(doc(cameraRow, ownRow, "| `uses-permission: name='android.permission.INTERNET'` | none |"))
        assertEquals(listOf("in the foss table, not in the APK: uses-permission: name='android.permission.INTERNET'"), found)
    }

    @Test fun aChangedQualifierFails() {
        assertEquals(2, problems(doc(cameraRow, ownRow), "package: $id\n$camera maxSdkVersion='30'\n$own\n").size)
    }

    @Test fun aRepeatedRowFails() {
        assertEquals(1, problems(doc(cameraRow, cameraRow, ownRow)).size)
    }

    @Test fun aRowThatCannotBeReadFails() {
        assertTrue(problems(doc(cameraRow, ownRow, "| android.permission.INTERNET | no backticks |")).single().startsWith("unreadable row"))
        assertTrue(problems(doc(cameraRow, ownRow, "uses INTERNET too")).single().startsWith("unreadable row"))
    }

    @Test fun aMissingBlockOrDumpFails() {
        assertTrue(problems(doc(cameraRow, ownRow, flavour = "arcore")).first().startsWith("expected exactly one"))
        assertTrue(problems(doc(cameraRow, ownRow) + doc(cameraRow, ownRow)).first().startsWith("expected exactly one"))
        assertTrue(problems(doc(cameraRow, ownRow), "").single().startsWith("aapt2 output does not start"))
    }
}
