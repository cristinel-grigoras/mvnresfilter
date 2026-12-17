package ro.gs1s.mvnresfilter

/** Ant-style path pattern as used in Maven includes/excludes. Paths use '/' as separator. */
class AntPattern(pattern: String) {

    private val regex = toRegex(pattern.trim().replace('\\', '/').removePrefix("/"))

    fun matches(path: String): Boolean = regex.matches(path)

    private fun toRegex(raw: String): Regex {
        val pattern = if (raw.endsWith("/")) "$raw**" else raw
        val out = StringBuilder()
        var i = 0
        while (i < pattern.length) {
            when {
                pattern.startsWith("**/", i) -> { out.append("(?:[^/]+/)*"); i += 3 }
                pattern.startsWith("**", i) -> { out.append(".*"); i += 2 }
                pattern[i] == '*' -> { out.append("[^/]*"); i++ }
                pattern[i] == '?' -> { out.append("[^/]"); i++ }
                else -> { out.append(Regex.escape(pattern[i].toString())); i++ }
            }
        }
        return Regex(out.toString())
    }
}
