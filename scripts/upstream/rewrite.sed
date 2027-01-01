# Rewriting rules applied to an upstream patch before it is ported to this fork.
# They adapt the upstream package names and multi-release source sets to the fork's layout.
# Usage: git format-patch -1 --stdout <sha> | sed -f scripts/upstream/rewrite.sed

# 1. Package and source paths: com/electronwill/nightconfig -> re/neotamia/nightconfig
s|com/electronwill/nightconfig|re/neotamia/nightconfig|g

# 2. Package and import statements: com.electronwill.nightconfig -> re.neotamia.nightconfig
s|com\.electronwill\.nightconfig|re.neotamia.nightconfig|g

# 3. The shared test helpers of the test-shared module: com/electronwill/sharedtests -> re/neotamia/sharedtests
s|com/electronwill/sharedtests|re/neotamia/sharedtests|g
s|com\.electronwill\.sharedtests|re.neotamia.sharedtests|g

# 4. Main source set of the multi-release jar: src/main/java17/ -> src/main/java/
s|src/main/java17/|src/main/java/|g

# 5. Test source sets of the multi-release jar: src/test/java11/ and src/test/java17/ -> src/test/java/
s|src/test/java1[17]/|src/test/java/|g
