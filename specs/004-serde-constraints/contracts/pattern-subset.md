# Contract: portable pattern subset

**Module**: `core` · **Class**: `re.neotamia.nightconfig.core.serde.PortablePattern` (package-private)
**Consumers**: `@SerdePattern`, `FieldConstraints.Pattern`; NTConfig, which exports the pattern as is
into JSON Schema (`pattern`, ECMA-262)
**Requirements**: FR-014, FR-020 to FR-022, SC-003 · **Decisions**: [research.md](../research.md) R5

A pattern of `@SerdePattern` is an ECMA-262 regular expression (Unicode mode, flag `u`, no other
flag) restricted to the constructs of § 1. night-config checks it with the ECMA-262 meaning by
translating it to `java.util.regex` (§ 2); the text matches if the pattern is found anywhere in it
(`RegExp.prototype.test`, `Matcher.find()`). Any other construct is refused when the declaration is
read (§ 3), with its name and its position (0-based index in UTF-16 units of the pattern).

The README of the fork copies the tables of § 1 and § 3 for the developers.

---

## 1. Accepted constructs

| # | Construct | Examples | Java translation |
|---|---|---|---|
| P1 | Literal code point, other than `^ $ \ . * + ? ( ) [ ] { } \|` | `a`, `-`, `é`, `😀`, `/` | as is (escaped if Java needs it) |
| P2 | Escaped syntax character | `\. \* \+ \? \( \) \[ \] \{ \} \| \^ \$ \\ \/` | as is |
| P3 | Control escape | `\t \n \r \f`; `\v` | as is; `\v` → `\x0B` |
| P4 | Code escape | `\xHH`, `\uHHHH` (outside `D800`-`DFFF`), `\u{H...}` (at most `10FFFF`, not a surrogate) | `\xHH`, `\uHHHH`, `\x{H...}` |
| P5 | Class escape | `\d \D \w \W` | as is (ASCII in both dialects) |
| P6 | White space class | `\s \S` | `[\t\n\x0B\f\r \u00A0\u1680\u2000-\u200A\u2028\u2029\u202F\u205F\u3000\uFEFF]` and its negation |
| P7 | Any character | `.` | `[^\n\r\u2028\u2029]` |
| P8 | Character class | `[abc]`, `[^a-z0-9_]`, `[\d\s.-]` | members translated by P1 to P6; a negated class escape inside a class becomes a nested negated class (`[\S]` → `[[^...]]`) |
| P9 | Range in a class | `a-z`, `\u0041-\u005A` | as is; both ends single code points, in increasing order |
| P10 | Literal `-` in a class | first or last member, or `\-` | `\-` |
| P11 | Anchors | `^`, `$` | `^`; `$` → `\z` |
| P12 | Word boundary | `\b`, `\B` (outside a class) | as is (ASCII since JDK 19) |
| P13 | Groups | `(...)`, `(?:...)` | as is |
| P14 | Lookahead | `(?=...)`, `(?!...)`, not quantified | as is |
| P15 | Alternation | `a\|b`, `a\|` (empty alternative) | as is |
| P16 | Quantifiers | `* + ?`, `{n}`, `{n,}`, `{n,m}` with `n <= m`, each followed or not by `?` (lazy) | as is |

The Java pattern is compiled without flag. ECMA-262 and `java.util.regex` both work on code points
in these constructs: `.`, a class and a quantifier apply to a whole supplementary character.

## 2. Meaning: the differences that the translation removes

| Construct | ECMA-262 (u) | `java.util.regex` without translation |
|---|---|---|
| `.` | any code point but `\n \r \u2028 \u2029` | also excludes `\u0085` |
| `$` | end of the text only | also before a final line terminator (`"abc\n"` matches `abc$`) |
| `\s` | Unicode spaces and line terminators (`\u00A0`, `\u2003`, `\uFEFF`...) | ASCII only |
| `\v` | `\u000B` | class of vertical spaces |
| `\u{1F600}` | one code point | invalid |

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
| `\b` inside a class | `backspace escape in a class` |
| `[` inside a class, `&&` inside a class | `nested class or class intersection` |
| `[]`, `[^]` | `empty class` |
| class escape as the end of a range (`[\d-z]`) | `class escape in a range` |
| `\uD800` to `\uDFFF` escaped | `surrogate escape` |
| quantified lookahead (`(?=a)*`) | `quantified lookahead` |
| quantifier without an atom (`*a`, `a**`, `|*`) | `nothing to repeat` |
| lone `{`, `}` or `]` | `lone brace or bracket` |
| `{n,m}` with `n > m`; unbalanced parentheses; unterminated class or escape | invalid pattern (detail in the message) |

## 4. Verification corpus

- `scripts/pattern-corpus/input.tsv`: one case per line, `pattern<TAB>text`, with the escapes `\t`, `\n`,
  `\r`, `\\` and `\uXXXX` (UTF-16 unit) to write any text on one line; lines starting with `#` are
  comments.
- `scripts/pattern-corpus/generate.mjs` (Node.js 20 or later, no dependency): for each case, computes
  `new RegExp(pattern, 'u').test(text)` and writes
  `core/src/test/resources/re/neotamia/nightconfig/core/serde/pattern-corpus.tsv`
  (`pattern<TAB>text<TAB>true|false`, same escapes). Run by hand when `input.tsv` changes; the output
  is committed and reviewed.
- `scripts/pattern-corpus/refused.tsv`: `pattern<TAB>construct name<TAB>position`, one line per refused
  construct of § 3, with at least one example each.
- The corpus covers every row of § 1 at least twice (a match and a non-match), every row of § 2 on both
  sides of the difference, supplementary characters (`.`, classes, quantifiers, `\u{...}`), and the
  anchoring (`^`, `$`, search anywhere).
- `PortablePatternTest` reads both files: every case of the corpus gives the committed verdict; every
  refused pattern is refused with its name and position.
