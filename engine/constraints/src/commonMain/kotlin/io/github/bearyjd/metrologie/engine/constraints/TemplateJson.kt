package io.github.bearyjd.metrologie.engine.constraints

import io.github.bearyjd.metrologie.core.model.AssumptionKind
import io.github.bearyjd.metrologie.core.model.ContactMode
import io.github.bearyjd.metrologie.core.model.FeatureKind

/** One problem in a template file. [line] and [column] are 1-based; [path] names the field, e.g. `techniques[3].expr`. */
public data class TemplateError(val line: Int, val column: Int, val path: String, val message: String) {
    override fun toString(): String = "line $line, column $column: " + (if (path.isEmpty()) "" else "$path: ") + message
}

/** Result of [TemplateJson.read]. */
public sealed interface TemplateRead {
    /** The file is a valid template. */
    public class Ok(public val template: TemplateDef) : TemplateRead

    /** The file was refused; [errors] is not empty and is in the order of the file. */
    public class Invalid(public val errors: List<TemplateError>) : TemplateRead
}

/**
 * The JSON form of a [TemplateDef] (`schemas/template.schema.json`, ADR-0021).
 *
 * [write] then [read] gives back an equal definition with the same [TemplateDef.hash]. That hash stays the SHA-256 of
 * [TemplateDef.canonicalText], as in every project saved so far; it is not the hash of the JSON file, which also holds
 * the wording shown to the user.
 *
 * [read] takes text from outside the app and reports what is wrong instead of throwing. In what it accepts, every model
 * resolves for any choice of assumptions, and has a finite value and gradient at the prior sizes with the default
 * assumptions and with none. It does not check whether the measurement models are right for a real part.
 */
public object TemplateJson {
    public const val FORMAT: String = "metrologie-template"
    public const val SCHEMA_VERSION: Int = 1

    internal const val MAX_ID = 64
    internal const val MAX_TEXT = 1000
    private const val MAX_FILE = 2_000_000
    private const val MAX_PARAMETERS = 500
    private const val MAX_ITEMS = 2000
    /**
     * Terms, minus signs and roots of an expression once every tie is put in. It bounds the size and so the depth of the
     * tree, which is walked recursively. The largest built-in template needs fewer than 20.
     */
    private const val MAX_TERMS = 200
    /** [ConstraintModel.resolve] applies ties this many times at most. */
    private const val MAX_TIE_CHAIN = 12
    private const val MAX_ERRORS = 50
    private const val TOO_LARGE = "more than $MAX_TERMS terms, minus signs and roots once the ties are put in"

    /** A feature that techniques may name without the template declaring it: the part itself (`l_bracket` does this, and declaring it there would change its hash). */
    internal const val WHOLE_PART = "stock"

    internal val ID = Regex("[A-Za-z][A-Za-z0-9_]{0,${MAX_ID - 1}}")
    internal val FEATURE_ID = Regex("[A-Za-z][A-Za-z0-9_]{0,${MAX_ID - 1}}(\\[[0-9]{1,4}(,[0-9]{1,4})*\\])?")
    /** Words with a meaning in expressions or in the canonical text. */
    internal val RESERVED = setOf("null", "sqrt")
    internal val JAWS = listOf(ContactMode.OUTSIDE, ContactMode.INSIDE, ContactMode.DEPTH, ContactMode.STEP)

    /** Field names of each object: required, then optional. The schema test compares them with the published schema. */
    internal val FIELDS: Map<String, Pair<List<String>, List<String>>> = mapOf(
        "template" to (listOf("format", "schemaVersion", "id", "version", "label", "datums", "parameters", "assumptions", "techniques", "outputs", "features") to emptyList()),
        "parameter" to (listOf("name", "label", "priorMm", "priorSigmaMm", "group") to listOf("activeWith")),
        "assumption" to (listOf("id", "kind", "label", "defaultOn", "ties", "testTechniques", "relaxHint") to emptyList()),
        "tie" to (listOf("parameter", "expr") to emptyList()),
        "technique" to (listOf("id", "label", "kind", "jaw", "feature", "expr", "contactA", "contactB", "action", "riskWeight") to listOf("cue", "caution", "range", "minOpening")),
        "output" to (listOf("name", "label", "expr", "key") to emptyList()),
        "feature" to (listOf("id", "kind", "label") to emptyList()),
    )

    /** The file text of [t]: always the same bytes for the same definition. Throws if a number in it is not finite. */
    public fun write(t: TemplateDef): String {
        fun fields(vararg f: Pair<String, Any?>): Map<String, Any> {
            val m = LinkedHashMap<String, Any>()
            for ((k, v) in f) if (v != null) m[k] = v
            return m
        }
        fun text(e: Expr): String = e.text().also { require("NaN" !in it && "Infinity" !in it) { "a template cannot hold the expression $it" } }
        return writeJson(fields(
            "format" to FORMAT, "schemaVersion" to SCHEMA_VERSION, "id" to t.id, "version" to t.version, "label" to t.label, "datums" to t.datums,
            "parameters" to t.params.map {
                fields("name" to it.name, "label" to it.label, "priorMm" to it.prior, "priorSigmaMm" to it.priorSigma, "group" to it.group, "activeWith" to it.activeWith)
            },
            "assumptions" to t.assumptions.map { a ->
                fields("id" to a.id, "kind" to a.kind.name, "label" to a.label, "defaultOn" to a.defaultOn,
                    // A list, not an object: the order of the ties is part of the hash, and the order of object fields means nothing in JSON.
                    "ties" to a.substitutions.map { (k, e) -> fields("parameter" to k, "expr" to text(e)) },
                    "testTechniques" to a.testTechniques, "relaxHint" to a.relaxHint)
            },
            "techniques" to t.techniques.map {
                fields("id" to it.id, "label" to it.label, "kind" to it.kind.name, "jaw" to it.jaw.name, "feature" to it.feature, "expr" to text(it.expr),
                    "contactA" to it.contactA, "contactB" to it.contactB, "action" to it.action, "cue" to it.cue, "caution" to it.caution,
                    "riskWeight" to it.riskWeight, "range" to it.range?.let(::text), "minOpening" to it.minOpening?.let(::text))
            },
            "outputs" to t.outputs.map { fields("name" to it.name, "label" to it.label, "expr" to text(it.expr), "key" to it.key) },
            "features" to t.features.map { fields("id" to it.id, "kind" to it.kind.name, "label" to it.label) },
        )).append('\n').toString()
    }

    /** Reads and checks a template file. */
    public fun read(text: String): TemplateRead {
        if (text.length > MAX_FILE) return TemplateRead.Invalid(listOf(TemplateError(1, 1, "", "file is larger than $MAX_FILE characters")))
        val root = try { JsonReader(text).read() } catch (e: JsonSyntaxException) {
            return TemplateRead.Invalid(listOf(TemplateError(e.line, e.column, "", e.message.orEmpty())))
        }
        return Check(root).run()
    }

    /** Three passes; a later one runs only when the earlier ones found nothing, so one mistake is not reported again as its consequences. */
    private class Check(private val root: JsonNode) {
        private val errors = ArrayList<TemplateError>()
        private val where = HashMap<String, JsonNode>()

        fun run(): TemplateRead {
            val t = shape()
            if (t != null && errors.isEmpty()) references(t)
            if (t == null || errors.isNotEmpty()) return invalid()
            val def = TemplateDef(t.id, t.version, t.label, t.datums, t.params, t.assumptions, t.techniques, t.outputs, t.features)
            numbers(def)
            return if (errors.isEmpty()) TemplateRead.Ok(def) else invalid()
        }

        private fun invalid() = TemplateRead.Invalid(errors.sortedWith(compareBy({ it.line }, { it.column })).take(MAX_ERRORS))

        private fun error(node: JsonNode, path: String, message: String) { errors += TemplateError(node.line, node.column, path, message) }
        private fun error(path: String, message: String) = error(where.getValue(path), path, message)

        // ------------------------------------------------------------ pass 1: fields, types, names, expression syntax

        private class Parts(
            val id: String, val version: Int, val label: String, val datums: List<String>, val params: List<ParamDef>, val assumptions: List<AssumptionDef>,
            val techniques: List<TechniqueDef>, val outputs: List<OutputDef>, val features: List<FeatureDef>,
        )

        private inner class Fields(private val node: JsonNode.Obj, private val at: String) {
            fun path(name: String) = if (at.isEmpty()) name else "$at.$name"

            fun has(name: String) = name in node.members

            /** The value of a field, or null if it is not there (a missing required field is already reported). */
            private fun value(name: String): JsonNode? = node.members[name]?.value?.also { where[path(name)] = it }

            private inline fun <reified T : JsonNode> typed(name: String, expected: String): T? {
                val v = value(name) ?: return null
                if (v !is T) error(v, path(name), "$expected was expected, found ${v.typeName}")
                return v as? T
            }

            fun raw(name: String): String? = typed<JsonNode.Str>(name, "a text")?.value

            fun text(name: String): String = raw(name)?.also { checkText(it, path(name)) }.orEmpty()

            fun textOrNull(name: String): String? = if (has(name)) text(name) else null

            fun contact(name: String): String = text(name).also { if ('|' in it) error(path(name), "must not contain '|'") }

            fun id(name: String, pattern: Regex = ID): String = raw(name)?.also { checkId(it, path(name), pattern) }.orEmpty()

            fun bool(name: String): Boolean = typed<JsonNode.Bool>(name, "true or false")?.value ?: false

            fun number(name: String): Double {
                val v = typed<JsonNode.Num>(name, "a number")?.text?.toDouble() ?: return 1.0
                if (!v.isFinite()) error(path(name), "number is too large")
                return v
            }

            fun positiveInt(name: String): Int {
                val v = typed<JsonNode.Num>(name, "a whole number") ?: return 1
                val n = v.text.toIntOrNull()
                if (n == null || n < 1) error(path(name), "a whole number of at least 1 was expected, found ${v.text}")
                return n ?: 1
            }

            fun <E : Enum<E>> choice(name: String, values: List<E>): E {
                val v = raw(name) ?: return values.first()
                return values.firstOrNull { it.name == v } ?: values.first().also { error(path(name), "'${v.take(MAX_ID)}' is not one of ${values.joinToString { e -> e.name }}") }
            }

            fun expr(name: String): Expr {
                val v = raw(name) ?: return c(0.0)
                return try { ExprReader(v).read() } catch (e: ExprSyntaxException) {
                    error(path(name), "at character ${e.at + 1} of the expression: ${e.message}")
                    c(0.0)
                }
            }

            fun exprOrNull(name: String): Expr? = if (has(name)) expr(name) else null

            fun <T> list(name: String, max: Int = MAX_ITEMS, item: (JsonNode, String) -> T?): List<T> {
                val v = typed<JsonNode.Arr>(name, "a list") ?: return emptyList()
                if (v.items.size > max) { error(path(name), "more than $max entries"); return emptyList() }
                return v.items.mapIndexedNotNull { k, n -> "${path(name)}[$k]".let { p -> where[p] = n; item(n, p) } }
            }

            fun <T : Any> objects(name: String, kind: String, max: Int = MAX_ITEMS, item: Fields.() -> T): List<T> =
                list(name, max) { n, p -> fields(n, p, kind)?.item() }
        }

        private fun checkText(s: String, path: String) {
            when {
                s.isBlank() -> error(path, "must not be empty")
                s.length > MAX_TEXT -> error(path, "longer than $MAX_TEXT characters")
                s.any { it.isISOControl() } -> error(path, "must not contain line breaks or control characters")
                s.indices.any { k -> s[k].isHighSurrogate() && s.getOrNull(k + 1)?.isLowSurrogate() != true || s[k].isLowSurrogate() && s.getOrNull(k - 1)?.isHighSurrogate() != true } ->
                    error(path, "contains half of a character pair")
            }
        }

        private fun checkId(s: String, path: String, pattern: Regex) {
            if (!pattern.matches(s)) error(path, "a name of letters, digits and _ that starts with a letter was expected" + if (pattern == FEATURE_ID) ", with an optional index such as [0,1]" else "")
            else if (s in RESERVED) error(path, "'$s' is a reserved word")
        }

        private fun ids(node: JsonNode, path: String): String? {
            if (node !is JsonNode.Str) { error(node, path, "a text was expected, found ${node.typeName}"); return null }
            return node.value.also { checkId(it, path, ID) }
        }

        private fun fields(node: JsonNode, path: String, kind: String): Fields? {
            if (node !is JsonNode.Obj) { error(node, path, "an object was expected, found ${node.typeName}"); return null }
            val (required, optional) = FIELDS.getValue(kind)
            for (name in required) if (name !in node.members) error(node, path, "field \"$name\" is missing")
            for ((name, m) in node.members) if (name !in required && name !in optional) errors += TemplateError(m.line, m.column, path, "unknown field \"${name.take(MAX_ID)}\"")
            return Fields(node, path)
        }

        private fun <T> unique(what: String, items: List<T>, path: (Int) -> String, name: (T) -> String) {
            val seen = HashMap<String, Int>()
            items.forEachIndexed { k, it ->
                if (name(it).isEmpty()) return@forEachIndexed // missing, already reported
                val first = seen.getOrPut(name(it)) { k }
                if (first != k) error(path(k), "$what '${name(it)}' is already defined on line ${where.getValue(path(first)).line}")
            }
        }

        private fun shape(): Parts? {
            // What the file is comes first: for another format or a later version, a list of unknown fields would mislead.
            val o = root as? JsonNode.Obj ?: run { error(root, "", "an object was expected, found ${root.typeName}"); return null }
            val format = o.members["format"]?.value
            if (format != null && (format as? JsonNode.Str)?.value != FORMAT) { error(format, "format", "\"$FORMAT\" was expected: this is not a template file"); return null }
            val version = o.members["schemaVersion"]?.value
            if (version != null && (version as? JsonNode.Num)?.text != SCHEMA_VERSION.toString()) { error(version, "schemaVersion", "this version of the app reads schemaVersion $SCHEMA_VERSION only"); return null }

            val f = fields(root, "", "template") ?: return null
            val parts = Parts(
                f.id("id"), f.positiveInt("version"), f.text("label"),
                f.list("datums") { n, p ->
                    if (n is JsonNode.Str) n.value.also { checkText(it, p) } else { error(n, p, "a text was expected, found ${n.typeName}"); null }
                },
                f.objects("parameters", "parameter", MAX_PARAMETERS) {
                    val sigma = number("priorSigmaMm")
                    if (sigma <= 0.0) error(path("priorSigmaMm"), "must be greater than 0")
                    ParamDef(id("name"), text("label"), number("priorMm"), if (sigma > 0.0 && sigma.isFinite()) sigma else 1.0, id("group"), if (has("activeWith")) id("activeWith") else null)
                },
                f.objects("assumptions", "assumption") {
                    val before = errors.size
                    val ties = objects("ties", "tie") { id("parameter") to expr("expr") }
                    // An entry that is not an object is left out of the list, and the indexes after it no longer match the file.
                    if (errors.size == before) unique("tie of parameter", ties, { path("ties[$it].parameter") }) { it.first }
                    AssumptionDef(id("id"), choice("kind", AssumptionKind.entries), text("label"), bool("defaultOn"), ties.toMap(), list("testTechniques", item = ::ids), text("relaxHint"))
                },
                f.objects("techniques", "technique") {
                    val risk = number("riskWeight")
                    if (risk < 0.0) error(path("riskWeight"), "must not be negative")
                    TechniqueDef(id("id"), text("label"), choice("kind", TechniqueKind.entries), choice("jaw", JAWS), id("feature", FEATURE_ID), expr("expr"),
                        contact("contactA"), contact("contactB"), text("action"), textOrNull("cue"), textOrNull("caution"), risk, exprOrNull("range"), exprOrNull("minOpening"))
                },
                f.objects("outputs", "output") { OutputDef(id("name"), text("label"), expr("expr"), bool("key")) },
                f.objects("features", "feature") { FeatureDef(id("id", FEATURE_ID), choice("kind", FeatureKind.entries), text("label")) },
            )
            if (errors.isEmpty()) {
                unique("parameter", parts.params, { "parameters[$it].name" }) { it.name }
                unique("assumption", parts.assumptions, { "assumptions[$it].id" }) { it.id }
                unique("technique", parts.techniques, { "techniques[$it].id" }) { it.id }
                unique("output", parts.outputs, { "outputs[$it].name" }) { it.name }
                unique("feature", parts.features, { "features[$it].id" }) { it.id }
            }
            return parts
        }

        // ------------------------------------------------------------ pass 2: every name used is defined, ties can be resolved

        private fun references(t: Parts) {
            val params = t.params.associateBy { it.name }
            val assumptionIds = t.assumptions.map { it.id }.toSet()
            val techniqueIds = t.techniques.map { it.id }.toSet()
            val featureIds = t.features.map { it.id }.toSet() + WHOLE_PART

            t.params.forEachIndexed { k, d -> if (d.activeWith != null && d.activeWith !in assumptionIds) error("parameters[$k].activeWith", "assumption '${d.activeWith}' is not defined") }
            if (errors.isNotEmpty()) return

            // A model must resolve with any choice of assumptions, so it may only name parameters that are always there.
            fun model(e: Expr?, path: String) {
                for (n in e?.params().orEmpty()) {
                    val d = params[n]
                    if (d == null) error(path, "parameter '$n' is not defined")
                    else if (d.activeWith != null) error(path, "parameter '$n' exists only while assumption '${d.activeWith}' is on; write this with the parameters it replaces")
                }
            }
            t.techniques.forEachIndexed { k, d ->
                model(d.expr, "techniques[$k].expr"); model(d.range, "techniques[$k].range"); model(d.minOpening, "techniques[$k].minOpening")
                if (d.feature !in featureIds) error("techniques[$k].feature", "feature '${d.feature}' is not defined")
            }
            t.outputs.forEachIndexed { k, d -> model(d.expr, "outputs[$k].expr") }
            t.assumptions.forEachIndexed { k, a ->
                a.testTechniques.forEachIndexed { q, id -> if (id !in techniqueIds) error("assumptions[$k].testTechniques[$q]", "technique '$id' is not defined") }
                a.substitutions.entries.forEachIndexed { q, (name, e) ->
                    val tied = params[name]
                    if (tied == null) error("assumptions[$k].ties[$q].parameter", "parameter '$name' is not defined")
                    for (n in e.params()) {
                        val d = params[n]
                        if (d == null) error("assumptions[$k].ties[$q].expr", "parameter '$n' is not defined")
                        else if (d.activeWith != null && d.activeWith != a.id && d.activeWith != tied?.activeWith)
                            error("assumptions[$k].ties[$q].expr", "parameter '$n' exists only while assumption '${d.activeWith}' is on, which this tie does not depend on")
                    }
                }
            }
            val tiedSomewhere = t.assumptions.flatMap { it.substitutions.keys }.toSet()
            if (t.params.none { it.activeWith == null && it.name !in tiedSomewhere }) error("parameters", "at least one parameter must be there, and not tied, whatever the assumptions")
            if (errors.isEmpty()) ties(t)
        }

        /** Follows ties through all assumptions together, the worst case of any choice of them. */
        private fun ties(t: Parts) {
            class Size(val chain: Int, val terms: Long)
            val byParam = HashMap<String, MutableList<Pair<Expr, String>>>()
            t.assumptions.forEachIndexed { k, a -> a.substitutions.entries.forEachIndexed { q, (n, e) -> byParam.getOrPut(n) { ArrayList() } += e to "assumptions[$k].ties[$q].expr" } }
            val done = HashMap<String, Size>()
            val open = HashSet<String>()

            fun terms(e: Expr): Long = when (e) {
                is Expr.Const -> 1
                is Expr.Param -> done[e.name]?.terms ?: 1
                is Expr.Neg -> terms(e.a) + 1
                is Expr.Sqrt -> terms(e.a) + 1
                is Expr.Bin -> minOf(terms(e.a) + terms(e.b), MAX_TERMS + 1L)
            }

            /** False once a problem was reported; nothing after it can be trusted. */
            fun visit(name: String): Boolean {
                if (name in done) return true
                open += name
                var chain = 0
                var terms = 1L
                for ((e, path) in byParam[name].orEmpty()) {
                    for (n in e.params()) {
                        if (n in open) { error(path, "'$name' depends on itself through '$n'"); return false }
                        if (!visit(n)) return false
                        chain = maxOf(chain, done.getValue(n).chain + 1)
                    }
                    terms = maxOf(terms, terms(e))
                    if (chain > MAX_TIE_CHAIN) { error(path, "more than $MAX_TIE_CHAIN ties follow one another"); return false }
                    if (terms > MAX_TERMS) { error(path, TOO_LARGE); return false }
                }
                open -= name
                done[name] = Size(chain, terms)
                return true
            }
            if (!t.params.all { visit(it.name) }) return
            fun size(e: Expr?, path: String) { if (e != null && terms(e) > MAX_TERMS) error(path, TOO_LARGE) }
            t.techniques.forEachIndexed { k, d -> size(d.expr, "techniques[$k].expr"); size(d.range, "techniques[$k].range"); size(d.minOpening, "techniques[$k].minOpening") }
            t.outputs.forEachIndexed { k, d -> size(d.expr, "outputs[$k].expr") }
        }

        // ------------------------------------------------------------ pass 3: every model has a value and a gradient at the priors

        private fun numbers(t: TemplateDef) {
            val asShipped = ConstraintModel.of(t)
            val allOff = t.assumptions.fold(asShipped) { m, a -> m.withAssumption(a.id, false) }
            for ((model, state) in listOf(asShipped to "", allOff to " with all assumptions off")) {
                if (errors.isNotEmpty()) return
                val theta = model.priorMeans()
                fun check(e: Expr?, path: String) {
                    if (e == null) return
                    val l = model.linearise(e, theta)
                    if (!l.value.isFinite() || l.gradient.any { !it.isFinite() }) error(path, "has no finite value or gradient at the prior sizes$state (division by zero or root of a number that is not positive)")
                }
                t.techniques.forEachIndexed { k, d -> check(d.expr, "techniques[$k].expr"); check(d.range, "techniques[$k].range"); check(d.minOpening, "techniques[$k].minOpening") }
                t.outputs.forEachIndexed { k, d -> check(d.expr, "outputs[$k].expr") }
            }
        }
    }
}
