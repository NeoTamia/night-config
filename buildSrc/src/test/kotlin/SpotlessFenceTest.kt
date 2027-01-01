import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * [SpotlessFence.REGEX] with the algorithm of the Spotless fence step: the group 1 of each match of the
 * original is put back, in order, in place of the group 1 of each match of the formatted text.
 */
class SpotlessFenceTest {
    private val fence = Regex(SpotlessFence.REGEX)

    private fun preserve(original: String, formatted: String): String {
        val kept = fence.findAll(original).map { it.groups[1]!!.value }.toList()
        val matches = fence.findAll(formatted).toList()
        assertEquals(kept.size, matches.size, "the formatted text must keep every fenced region")
        val result = StringBuilder()
        var last = 0
        matches.forEachIndexed { i, match ->
            val group = match.groups[1]!!.range
            result.append(formatted, last, group.first).append(kept[i])
            last = group.last + 1
        }
        return result.append(formatted, last, formatted.length).toString()
    }

    private fun fenced(source: String) = fence.findAll(source).map { it.groups[1]!!.value }.toList()

    @Test
    fun `a pre block on its own lines comes back as written, without the blank lines Eclipse adds`() {
        val original = "/**\n * </ul>\n * <pre>{@code\n *   x( 1 );\n * }</pre>\n * A para.\n */"
        val formatted = "/**\n * </ul>\n * \n * <pre>{@code\n * x(1);\n * }</pre>\n * \n * A para.\n */"
        assertEquals(original, preserve(original, formatted))
    }

    @Test
    fun `a pre block opened and closed after some text comes back as written`() {
        val original = "/**\n * Second form: <pre>\n * {@code\n *     @Override\n * }\n * </pre> A para.\n */"
        val formatted = "/**\n * Second form:\n * \n * <pre>\n * {@code\n * @Override\n * }\n * </pre>\n * \n * A para.\n */"
        assertEquals(original, preserve(original, formatted))
    }

    @Test
    fun `a pre block right before the end of the comment keeps the end of the comment`() {
        val original = "/**\n * text\n * <pre>\n * code\n * </pre>\n */"
        val formatted = "/**\n * text\n * \n * <pre>\n * code\n * </pre>\n */"
        assertEquals(original, preserve(original, formatted))
    }

    @Test
    fun `the code between the formatter tags comes back as written`() {
        val original = "a // @formatter:off\n  x(  1 );\n // @formatter:on\n"
        val formatted = "a // @formatter:off\nx(1);\n // @formatter:on\n"
        assertEquals(original, preserve(original, formatted))
    }

    private val laterJavadoc = "\n    /**\n     * Doc.\n     * <pre>\n     * x\n     * </pre>\n     */\n    void g() {}\n}\n"

    private fun assertStrayPreDoesNotFenceCode(source: String) {
        val regions = fenced(source)
        assertEquals(1, regions.size, "only the real pre block is fenced: $regions")
        assertTrue(regions.none { "void  f( )" in it }, "the badly formatted method is fenced: $regions")
    }

    @Test
    fun `a pre in a string literal does not fence the code after it`() =
        assertStrayPreDoesNotFenceCode("class A {\n    String s = \"<pre>\";\n    void  f( ) {\n    }$laterJavadoc")

    @Test
    fun `a pre in a line comment does not fence the code after it`() =
        assertStrayPreDoesNotFenceCode("class A {\n    // see <pre>\n    void  f( ) {\n    }$laterJavadoc")

    @Test
    fun `a pre in a block comment does not fence the code after it`() =
        assertStrayPreDoesNotFenceCode("class A {\n    /* a <pre> here */\n    void  f( ) {\n    }$laterJavadoc")

    @Test
    fun `a pre in the prose of another Javadoc does not fence the code after it`() =
        assertStrayPreDoesNotFenceCode(
            "class A {\n    /**\n     * Writes {@code <pre>} tags.\n     */\n    void  f( ) {\n    }$laterJavadoc",
        )

    // A stray `<pre>` on a line that starts with `*` or `/**` but is code. The formatter moves such a
    // line, so a fence that matched it in the original would not match it in the formatted text, and
    // Spotless would paste the original region at the place of another one: the real block below.
    private val realJavadoc = "\n    /**\n     * Real.\n     * <pre>\n     *   x( 1 );\n     * </pre>\n     */\n    void g() {}\n}\n"
    private val realJavadocFormatted =
        "\n    /**\n     * Real.\n     * \n     * <pre>\n     * x(1);\n     * </pre>\n     */\n    void g() {}\n}\n"

    private fun assertStrayLineIsNotFenced(original: String, formatted: String, formattedStray: String) {
        assertStrayPreDoesNotFenceCode(original)
        // What Eclipse writes, with the real block put back as written and nothing else.
        assertEquals(formattedStray + realJavadoc, preserve(original, formatted))
    }

    @Test
    fun `a pre in an annotation after a one-line Javadoc is not fenced`() {
        val stray = "class A {\n    /** Doc. */\n    @SuppressWarnings(\"<pre>\")\n    void f() {}\n"
        assertStrayLineIsNotFenced(
            "class A {\n    /** Doc. */ @SuppressWarnings(\"<pre>\")\n    void  f( ) {}\n$realJavadoc",
            stray + realJavadocFormatted,
            stray,
        )
    }

    @Test
    fun `a pre on the continuation line of a multiplication is not fenced`() {
        val stray = "class A {\n    int n = 2 * \"<pre>\".length();\n\n    void f() {}\n"
        assertStrayLineIsNotFenced(
            "class A {\n    int n = 2\n            * \"<pre>\".length();\n\n    void  f( ) {}\n$realJavadoc",
            stray + realJavadocFormatted,
            stray,
        )
    }

    @Test
    fun `a pre in the code after the end of a Javadoc is not fenced`() {
        val stray = "class A {\n    /**\n     * Doc.\n     */\n    String s = \"<pre>\" + \"</pre>\";\n\n    void f() {}\n"
        assertStrayLineIsNotFenced(
            "class A {\n    /**\n     * Doc.\n     */ String s = \"<pre>\" + \"</pre>\";\n\n    void  f( ) {}\n$realJavadoc",
            stray + realJavadocFormatted,
            stray,
        )
    }

    @Test
    fun `one pass over a 10,000-line file stays fast`() {
        val source = buildString {
            append("class Big {\n")
            repeat(1_000) { i ->
                append("    /**\n     * Method $i, with a long line of prose to read through for the look-behind.\n")
                append("     * <pre>\n     * code($i);\n     * </pre>\n     */\n")
                append("    int m$i(int a,\n            int b) {\n        return a\n                * b;\n    }\n")
            }
            append("}\n")
        }
        assertTrue(source.lines().size >= 10_000)
        val start = System.nanoTime()
        val regions = fence.findAll(source).count()
        val millis = (System.nanoTime() - start) / 1_000_000
        assertEquals(1_000, regions)
        assertTrue(millis < 1_000, "one pass took $millis ms")
        println("SpotlessFenceTest: one pass over ${source.lines().size} lines took $millis ms")
    }
}
