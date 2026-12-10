# Issue 88 constant field-access evidence

Exact `noClasses().should().accessField(Owner.class, "field")` warnings exclude reads of Java constant variables. A field is a constant variable only if it is `final`, not an enum constant, and of primitive or `String` type; `PsiField.computeConstantValue()` then proves the initializer has a compile-time value (it also answers for enum constants, so it is not sufficient alone; see issue #137). `case` labels and annotation attribute values are not evaluated as accesses. `PsiUtil.isAccessedForWriting()` keeps explicit writes, and `PsiUtil.isAccessedForWriting()` keeps explicit writes. This uses PSI only; the plugin does not compile or execute project code or load ArchUnit.

[JLS 4.12.4](https://docs.oracle.com/javase/specs/jls/se21/html/jls-4.html#jls-4.12.4) defines constant variables as final primitive or String variables initialized with a constant expression. [JLS 13.1](https://docs.oracle.com/javase/specs/jls/se21/html/jls-13.html#jls-13.1) requires constant references to resolve to their values at compilation. This also covers non-static constant reads. Their instance initializer still writes the field during construction.

## Shared Java fixtures and independent oracle

`src/test/testData/archunitOracle/scenarios/constantFieldAccess/primitiveAndStringConstants` supplies the same Java inputs to the IntelliJ inspection fixtures and to the ArchUnit oracle. Since issue #143 the oracle is part of the build: `./gradlew test` compiles the scenario with javac, evaluates its exact field bans with ArchUnit 1.4.1 on the isolated `oracle` source set, and `ArchUnitOracleDifferentialTest` compares the verdict of every rule and class with the Lens warnings. ArchUnit stays off the plugin compile and runtime classpaths.

The table records what the manually compiled oracle of issue #88 (`ConstantFieldAccessOracle`, replaced by the scenario) observed. The rule verdicts are now checked on every build. The access counts are not part of a per-class verdict; `javap -c -p` on the compiled fixtures shows them.

| Fixture | ArchUnit 1.4.1 compiled oracle | Lens warning expectation |
| --- | --- | --- |
| `ConstantReads` | No field accesses; all 11 exact field bans pass | No warning for all primitive types, String, transitive constant expressions, static imports, fully qualified and instance-qualified reads |
| `RealReads` | Eight GET accesses; six exact field bans fail | Eight matching highlights for method-initialized static final primitive/String, object-valued fields initialized with a String literal, mutable, and blank-final fields, including static imports |
| `FieldWrites` | Three SET and two GET accesses; mutable field ban fails | Three highlights for simple assignment, compound assignment, and increment |
| `Constants` | Static and constructor blank-final assignments remain SET accesses | Both explicit initialization assignments remain highlighted |

The oracle also reports the declaration initializers of `Constants` as SET accesses that violate their exact field bans: the instance constant `INSTANCE` and the nonconstant static fields `RUNTIME`, `RUNTIME_TEXT`, `OBJECT`, and `MUTABLE`. Lens already scans reference expressions rather than synthesizing accesses from declaration initializers; such implicit declaration writes remain outside this fix and are listed in `src/test/testData/archunitOracle/known-differences.txt`. Removing inlined reads must not be mistaken for adding support for those implicit writes.

## Regression commands

```sh
./gradlew test --tests '*ArchUnitLensInspectionTest.testExactFieldAccess*' --no-daemon --max-workers=2
./gradlew ktlintCheck test check --no-daemon --max-workers=2
```

Validation uses Temurin JDK 21.0.11. The regression fixture tests inspect both diagnostic counts/ranges and resolved constant-access results. Existing exact owner/signature and resolution-count fixtures remain part of the full suite.
