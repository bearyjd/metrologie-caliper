package io.github.bearyjd.metrologie.session

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class RenameDeleteTest {
    @Test fun renameOpenProjectChangesTitleOnly() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate(name = "Old")
        rig.ok(UserEvent.RenameProject(id, "  New   name "))
        assertEquals("New name", rig.state.projects.single { it.id == id }.title)
    }

    @Test fun renameClosedProjectPersists() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate(name = "Old")
        rig.ok(UserEvent.CloseProject)
        rig.ok(UserEvent.RenameProject(id, "Closed one"))
        rig.ok(UserEvent.RefreshProjects)
        assertEquals("Closed one", rig.state.projects.single().title)
        rig.ok(UserEvent.OpenProject(id))
    }

    @Test fun blankNameAndBadIdAreRejected() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate()
        assertFalse(rig.send(UserEvent.RenameProject(id, "   ")).ok)
        assertFalse(rig.send(UserEvent.RenameProject("../x", "a")).ok)
        assertFalse(rig.send(UserEvent.DeleteProject("../x")).ok)
        assertFalse(rig.send(UserEvent.DeleteProject(".import-tmp")).ok)
        assertFalse(rig.send(UserEvent.DeleteProject(".")).ok)
    }

    @Test fun deleteRemovesTheProjectAndClosesIfOpen() = runTest {
        val rig = Rig(this)
        val id = rig.createPlate()
        rig.ok(UserEvent.DeleteProject(id))
        assertTrue(rig.state.projects.isEmpty())
        assertTrue(rig.state.project == null)
        assertTrue(rig.fs.list(rig.root).isEmpty())
    }
}
