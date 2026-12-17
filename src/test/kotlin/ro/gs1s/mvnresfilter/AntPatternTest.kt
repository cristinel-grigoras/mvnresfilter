package ro.gs1s.mvnresfilter

import org.junit.Assert.assertEquals
import org.junit.Test

class AntPatternTest {
    private fun check(pattern: String, path: String, expected: Boolean) =
        assertEquals("$pattern ~ $path", expected, AntPattern(pattern).matches(path))

    @Test fun `double star matches zero or more folders`() {
        check("conf/**/*.xml", "conf/a.xml", true)
        check("conf/**/*.xml", "conf/x/y/a.xml", true)
        check("**/*.xml", "a.xml", true)
        check("**", "any/thing", true)
    }

    @Test fun `single star and question mark stay inside one folder`() {
        check("*.xml", "a.xml", true)
        check("*.xml", "conf/a.xml", false)
        check("a?.txt", "ab.txt", true)
        check("a?.txt", "a/.txt", false)
    }

    @Test fun `trailing slash means everything below`() {
        check("conf/", "conf/x/a.txt", true)
        check("conf/", "other/a.txt", false)
    }

    @Test fun `special regex characters are literal`() {
        check("a.(1)+.txt", "a.(1)+.txt", true)
        check("a.txt", "abtxt", false)
        check("WEB-INF\\web.xml", "WEB-INF/web.xml", true)
    }
}
