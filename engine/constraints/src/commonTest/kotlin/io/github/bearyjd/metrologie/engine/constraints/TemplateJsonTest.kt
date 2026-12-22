package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.FeatureKind
import io.github.bearyjd.metrologie.core.model.Sha256
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Every template the app can create a project from: all plate grids, all step counts and the fixed ones. */
internal fun everyShippedTemplate(): List<TemplateDef> {
    val ids = (1..6).flatMap { x -> (1..6).map { y -> "plate_rect_holes_${x}x$y" } } + (2..8).map { "stepped_shaft_$it" } +
        listOf("block", "cylinder", "cylinder_hollow", "cylinder_hollow_blind", "l_bracket", "slot_plate")
    return ids.map { Templates.byId(it)!! }.also { all -> assertTrue(all.map { it.id }.containsAll(Templates.all().map { it.id })) }
}

class TemplateJsonTest {
    private fun load(text: String): TemplateDef = when (val r = TemplateJson.read(text)) {
        is TemplateRead.Ok -> r.template
        is TemplateRead.Invalid -> throw AssertionError(r.errors.joinToString("\n"))
    }

    private fun errors(text: String): List<TemplateError> = assertIs<TemplateRead.Invalid>(TemplateJson.read(text)).errors.also { assertTrue(it.isNotEmpty()) }

    private val slot = TemplateJson.write(Templates.slotPlate())

    /** Replaces the only (or the [nth]) occurrence of [old] and returns the text with the 1-based line it was on. */
    private fun edit(old: String, new: String, nth: Int = 0, text: String = slot): Pair<String, Int> {
        var at = -1
        repeat(nth + 1) { at = text.indexOf(old, at + 1); assertTrue(at >= 0, "'$old' not in the text") }
        return text.replaceRange(at, at + old.length, new) to text.substring(0, at).count { it == '\n' } + 1
    }

    private fun assertRefused(edited: Pair<String, Int>, path: String, message: String) {
        val e = errors(edited.first)
        assertEquals(1, e.size, e.joinToString("\n"))
        assertEquals(edited.second, e[0].line, e[0].toString())
        assertEquals(path, e[0].path)
        assertTrue(message in e[0].message, e[0].toString())
        assertTrue(e[0].toString().startsWith("line ${edited.second}, column "), e[0].toString())
    }

    // ------------------------------------------------------------ round trip

    @Test fun everyShippedTemplateComesBackEqual() {
        for (t in everyShippedTemplate()) {
            val text = TemplateJson.write(t)
            val back = load(text)
            assertEquals(listOf(t.id, t.version, t.label), listOf(back.id, back.version, back.label))
            assertEquals(t.datums, back.datums, t.id)
            assertEquals(t.params, back.params, t.id)
            assertEquals(t.assumptions, back.assumptions, t.id)
            assertEquals(t.assumptions.map { it.substitutions.keys.toList() }, back.assumptions.map { it.substitutions.keys.toList() }, t.id)
            assertEquals(t.techniques, back.techniques, t.id)
            assertEquals(t.outputs, back.outputs, t.id)
            assertEquals(t.features, back.features, t.id)
            assertEquals(t.canonicalText(), back.canonicalText())
            assertEquals(t.hash, back.hash)
            assertEquals(text, TemplateJson.write(back))
        }
    }

    @Test fun everyShippedTemplateLinearisesIdentically() {
        for (t in everyShippedTemplate()) {
            val a0 = ConstraintModel.of(t)
            val b0 = ConstraintModel.of(load(TemplateJson.write(t)))
            val toggles: List<(ConstraintModel) -> ConstraintModel> = listOf<(ConstraintModel) -> ConstraintModel>({ it }) +
                t.assumptions.flatMap { a -> listOf(true, false).map { on -> { m: ConstraintModel -> m.withAssumption(a.id, on) } } }
            for (toggle in toggles) {
                val a = toggle(a0)
                val b = toggle(b0)
                assertEquals(a.parameters, b.parameters)
                assertEquals(a.eliminatedBy, b.eliminatedBy)
                val theta = DoubleArray(a.n) { a.priorMeans()[it] + 0.0137 * (it + 1) }
                for (e in t.techniques.map { it.expr } + t.outputs.map { it.expr }) {
                    val x = a.linearise(e, theta)
                    val y = b.linearise(e, theta)
                    assertEquals(x.value.toRawBits(), y.value.toRawBits())
                    assertContentEquals(x.gradient, y.gradient)
                }
            }
        }
    }

    /** Saved projects pin these. If this fails, projects made with the earlier definition no longer open. */
    @Test fun hashesOfShippedTemplatesHaveNotChanged() {
        val pinned = mapOf(
            "plate_rect_holes_2x2" to "db116c8dfc9957e40bf897f0b817636b29f0455ed903a08b61c47b36e88280c8",
            "block" to "4a7102b0f31548f476bc6b875bfc420dc748ab47df71356f89194421438ae9f9",
            "cylinder" to "1ab3c4867cf5800a9b93f836433405aaf26e15e57bae87ca697b601339a6997e",
            "cylinder_hollow" to "9d6bf4a307dccfcf173e655195033e9f22df9197a8c7c4654c7a24444c457804",
            "cylinder_hollow_blind" to "58b503f091e728824984f822ae60ce74ac4e1aeeb378bf5e364dd38f5aeb5c2b",
            "stepped_shaft_3" to "c525498b176d9acf802a25e64fef91ec44c23f59b60ea6e1bfe7a1d8bd250b67",
            "l_bracket" to "27bcbf58e6264a2bebd2d032f7ed2a361056d10fedb191b58961285d976b2c8d",
            "slot_plate" to "f47c9b940a0578716a6548b11138d05f861a62bb97a6e47ef5a558a96d0fe653",
        )
        assertEquals(pinned, Templates.all().associate { it.id to it.hash })
        assertEquals("05c5638323d3e0c1a600983ccebb6565268eb420f0b30bec93101f93dc384de2", Sha256.hex(everyShippedTemplate().joinToString("") { "${it.id} ${it.hash}\n" }))
    }

    @Test fun expressionTreesComeBackNodeForNode() {
        val a = p("a")
        val trees = listOf(
            a - (p("b") - p("c")), a - p("b") - p("c"), a / (p("b") * p("c")), -a, -(-a), -(a + p("b")), (-a) * p("b"), -(a * p("b")),
            c(-1.0), -c(1.0), -c(-1.0), -(-c(1.0)), c(-1.0) + a, a - c(-1.0), a * c(-2.5e-7), c(1.0e21) * a, c(0.0), c(-0.0), -c(0.0), sqrt(c(-0.0) - c(-4.0)), sqrt(-c(-2.0)), sqrt(a * a + p("b_1")),
        )
        for (t in trees) {
            val back = ExprReader(t.text()).read()
            assertEquals(t, back)
            assertEquals(t.text(), back.text())
        }
    }

    @Test fun handWrittenExpressionsUseTheUsualPrecedence() {
        fun v(s: String) = ExprReader(s).read().eval { mapOf("a" to 7.0, "b" to 2.0).getValue(it) }
        assertEquals(3.0, v("a-b*2"))
        assertEquals(3.0, v("a - b - 2"))
        assertEquals(1.75, v("a/b/2"))
        assertEquals(-14.0, v("-a*b"))
        assertEquals(5.0, v("  sqrt( (a + b) ) + b "))
        for (bad in listOf("", "a +", "(a", "a)", "a b", "2a", "sin(a)", "a ** b", "1.", "1e", ".5", "a,b", "sqrt a", "1e999", "a\n", "é", "(".repeat(900) + "a", "a+".repeat(600) + "a"))
            assertFailsWith<ExprSyntaxException>(bad) { ExprReader(bad).read() }
    }

    @Test fun awkwardTextSurvives() {
        val t = template("odd", 3, "Quote \" slash \\ / \u00e9 \uD83D\uDD29") {
            param("a", -1.5e-9, 1.0e10, "g"); feature("f[0,1]", FeatureKind.OTHER, "x")
            technique(TechniqueDef("t", "t", TechniqueKind.STEP, ContactMode.STEP, "f[0,1]", -c(-1.0) + p("a"), "one", "two", "do", range = p("a"), minOpening = c(-1.0) * p("a")))
        }
        val back = load(TemplateJson.write(t))
        assertEquals(t.label, back.label)
        assertEquals(t.techniques, back.techniques)
        assertEquals(t.hash, back.hash)
        assertEquals("\u00e9/", load(edit("\"Plate with a through slot\"", "\"\\u00e9\\/\"").first).label)
    }

    @Test fun numbersThatAreNotFiniteAreNotWritten() {
        fun t(prior: Double, e: Expr) = template("t", 1, "t") { param("a", prior, 1.0, "g"); output("o", "o", e) }
        assertFailsWith<IllegalArgumentException> { TemplateJson.write(t(Double.NaN, p("a"))) }
        assertFailsWith<IllegalArgumentException> { TemplateJson.write(t(1.0, c(Double.POSITIVE_INFINITY))) }
    }

    // ------------------------------------------------------------ errors name the line

    @Test fun brokenJsonNamesTheLine() {
        assertRefused(edit("\"version\": 1,", "\"version\": 1;"), "", "',' or '}' was expected")
        assertRefused(edit("\"version\": 1,", "\"version\": ,"), "", "a value was expected")
        assertRefused(edit("\"version\": 1,", "\"version\": 01,"), "", "must not start with 0")
        assertRefused(edit("\"version\": 1,", "\"version\": 1, \"version\": 2,"), "", "\"version\" is repeated")
        assertRefused(edit("\"slot width\",", "\"slot width,"), "", "not closed")
        assertRefused(edit("\"slot width\",", "\"slot \\x width\","), "", "unknown escape")
        val lines = slot.trimEnd().count { it == '\n' } + 1
        assertEquals(lines, errors(slot.trimEnd().dropLast(1))[0].line, "a file cut short is reported where it ends")
        assertRefused((slot + "x") to lines + 1, "", "after the end")
        assertEquals(1, errors("")[0].line)
        assertTrue("nested" in errors("[".repeat(100_000))[0].message)
        // The line does not depend on the line ends.
        for (end in listOf("\r\n", "\r")) {
            val (text, line) = edit("\"version\": 1,", "\"version\": 1;")
            assertEquals(line, errors(text.replace("\n", end))[0].line)
        }
    }

    @Test fun wrongFieldsNameTheLine() {
        assertRefused(edit("\"version\": 1", "\"version\": 1.0"), "version", "whole number")
        assertRefused(edit("\"version\": 1", "\"version\": \"1\""), "version", "a whole number was expected, found a text")
        assertRefused(edit("\"schemaVersion\": 1", "\"schemaVersion\": 2"), "schemaVersion", "schemaVersion 1 only")
        assertRefused(edit("metrologie-template", "metrologie-project"), "format", "not a template file")
        assertRefused(edit("\"priorSigmaMm\": 2.0", "\"priorSigmaMm\": 0"), "parameters[0].priorSigmaMm", "greater than 0")
        assertRefused(edit("\"priorMm\": 60.0", "\"priorMm\": 1e999"), "parameters[0].priorMm", "too large")
        assertRefused(edit("\"priorMm\": 60.0", "\"priorMm\": null"), "parameters[0].priorMm", "found null")
        assertRefused(edit("\"priorMm\": 60.0", "\"priorMm\": 60.0, \"bounds\": 3"), "parameters[0]", "unknown field \"bounds\"")
        assertRefused(edit("\"group\": \"stock\"", "\"group\": \"st ock\""), "parameters[0].group", "letters, digits")
        assertRefused(edit("\"label\": \"slot width\"", "\"label\": \" \""), "parameters[3].label", "must not be empty")
        assertRefused(edit("\"label\": \"slot width\"", "\"label\": \"a\\nb\""), "parameters[3].label", "line breaks")
        assertRefused(edit("\"label\": \"slot width\"", "\"label\": \"\\ud83d\""), "parameters[3].label", "half of a character")
        assertRefused(edit("\"jaw\": \"OUTSIDE\"", "\"jaw\": \"UNSPECIFIED\""), "techniques[0].jaw", "is not one of OUTSIDE, INSIDE, DEPTH, STEP")
        assertRefused(edit("\"one slot wall\"", "\"one|slot wall\""), "techniques[7].contactA", "'|'")
        assertRefused(edit("\"riskWeight\": 0.25", "\"riskWeight\": -1"), "techniques[6].riskWeight", "negative")
        assertRefused(edit("\"expr\": \"L\"", "\"expr\": \"L +* 2\""), "techniques[0].expr", "at character 4")
        // A missing field is reported on the line where its object starts.
        val (text, line) = edit("      \"priorMm\": 60.0,\n", "")
        val e = errors(text).single()
        assertEquals(line - 3, e.line)
        assertEquals("field \"priorMm\" is missing", e.message)
    }

    @Test fun wrongReferencesNameTheLine() {
        assertRefused(edit("\"name\": \"W\"", "\"name\": \"L\""), "parameters[1].name", "'L' is already defined on line")
        assertRefused(edit("\"expr\": \"L\"", "\"expr\": \"Q\""), "techniques[0].expr", "parameter 'Q' is not defined")
        assertRefused(edit("\"range\": \"L\"", "\"range\": \"Q\""), "techniques[0].range", "parameter 'Q' is not defined")
        assertRefused(edit("\"feature\": \"slot\"", "\"feature\": \"slit\""), "techniques[6].feature", "feature 'slit' is not defined")
        assertRefused(edit("\"parameter\": \"ey\"", "\"parameter\": \"ez\""), "assumptions[0].ties[0].parameter", "parameter 'ez' is not defined")
        assertRefused(edit("        \"lig_side_far\"", "        \"lig_side_fur\""), "assumptions[0].testTechniques[0]", "technique 'lig_side_fur' is not defined")
        assertRefused(edit("\"expr\": \"((W - sw) / 2.0)\"", "\"expr\": \"W - ey\""), "assumptions[0].ties[0].expr", "'ey' depends on itself")
        assertRefused(edit("\"group\": \"stock\"", "\"group\": \"stock\", \"activeWith\": \"nothing\""), "parameters[0].activeWith", "assumption 'nothing' is not defined")
    }

    @Test fun repeatedTiesNameTheLineAlsoBesideOtherMistakes() {
        val tie = "{\"parameter\": \"ey\", \"expr\": \"1.0\"}"
        fun ties(vararg entries: String) = edit("\"ties\": [", "\"ties\": [" + entries.joinToString("") { "$it, " })
        assertRefused(ties(tie).let { (text, line) -> text to line + 2 }, "assumptions[0].ties[1].parameter", "'ey' is already defined on line")
        for (wrong in listOf("5", "null", "[]", "\"ey\"")) {
            assertRefused(ties(wrong, tie, tie), "assumptions[0].ties[0]", "an object was expected")
            assertRefused(ties(tie, wrong, tie), "assumptions[0].ties[1]", "an object was expected")
        }
    }

    @Test fun parametersOfAnAssumptionCannotBeUsedWithoutIt() {
        val plate = TemplateJson.write(Templates.plateWithHoles(2, 2))
        assertRefused(edit("\"expr\": \"d_0_0\"", "\"expr\": \"d\"", text = plate), "techniques[6].expr", "only while assumption 'equal_diameter' is on")
        assertRefused(edit("\"expr\": \"d\"", "\"expr\": \"sx\"", text = plate), "assumptions[0].ties[0].expr", "only while assumption 'regular_grid' is on")
    }

    @Test fun modelsWithoutAFiniteValueAreRefused() {
        assertRefused(edit("\"expr\": \"L\"", "\"expr\": \"L / (W - 40)\""), "techniques[0].expr", "no finite value")
        assertRefused(edit("\"expr\": \"L\"", "\"expr\": \"sqrt(L - 60)\""), "techniques[0].expr", "no finite value")
    }

    /** Ties that multiply through each other must be refused by counting, not by expanding them. */
    @Test fun tiesThatGrowWithoutLimitAreRefused() {
        fun chain(length: Int, refs: Int) = TemplateJson.write(template("t", 1, "t") {
            for (k in 0..length) param("x$k", 1.0, 1.0, "g")
            technique(TechniqueDef("t", "t", TechniqueKind.OVERALL, ContactMode.OUTSIDE, "stock", p("x0"), "a", "b", "do"))
            assumption("tie", AssumptionKind.USER_NOMINAL, "tie", "hint", ties = (0 until length).associate { k -> "x$k" to (1..refs).map { p("x${k + 1}") }.reduce(Expr::plus) })
        })
        load(chain(12, 1))
        assertTrue("ties follow one another" in errors(chain(13, 1)).single().message)
        assertTrue("terms, minus signs and roots once the ties" in errors(chain(12, 50)).single().message)
        assertTrue("ties follow one another" in errors(chain(450, 1)).single().message)
    }

    /** Signs and roots add no term but make the tree deeper; without a limit on them, walking it overflowed the stack. */
    @Test fun tiesThatGrowDeepAreRefused() {
        fun chain(prefix: String, suffix: String = "") = (0 until 12).fold(TemplateJson.write(template("t", 1, "t") {
            for (k in 0..12) param("x$k", 1.0, 1.0, "g")
            technique(TechniqueDef("t", "t", TechniqueKind.OVERALL, ContactMode.OUTSIDE, "stock", p("x0"), "a", "b", "do"))
            assumption("tie", AssumptionKind.USER_NOMINAL, "tie", "hint", ties = (0 until 12).associate { k -> "x$k" to c(1000.0 + k) })
        })) { text, k -> edit("\"expr\": \"${1000.0 + k}\"", "\"expr\": \"$prefix x${k + 1}$suffix\"", text = text).first }
        load(chain("-".repeat(16)))
        for (deep in listOf(chain("-".repeat(17)), chain("-".repeat(990)), chain("sqrt(".repeat(160), ")".repeat(160)))) {
            val e = errors(deep).single()
            assertTrue("terms, minus signs and roots once the ties" in e.message, e.toString())
            assertTrue(Regex("assumptions\\[0]\\.ties\\[[0-9]+]\\.expr").matches(e.path), e.toString())
        }
        assertRefused(edit("\"expr\": \"L\"", "\"expr\": \"${"-".repeat(990)}L\""), "techniques[0].expr", "minus signs")
    }

    @Test fun aTemplateNeedsAFreeParameter() {
        val t = template("t", 1, "t") { param("a", 1.0, 1.0, "g"); assumption("fixed", AssumptionKind.USER_NOMINAL, "l", "h", ties = mapOf("a" to c(2.0))) }
        assertTrue("at least one parameter" in errors(TemplateJson.write(t)).single().message)
        assertTrue("at least one parameter" in errors(TemplateJson.write(template("t", 1, "t") { })).single().message)
    }

    @Test fun severalMistakesAreReportedInFileOrder() {
        var text = edit("\"expr\": \"L\"", "\"expr\": \"L +\"").first
        text = edit("\"priorSigmaMm\": 2.0", "\"priorSigmaMm\": -2.0", text = text).first
        assertEquals(listOf("parameters[0].priorSigmaMm", "techniques[0].expr"), errors(text).map { it.path })
    }

    /** Nothing that can be typed or damaged may throw. */
    @Test fun damagedFilesNeverThrow() {
        val random = kotlin.random.Random(20261222)
        repeat(3000) {
            val at = random.nextInt(slot.length)
            val cut = random.nextInt(0, 12)
            val put = listOf("", "\"", "{", "}", "[", "]", ",", "null", "-", "1e999", "sqrt", "\\", "\u0000", "L", "ey", "0").random(random)
            when (val r = TemplateJson.read(slot.replaceRange(at, minOf(slot.length, at + cut), put))) {
                is TemplateRead.Ok -> r.template.techniques.forEach { t -> ConstraintModel.of(r.template).techniqueExpr(t.id) }
                is TemplateRead.Invalid -> assertTrue(r.errors.isNotEmpty() && r.errors.all { it.line in 1..slot.length && it.column >= 1 })
            }
        }
    }

    /** As above, with whole values and entries replaced, repeated or removed, so that the text mostly stays valid JSON. */
    @Test fun rearrangedFilesNeverThrow() {
        val random = kotlin.random.Random(20261223)
        for (text in listOf(slot, TemplateJson.write(Templates.plateWithHoles(2, 2)))) {
            // Start and end of every text (field names too), list and object.
            val spans = ArrayList<IntRange>()
            val open = ArrayList<Int>()
            var i = 0
            while (i < text.length) {
                when (text[i]) {
                    '"' -> { val from = i++; while (text[i] != '"') i += if (text[i] == '\\') 2 else 1; spans += from..i }
                    '{', '[' -> open += i
                    '}', ']' -> spans += open.removeAt(open.lastIndex)..i
                }
                i++
            }
            // Without the long ones: replacing most of the file tests little.
            val small = spans.filter { it.last - it.first < 400 }
            repeat(3000) {
                val at = small.random(random)
                val old = text.substring(at)
                val other = text.substring(small.random(random))
                val put = listOf(other, "5", "null", "[]", "{}", "true", "$old, $old", "$old, 5, $old", "5, $old, $old", "$other, $old").random(random)
                when (val r = TemplateJson.read(text.replaceRange(at, put))) {
                    is TemplateRead.Ok -> r.template.techniques.forEach { t -> ConstraintModel.of(r.template).techniqueExpr(t.id) }
                    is TemplateRead.Invalid -> assertTrue(r.errors.isNotEmpty() && r.errors.all { it.line >= 1 && it.column >= 1 })
                }
            }
        }
    }
}
