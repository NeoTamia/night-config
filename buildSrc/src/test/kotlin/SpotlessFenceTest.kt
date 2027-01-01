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
}
