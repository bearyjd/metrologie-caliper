package io.github.bearyjd.metrologie.export

import io.github.bearyjd.metrologie.testing.fixtures.GoldenProjects
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/** The case scripts that tools/atelier tests against are exactly what the writer emits today. */
class AtelierCaseDataTest {
    private val block = hardwareModel(GoldenProjects.block())

    private fun data(name: String) = File(System.getProperty("atelier.case.data"), name).readText()

    @Test fun plainCase() = assertEquals(data("plain.py"), Scripts.phoneCaseBuild123d(block))

    @Test fun sketchedCase() = assertEquals(data("sketched.py"), Scripts.phoneCaseBuild123d(block, FIVE_WAYS))

    @Test fun coupon() = assertEquals(data("coupon.py"), Scripts.fitCouponBuild123d(block, listOf(-0.2, 0.1, 0.3)))
}
