/**
 * The regions of a Java source that Spotless keeps exactly as written, whatever its steps do: it keeps
 * group 1 of each match of the original and puts it back, in the same order, into the formatted text.
 * The `night-config-lib` convention passes it to `toggleOffOnRegex`.
 *
 * Two kinds of region:
 * - between `@formatter:off` and `@formatter:on`, the tags `.editorconfig` declares for IntelliJ;
 * - a Javadoc `<pre>` block, code examples included, with the blank lines around it. Eclipse would
 *   reformat the code and add a blank ` * ` line on each side, and with `format_source_code=false` it
 *   escapes `@` as `&#64;` inside `{@code}` and glues the block to the text around it.
 *
 * A `<pre>` block is only one that opens on a line of a Javadoc (a line that starts with a star, or with
 * the opening of the Javadoc) and closes before the end of that comment: a `"<pre>"` string literal, a
 * `// <pre>` comment or a `{@code <pre>}` in the prose must not switch off the formatting of real code up
 * to the next `</pre>`.
 */
object SpotlessFence {
    const val REGEX: String =
        """(@formatter:off[\s\S]*?@formatter:on""" +
            // The opening: a `<pre>` on a line of its own, with the blank Javadoc lines before it, or a
            // `<pre>` after some text on a Javadoc line (bounded look-behind: Java needs a maximum).
            """|(?:\n(?:[ \t]*\*[ \t]*\n)*[ \t]*\*|(?<=\n[ \t]{0,200}(?:/\*\*|\*)[^\n]{0,2000}))""" +
            // The block, which never crosses the end of its comment.
            """[ \t]*<pre>(?:(?!\*/)[\s\S])*?</pre>""" +
            // The blank Javadoc lines after it, and the `*` of the next line of text.
            """[ \t]*(?:\n(?:[ \t]*\*[ \t]*\n)*[ \t]*\*(?!/)[ \t]*)?)"""
}
