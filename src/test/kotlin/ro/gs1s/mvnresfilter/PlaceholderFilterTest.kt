package ro.gs1s.mvnresfilter

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaceholderFilterTest {
    private val d = "$"
    private fun filter(text: String, vararg props: Pair<String, String>, escape: String? = null) =
        PlaceholderFilter(props.toMap()::get, escape).filter(text)

    @Test fun `replaces both Maven delimiters`() = assertEquals("V-V", filter("$d{a}-@a@", "a" to "V"))

    @Test fun `keeps unknown placeholders and plain at signs`() {
        assertEquals("$d{nope} @nope@ a@b.c", filter("$d{nope} @nope@ a@b.c"))
        assertEquals("a@b.c V", filter("a@b.c @a@", "a" to "V"))
    }

    @Test fun `resolves chained values`() =
        assertEquals("v", filter("$d{a}", "a" to "$d{b}", "b" to "$d{c}", "c" to "v"))

    @Test fun `stops on circular values`() =
        assertEquals("$d{a}", filter("$d{a}", "a" to "$d{b}", "b" to "$d{a}"))

    @Test fun `value with dollar and backslash is literal`() =
        assertEquals("C:\\x$1", filter("$d{a}", "a" to "C:\\x$1"))

    @Test fun `escaped placeholder is kept without the escape string`() =
        assertEquals("$d{a} V", filter("\\$d{a} $d{a}", "a" to "V", escape = "\\"))
}
