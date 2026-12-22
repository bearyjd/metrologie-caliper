package depaudit

/**
 * BACKLOG L-5: the permission tables of `docs/PRIVACY.md` must equal what `aapt2 dump permissions` reports for the APK.
 * A flavour's table sits between `<!-- permissions:<flavour> -->` and `<!-- /permissions:<flavour> -->`; the first cell of
 * each row is one aapt2 line in backticks, with the application id written `${applicationId}`. Pure, so it is unit tested.
 */
object PermissionInventory {
    private const val PLACEHOLDER = "\${applicationId}"
    private val row = Regex("""^\|\s*`([^`]+)`\s*\|\s*([^|]*[^|\s])\s*\|$""")

    /** Differences between the documented table of [flavour] and [dump]; empty when they are equal. */
    fun problems(document: String, flavour: String, applicationId: String, dump: String): List<String> {
        val problems = mutableListOf<String>()
        val documented = documented(document, flavour, problems)
        val lines = dump.lines().map { it.trim() }.filter { it.isNotEmpty() }
        // Also the guard against an empty or foreign dump: aapt2 names the package first.
        if (lines.firstOrNull() != "package: $applicationId") return problems + "aapt2 output does not start with 'package: $applicationId'"
        val reported = lines.drop(1).map { it.replace("'$applicationId.", "'$PLACEHOLDER.").replace(" $applicationId.", " $PLACEHOLDER.") }
        problems += surplus(reported, documented).map { "in the APK, not in the $flavour table: $it" }
        problems += surplus(documented, reported).map { "in the $flavour table, not in the APK: $it" }
        return problems
    }

    private fun surplus(of: List<String>, over: List<String>): List<String> {
        val rest = over.toMutableList()
        return of.filterNot { rest.remove(it) }
    }

    private fun documented(document: String, flavour: String, problems: MutableList<String>): List<String> {
        val lines = document.lines().map { it.trim() }
        val start = lines.indices.filter { lines[it] == "<!-- permissions:$flavour -->" }
        val end = lines.indices.filter { lines[it] == "<!-- /permissions:$flavour -->" }
        if (start.size != 1 || end.size != 1 || end[0] < start[0]) {
            problems += "expected exactly one permissions:$flavour block"
            return emptyList()
        }
        val table = lines.subList(start[0] + 1, end[0]).filter { it.isNotEmpty() }
        if (table.size < 2 || !table[1].startsWith("|---")) {
            problems += "the permissions:$flavour block is not a table with a header"
            return emptyList()
        }
        // Every further line must be a readable row: a line that is silently skipped would be an unchecked claim.
        return table.drop(2).mapNotNull { line ->
            row.matchEntire(line)?.groupValues?.get(1).also { if (it == null) problems += "unreadable row in permissions:$flavour: $line" }
        }
    }
}
