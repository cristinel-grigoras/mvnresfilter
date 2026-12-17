package ro.gs1s.mvnresfilter

/** Replaces Maven's default `${name}` and `@name@` placeholders. Unknown names are left as they are. */
class PlaceholderFilter(private val lookup: (String) -> String?, private val escapeString: String? = null) {

    private val placeholder = Regex("""\$\{([^}]+)}|@([^@\s]+)@""")

    fun filter(text: String): String = filter(text, emptySet())

    private fun filter(text: String, resolving: Set<String>): String {
        val out = StringBuilder()
        var position = 0
        while (true) {
            val match = placeholder.find(text, position) ?: break
            val name = match.groupValues[1].ifEmpty { match.groupValues[2] }
            val before = text.substring(position, match.range.first)
            if (!escapeString.isNullOrEmpty() && before.endsWith(escapeString)) {
                out.append(before.removeSuffix(escapeString)).append(match.value)
                position = match.range.last + 1
                continue
            }
            val value = if (name in resolving) null else lookup(name)
            if (value == null) {
                // Continue inside the match: the closing '@' may open the next placeholder
                out.append(before).append(match.value[0])
                position = match.range.first + 1
            } else {
                val resolved = filter(value, resolving + name)
                // A circular definition ends up back at itself; keep the original text then
                out.append(before).append(if (resolved == "\${$name}") match.value else resolved)
                position = match.range.last + 1
            }
        }
        return out.append(text, position, text.length).toString()
    }
}
