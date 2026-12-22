# ADR-0021: JSON form of templates, stored beside the hashed text

Date: 2026-12-22. Related: [ADR-0004](0004-own-estimator-kmp.md), [ADR-0010](0010-project-format-and-storage.md), DATA_MODEL I-19 and I-20, [MEASUREMENT_PLANNER.md](../MEASUREMENT_PLANNER.md) section 3, [PROJECT_FORMAT.md](../PROJECT_FORMAT.md) sections 3 and 5, BACKLOG E4-3.

Evidence labels: VERIFIED / DEMONSTRATED / PLAUSIBLE / HYPOTHESIS / FUTURE.

## Status

Proposed.

## Context

- The design says a template is a JSON file, stored in the project as `templates/<sha256>.json` and named by its content hash. What the app stores under that name is not JSON: it is `TemplateDef.canonicalText()`, a line format made only to be hashed. It leaves out all wording (labels, instructions, cues, cautions), and nothing reads it back.
- `TemplateInstance.templateHash` is the SHA-256 of that text. Plan item ids are derived from it (I-19), `ConstraintModel` refuses another hash, and the app refuses to open a project whose hash differs from its built-in template.
- The expressions in that text have the form Kotlin generates for data classes (`Bin(op=-, a=Param(name=W), b=Param(name=sw))`). The comment in the code said otherwise (`(W - sw)`); the function it stood on never ran. Correcting the text to match the comment would have changed the hash of every template (DEMONSTRATED: the round-trip test found it).

## Decision

1. **The template hash does not change.** It stays the SHA-256 of the canonical text, and that text stays in the project under its hash, byte for byte as before. A test pins the hashes of all 49 templates the app can create a project from.
2. **A new project also stores the JSON** (`TemplateJson.write`), in the same directory and by the same rule: the file name is the SHA-256 of the file. A reader finds the JSON for a `templateHash` by loading the template files and comparing the hash of the definition. Existing projects are not touched and get no JSON.
3. **The form is published** as `schemas/template.schema.json` with `format` and `schemaVersion` 1. Expressions are text (`((W - sw) / 2.0)`). Ties are a list, because their order is part of the hash and the order of object fields means nothing in JSON. Lengths are millimetres. Unknown fields are refused: a template with a field the reader does not understand could mean another part.
4. **The loader reports line, column and field** for each mistake, and does not throw. Beyond the schema it checks that names are unique and defined, that ties form no circle and do not grow without limit, that at least one parameter stays free, and that each model has a finite value and gradient at the prior sizes with the default assumptions and with none. The size limits (500 parameters, 2000 entries per list, 200 terms, minus signs and roots per expression once the ties are put in, 12 ties in a row, 1000 characters per text) are ASSUMED.
5. **The stored JSON is not used to open a project.** If the app no longer has the template with that hash, the project is refused as before. The export builds its geometry from the template id, not from the template, so a stored definition that differs from the built-in one could give a wrong shape without a word.
6. **`stock` may be named without being declared.** The L-bracket does so for its width; declaring it there would change its hash.

## Alternatives considered

| Alternative | Why not |
|---|---|
| Make the hash of the JSON the template hash | New projects could not be opened by an older app, and every place that compares hashes would need two values per template for good. |
| Store the JSON instead of the canonical text | `templateHash` would no longer name a stored file in new projects, and I-20 is checked by exactly that. |
| kotlinx.serialization for reading | It gives no line for a value that parses but is wrong (an undefined parameter, a repeated name), which is most of what a template author gets wrong. |
| Expressions as JSON trees | Hard to read and write by hand. The parser is small, and its round trip is tested node for node. |

## Consequences

- A new project holds two template files. `formatVersion` does not change: the role `template` and the directory exist since 1.0, and a reader that does not know the second file ignores it.
- Two JSON files that differ only in wording have the same template hash. The file hash tells them apart.
- `Expr` and its nodes are bound by the hash: class names, property names and the generated `toString` must stay as they are.

## Open questions / unverified

- No template from outside the app can be imported; there is no screen for it. The loader's limits have been tried only on the built-in templates and on made-up files.
- The geometry program (MEASUREMENT_PLANNER section 3.1, item 6) is not part of a template or of this schema. It needs a design of its own, and item 5 depends on it.
- `sin`, `cos`, `atan2`, parameter bounds and applicability conditions from the design are not in the engine and so not in the schema.
- No program outside this repository has read the files, apart from a JSON Schema validator.
