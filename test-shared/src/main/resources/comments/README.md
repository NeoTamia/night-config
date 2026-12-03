# Comment round-trip corpus

Every case exists as a pair of files, per format (`yaml`, `toml`):

- `case.<ext>`: the input text, read by the parser;
- `case.expected.<ext>`: the text expected after reading `case.<ext>` and writing it back.

A case that the format cannot carry as written lists its differences at the top of its expected
file, with lines prefixed by `#| `. `CommentCorpus.expected` removes them before comparing.

Read the files with `re.neotamia.sharedtests.CommentCorpus`: `input(case, extension)` and
`expected(case, extension)`.
