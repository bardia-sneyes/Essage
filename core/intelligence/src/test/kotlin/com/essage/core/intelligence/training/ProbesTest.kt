package com.essage.core.intelligence.training

import com.essage.core.intelligence.PurposeModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The model in the app gets every text in `training/probes.tsv` right, so a worse one can't be shipped by hand. */
class ProbesTest {
    @Test
    fun theShippedModelPassesEveryProbe() {
        val model = PurposeModel.bundled
        assertNotNull(model)
        val probes = Probe.read(File("training/probes.tsv"))
        assertTrue(probes.count { !it.hide } >= 30 && probes.count { it.hide } >= 10)
        val wrong = probes.filter { !it.passes(model!!) }
        assertEquals(wrong.joinToString("\n") { (if (it.hide) "should hide: " else "should keep: ") + it.text }, 0, wrong.size)
    }
}
