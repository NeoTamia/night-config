# Comment round-trip corpus

Every case exists as a pair of files, per format (`yaml`, `toml`):

- `case.<ext>`: the input text, read by the parser;
- `case.expected.<ext>`: the text expected after reading `case.<ext>` and writing it back.

A case that the format cannot carry as written lists its differences at the top of its expected
file, with lines prefixed by `#| `. `CommentCorpus.expected` removes them before comparing.

Read the files with `re.neotamia.sharedtests.CommentCorpus`: `input(case, extension)` and
`expected(case, extension)`.

Two cases are driven by the test rather than by their input file, because the format cannot state the
layout they write: the test reads the input, changes the configuration, then writes.

- `lists-changed` removes one item of the list and appends another;
- `list-positions` sets "after the key" and "before the value" on an entry whose value is a block
  sequence. A YAML file cannot carry those two positions: a comment line placed between `items:` and
  the first `- ` is read back on item 0. The writer folds them above the key instead, and the expected
  file shows that form.

Both are only checked for stability: writing their expected file gives it back unchanged.

A comment written by hand between `items:` and the first `- ` stays the comment of item 0. The writer
then uses the engine layout, `- # …` with the value on the next line; `lists.yaml` is that case.
