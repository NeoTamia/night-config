# Contract: portable pattern subset

**Module**: `core` · **Class**: `re.neotamia.nightconfig.core.serde.PortablePattern` (package-private)
**Consumers**: `@SerdePattern`, `FieldConstraints.Pattern`; NTConfig, which exports the pattern as is
into JSON Schema (`pattern`, ECMA-262)
**Requirements**: FR-014, FR-020 to FR-022, SC-003 · **Decisions**: [research.md](../research.md) R5

A pattern of `@SerdePattern` is an ECMA-262 regular expression (Unicode mode, flag `u`, no other
flag) restricted to the constructs of § 1. A consumer that checks it with an ECMA-262 engine MUST
compile it with the flag `u` (JSON Schema 2020-12 asks for it; without it, `.` and the classes count
UTF-16 units, not code points). night-config checks it with the ECMA-262 meaning by
translating it to `java.util.regex` (§ 2); the text matches if the pattern is found anywhere in it
(`RegExp.prototype.test`, `Matcher.find()`). Any other construct is refused when the declaration is
read (§ 3), with its name and its position (0-based index in UTF-16 units of the pattern).

The README of the fork copies the tables of § 1 and § 3 for the developers.

---

## 1. Accepted constructs

| # | Construct | Examples | Java translation |
|---|---|---|---|
| P1 | Literal code point outside a class, other than `^ $ \ . * + ? ( ) [ ] { } \|` | `a`, `-`, `é`, `😀`, `/` | as is (escaped if Java needs it) |
| P2 | Escaped syntax character | `\. \* \+ \? \( \) \[ \] \{ \} \| \^ \$ \\ \/` | as is |
| P3 | Control escape | `\t \n \r \f`; `\v` | as is; `\v` → `\x0B` |
| P4 | Code escape | `\xHH`, `\uHHHH` (outside `D800`-`DFFF`) | as is |
| P5 | Class escape | `\d \D \w \W` | as is (ASCII in both dialects) |
| P6 | White space class | `\s \S` | `[\t\n\x0B\f\r \u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF]` and its negation |
| P7 | Any character | `.` | `[^\n\r\u2028\u2029]` |
| P8 | Character class | `[abc]`, `[^a-z0-9_]`, `[\d\s.-]`, `[{}()*+?.$^\|/]` | members: any code point other than `\ ] [` (P8a), the escapes P2, P3, P4, P5, P6 and `\-`; `.`, `{`, `}`, `(`, `)`, `*`, `+`, `?`, `$`, `^` (not first) and `\|` are literal inside a class and escaped for Java; a negated class escape inside a class becomes a nested negated class (`[\S]` → `[[^...]]`) |
| P9 | Range in a class | `a-z`, `\u0041-\u005A` | as is; both ends single code points, in increasing order. After a range, a `-` followed by a member is a literal `-` (`[a-b-c]` is `a`, `b`, `-`, `c`, as in ECMA-262) |
| P10 | Literal `-` in a class | first or last member, or `\-` | `\-` |
| P11 | Anchors | `^`, `$` | `^`; `$` → `\z` |
| P12 | Word boundary | `\b`, `\B` (outside a class) | lookarounds over `W = [A-Za-z0-9_]`: `\b` → `(?:(?<=W)(?!W)\|(?<!W)(?=W))`, `\B` → `(?:(?<=W)(?=W)\|(?<!W)(?!W))` |
| P13 | Groups | `(...)`, `(?:...)` | as is |
| P14 | Lookahead | `(?=...)`, `(?!...)`, not quantified | as is |
| P15 | Alternation | `a\|b`, `a\|` (empty alternative) | as is |
| P16 | Quantifiers | `* + ?`, `{n}`, `{n,}`, `{n,m}` with `n <= m <= 2147483647`, each followed or not by `?` (lazy) | as is |

The Java pattern is compiled without flag. ECMA-262 and `java.util.regex` both work on code points
in these constructs: `.`, a class and a quantifier apply to a whole supplementary character.

## 2. Meaning: the differences that the translation removes

| Construct | ECMA-262 (u) | `java.util.regex` without translation |
|---|---|---|
| `.` | any code point but `\n \r \u2028 \u2029` | also excludes `\u0085` |
| `$` | end of the text only | also before a final line terminator (`"abc\n"` matches `abc$`) |
| `\s` | Unicode spaces and line terminators (`\u00A0`, `\u2003`, `\uFEFF`...) | ASCII only |
| `\v` | `\u000B` | class of vertical spaces |
| `\b`, `\B` | ASCII word characters only | a non-spacing mark (`\u0301`) after a word character counts as a word character: `a\b` does not match `"a\u0301"`, `x\B` does |

## 3. Refused constructs (name given in the message)

| Construct | Name |
|---|---|
| `(?<=...)`, `(?<!...)` | `lookbehind` |
| `(?<name>...)` | `named group` |
| `\k<name>` | `named backreference` |
| `\1` to `\9` | `backreference` |
| `\0` | `null escape` |
| `(?i)`, `(?i:...)`, any `(?` not in P13 and P14 | `inline flag` (or `atomic group` for `(?>`) |
| `a*+`, `a++`, `a?+`, `a{2}+` | `possessive quantifier` |
| `\p{...}`, `\P{...}` | `Unicode property escape` |
| `\cX` | `control letter escape` |
| any other escaped letter (`\A`, `\z`, `\Z`, `\G`, `\Q`, `\E`, `\h`, `\R`, `\X`, `\e`...) or escaped digit not in P2 | `unknown escape \X` |
| escape of a character other than `^ $ \ . * + ? ( ) [ ] { } \| /` (and `-` inside a class): `\-` outside a class, `\,`, `\:`, `\ `, `\=`, `\!`, `\'`... (valid Java, syntax error in ECMA-262 `u`) | `invalid identity escape` |
| `\u{...}` (valid in ECMA-262 `u`, read as `u{...}` without the flag, refused by NTSchema 001; write the character itself) | `code point escape` |
| quantifier bound above 2147483647 (`a{2147483648}`, valid in ECMA-262, refused by Java) | `quantifier bound too large` |
| `\b` inside a class | `backspace escape in a class` |
| `\B` inside a class (`[\B]`) | `unknown escape \B` |
| `\k` inside a class (`[\k]`) | `named backreference` |
| `\1` to `\9` inside a class (`[\1]`) | `backreference` |
| `[` inside a class (unescaped), `&&` inside a class | `nested class or class intersection` |
| `[]`, `[^]` | `empty class` |
| class escape as the end of a range (`[\d-z]`) | `class escape in a range` |
| `\uD800` to `\uDFFF` escaped | `surrogate escape` |
| quantified lookahead (`(?=a)*`) | `quantified lookahead` |
| quantified assertion (`^*`, `$+`, `\b?`, `\B{2}`: an anchor or a word boundary followed by a quantifier; a syntax error in ECMA-262 `u`, while the Java translation compiles) | `quantified assertion` |
| group that may match the empty text, quantified with a minimum of 2 or more (`{n}`, `{n,}`, `{n,m}` with `n >= 2`): `^(?:(?=a)\|a){2}$`, `(a\|){2,}`, `(?:a*){3}` (valid in ECMA-262; `java.util.regex` ends the loop at the first empty iteration, so `^(?:(?=a)\|a){2}$` does not match `"a"` in Java and matches in ECMA-262). The position is the one of the quantifier | `quantified group that may match empty` |
| quantifier without an atom (`*a`, `a**`, `\|*`) | `nothing to repeat` |
| lone `{`, `}` or `]` | `lone brace or bracket` |
| `{n,m}` with `n > m`; unbalanced parentheses; unterminated class or escape; a pattern nested too deeply for the parser (position 0) | invalid pattern (detail in the message) |

## 4. Cost of a match

The subset does not bound the cost of a match. `java.util.regex` backtracks recursively: a group
repeated over a long text (`^(?:a|b)*$` on 2,000 characters) can exhaust the stack of the thread, and
nested quantifiers (`(a+)+b`) can take a time exponential in the length of the text. The pattern comes
from the code of the model, the text from the file.

- `PortablePattern.find` catches `StackOverflowError` and raises a `SerdeException` (contract
  constraints-api § 6, "pattern exhausted the stack"), which the walk reports with the field, the path,
  the pattern and the length of the text: a long value never escapes as an `Error`.
- The time of a match is not bounded. The README tells the developer to write a class rather than an
  alternation of single characters (`[ab]*`, which matches 1,000,000 characters, rather than
  `(?:a|b)*`) and to avoid nested quantifiers.

## 5. Verification corpus

- `scripts/pattern-corpus/input.tsv`: one case per line, `pattern<TAB>text`, with the escapes `\t`, `\n`,
  `\r`, `\\` and `\uXXXX` (UTF-16 unit) to write any text on one line; lines starting with `#` are
  comments.
- `scripts/pattern-corpus/generate.mjs` (Node.js 20 or later, no dependency): for each case, computes
  `new RegExp(pattern, 'u').test(text)` and writes
  `core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-corpus.tsv`
  (`pattern<TAB>text<TAB>true|false`, same escapes). Run by hand when `input.tsv` changes; the output
  is committed and reviewed.
- `core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-refused.tsv` (test data, not an
  input of the generator): `pattern<TAB>construct name<TAB>position`, one line per refused
  construct of § 3, with at least one example each.
- The corpus covers every row of § 1 at least twice (a match and a non-match), every row of § 2 on both
  sides of the difference, supplementary characters (`.`, classes, quantifiers), the word boundaries
  next to combining marks (`a\b`, `\b\u0301` and `x\B` against `a\u0301` and `x\u0301`), the class
  members of P8 (`[{}]`, `[a-b-c]`), and the anchoring (`^`, `$`, search anywhere).
- A case that mixes an unanchored class, `$` and a supplementary character in the text must be
  cross-checked on a second ECMA-262 engine before it is committed: the V8 of Node.js 26 gives `[^a]$`
  on `"𝒳"` false, while JavaScriptCore and `java.util.regex` give true (the ECMA-262 verdict).
- A match never starts between the two halves of a supplementary character (ECMA-262 `u` has no such
  position): `find` skips such a match of `java.util.regex`, so `\B` is not found in `"a😀c"`. V8
  deviates the same way as Java, so this case is checked by a hand-written test of `PortablePatternTest`,
  not by the generated corpus.
- `PortablePatternTest` reads both files: every case of the corpus gives the committed verdict; every
  refused pattern is refused with its name and position.
