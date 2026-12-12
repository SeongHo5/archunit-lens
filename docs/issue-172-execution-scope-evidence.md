# Issue #172: Execution scope evidence

## Decision

A rule's scope is the union of the `@AnalyzeClasses` scopes of the test classes that run it, as ArchUnit 1.4.1's JUnit 5 engine runs them: a test class finds `@AnalyzeClasses` directly or as a runtime-retained meta-annotation, and runs its own `@ArchTest` members, the ones it inherits, and the ones it includes through `@ArchTest ArchTests` fields. ArchUnit Lens computes these execution paths without running ArchUnit or user code; a path it cannot prove adds nothing (`Unknown ∪ P = P`), and a rule without any path that ArchUnit Lens can find is not evaluated, because ArchUnit runs an `@ArchTest` member only from a class with `@AnalyzeClasses`: the Rule Overview lists it as execution path unconfirmed. Test classes are read only from the project's Java sources, so a rule run only by a Kotlin or compiled test class is unconfirmed too.

The cases below were run against real ArchUnit 1.4.1 JARs. The inspection tests in `ExecutionScopeInspectionTest` mirror them; their fixtures under `src/test/testData/executionScope/cases` keep the class and rule names of the rows they come from.

## Setup

- Target classes `ev.target.a.A1` and `ev.target.b.B1`; case c09 puts its two test classes into these packages as well, so they appear in the printed sets of every rule run with `ev.target.a` or `ev.target.b`. Every rule is `Rec.rule(label)`: `classes().should(condition).allowEmptyShould(true)` whose `init` prints `RAN <label> ON [<target classes it was given>]`, so the printed set is the scope ArchUnit imported for that run.
- `ScopeA`/`ScopeB`: `@Retention(RUNTIME) @AnalyzeClasses(packages = "ev.target.a"/"ev.target.b")`. `ScopeAViaScopeA`: `@Retention(RUNTIME) @ScopeA`. `ScopeAClassRetention`: `@Retention(CLASS) @AnalyzeClasses(packages = "ev.target.a")`. `InheritedScopeA`: `ScopeA` plus `@Inherited`. `CycleOne` ↔ `CycleTwo` meta-annotate each other and `CycleTwo` carries `@AnalyzeClasses(packages = "ev.target.b")`; `CycleNoScopeOne` ↔ `CycleNoScopeTwo` carry no scope. `SkipRule`: `@Retention(RUNTIME) @ArchIgnore`. `InheritedSkip`: `SkipRule` plus `@Inherited`, for types only.
- JARs: `archunit`, `archunit-junit5-api`, `archunit-junit5-engine-api`, `archunit-junit5-engine`, `archunit-junit4` 1.4.1; `junit-platform-console-standalone` 1.12.2 (the platform version `archunit-junit5-engine-api` 1.4.1 depends on); `junit` 4.13.2 with `hamcrest-core` 1.3; `slf4j-api`/`slf4j-simple` 2.0.17.

## Rerun

```sh
# lib/ holds the JARs above; each variant is compiled with javac and each package runs in its own launcher call,
# because one class that fails discovery fails the whole engine.
javac -d out/junit5/classes -cp "lib/*" $(find junit5/src -name '*.java')
java -jar lib/junit-platform-console-standalone-1.12.2.jar execute --disable-banner --details=tree \
  --class-path "out/junit5/classes:lib/*" --select-package ev.tests --include-classname=".+" \
  --config=junit.platform.reporting.open.xml.enabled=true --reports-dir=out/junit5/ev.tests.reports
# The same for ev.failing, ev.cycle, and ev.target (the C09 test classes live in the target packages), and for the JUnit 4 variant (packages ev4.tests, ev4.failing) with
# archunit-junit4, junit, and hamcrest-core in place of the JUnit 5 engine JARs. The open-test-report XML gives the
# unique ID and status of every test; grep '^RAN ' in the console output gives what each rule imported.
```

## JUnit 5 engine cases

"A", "B": the rule ran with `ev.target.a` or `ev.target.b`. "Lens" is the effective scope ArchUnit Lens computes; "unconfirmed" marks a rule without an execution path, which is not evaluated.

| Case | Source (compact) | ArchUnit 1.4.1 | Lens |
| --- | --- | --- | --- |
| c01 | `@AnalyzeClasses(a) C01DirectTest { c01_direct }` | A | A (declared) |
| c02a | `@ScopeA C02aMetaTest { c02a_meta }` | A | A |
| c02b | `@ScopeAViaScopeA C02bMetaMetaTest { c02b_meta_meta }` | A | A |
| c02c | `@ScopeAClassRetention C02c… { c02c_class_retention_meta }` | class not run (WARN: no `@AnalyzeClasses`) | no path: unconfirmed, not evaluated |
| c02d | `@CycleOne C02d… { c02d_cycle_with_scope }` | B | B (each annotation type visited once) |
| c02e | `@CycleNoScopeOne C02e… { … }` | class not run | no path: unconfirmed, not evaluated |
| c02f | `@ScopeB @ScopeA C02f… { … }` | B | B (first in declaration order) |
| c02g | `@ScopeB @AnalyzeClasses(a) C02g… { … }` | B | B |
| c03 base | `BaseRules { static, instance, private, method c03_base_*, c03_shadowed }`; `MidRules extends BaseRules`; `@AnalyzeClasses(b) C03aSubTest extends BaseRules { c03_shadowed }`; `@AnalyzeClasses(a) C03bSubViaMidTest extends MidRules` | every `c03_base_*`: A and B; base `c03_shadowed`: A only; sub `c03_shadowed`: B | A ∪ B; base `c03_shadowed`: A; sub: B |
| c03c | `InterfaceRules { c03_interface_rule }`; `@AnalyzeClasses(b) C03cImplementsTest implements InterfaceRules` | B | B |
| c03d–f | `@AnalyzeClasses(a) C03d { c03d_annotated_base_rule }`; `C03e extends C03d`; `@AnalyzeClasses(b) C03f extends C03d` | A (C03d) and B (C03f); C03e not run | A ∪ B; C03e is no test class (`@AnalyzeClasses` is not `@Inherited`) |
| c03g/h | `@InheritedScopeA C03gBase { c03g_inherited_meta_rule }`; `C03h extends C03gBase` | A (C03g), A (C03h), A (C06a below) | A |
| c03i | `@AnalyzeClasses(a) abstract C03i { static c03i_abstract_static }` | A | A |
| c03j | `@AnalyzeClasses(b) interface C03j { c03j_interface_runnable }` | B | B |
| c03k | `@AnalyzeClasses(a) C03kOuterTest { static class C03kInner { c03k_inner_rule } }` | not run (the enclosing class does not run nested members) | no path: unconfirmed, not evaluated |
| c04 lib | `Library { static, instance, method c04_lib_* }`; `@AnalyzeClasses(b) C04bIncludingTest { library = in(Library) … }`; `@AnalyzeClasses(a) C04cOtherIncludingTest { library = in(Library) }` | A and B | A ∪ B (included) |
| c04 base | `LibraryBase { c04_lib_base_rule }`; `DerivedLibrary extends LibraryBase`; C04b `derived_instance = in(DerivedLibrary)` | B | B |
| c04 nested | `OuterLibrary { nested_instance = in(InnerLibrary); c04_outer_lib_rule }`; C04b `outer = in(OuterLibrary)` | `c04_outer_lib_rule`: B | B |
| c04a | `@AnalyzeClasses(a) C04aAnnotatedLibraryTest { c04a_annotated_lib_rule }`; C04b `annotated = in(C04a)` | A and B | A ∪ B (declared and included) |
| c04e/f | `@AnalyzeClasses(a) C04e { first, second = in(InnerLibrary) }`; `IncludingBase { inherited_inclusion = in(InnerLibrary) }`; `@AnalyzeClasses(b) C04f extends IncludingBase` | `c04_inner_lib_rule`: A twice, B twice (C04f and the nested inclusion of C04b) | A ∪ B, one path per run |
| c04d | `C04dUnreachableLibrary { c04d_unreachable_rule }` | not run | no path: unconfirmed, not evaluated |
| c05 | `@AnalyzeClasses(a) C05aTest extends @ArchIgnore IgnoredBase { … }` with the inclusions listed in the next column | ran: `c05_control_rule`, `c05_plain_lib_rule`, `c05_rule_in_ignored_base`; skipped: a member `@ArchIgnore` or `@SkipRule`, an `@ArchIgnore` inclusion field, an included class with `@ArchIgnore` or `@SkipRule`, a nested inclusion field with `@ArchIgnore` | the same: ran rules A, skipped rules left out |
| c05b | `@ArchIgnore @AnalyzeClasses(a) C05b { c05b_rule_in_ignored_runnable }` | skipped | left out |
| c05c/d | `PartlyIgnoredLibrary { c05_partly_ignored_rule }`; `@AnalyzeClasses(a) C05c { library = in(PartlyIgnoredLibrary) }`; `@AnalyzeClasses(b) C05d { @ArchIgnore library = in(PartlyIgnoredLibrary); c05d_control_rule }` | `c05_partly_ignored_rule`: A only; `c05d_control_rule`: B | A; B |
| c06a | `@AnalyzeClasses(b) C06a extends C03gBase { c06a_own_rule }` | A: the inherited `@InheritedScopeA` comes before the own annotation in `Class.getAnnotations()` | A |
| c06b | `InterfaceBase implements BaseInterface { c06_dup }`; `@AnalyzeClasses(a) C06b extends InterfaceBase implements OwnFirstInterface { c06_dup, c06_iface_dup }, OwnSecondInterface { c06_iface_dup }` | `c06_dup` of `BaseInterface`; `c06_iface_dup` of `OwnFirstInterface` | the same (supertype order below) |
| c06c | `LibraryBase { c06_lib_dup }`; `ShadowingLibrary extends LibraryBase { c06_lib_dup }`; `@AnalyzeClasses(b) C06c { library = in(ShadowingLibrary) }` | the subclass field only, once | the same |
| c08a | `@ArchIgnore interface IgnoredInterfaceRules { c08_rule_in_ignored_interface }`; `@AnalyzeClasses(a) C08a implements IgnoredInterfaceRules { c08a_own_rule }` | C08a skipped as a whole | left out |
| c08b | `ExtendsIgnoredInterface extends IgnoredInterfaceRules`; `@AnalyzeClasses(a) C08b implements ExtendsIgnoredInterface { c08b_own_rule }` | C08b skipped | left out |
| c08c | `abstract BaseImplementsIgnoredInterface implements IgnoredInterfaceRules`; `@AnalyzeClasses(a) C08c extends BaseImplementsIgnoredInterface { c08c_own_rule }` | A: `c08c_own_rule` and `c08_rule_in_ignored_interface` (the interface of a superclass is not searched) | A for both |
| c08d | `@InheritedSkip abstract InheritedSkipBase { c08d_rule_in_inherited_skip_base }`; `@AnalyzeClasses(a) C08d extends InheritedSkipBase { c08d_own_rule }` | C08d skipped | left out |
| c08e | `@SkipRule interface MetaIgnoredInterface`; `@AnalyzeClasses(a) C08e implements MetaIgnoredInterface { c08e_own_rule }` | C08e skipped | left out |
| c08f/g | `LibraryImplementsIgnoredInterface implements ExtendsIgnoredInterface { c08f_lib_rule }`; `LibraryExtendsInheritedSkipBase extends InheritedSkipBase { c08g_lib_rule }`; `@AnalyzeClasses(b) C08f { implementing = in(LibraryImplementsIgnoredInterface); extending = in(LibraryExtendsInheritedSkipBase); c08f_control_rule }` | both included classes skipped; `c08f_control_rule`: B | `c08f_lib_rule`, `c08g_lib_rule` left out; `c08f_control_rule`: B |
| c09 | `InheritedRules { c09_inherited_rule }`, `IncludedRules { c09_included_rule }`; `@AnalyzeClasses ev.target.a.C09a extends InheritedRules { included = in(IncludedRules) }` and the same `ev.target.b.C09b` | each rule: A (with C09a) and B (with C09b) | A ∪ B: an empty `packages` is the package of the test class that runs the rule |
| c07 | `@AnalyzeClasses(a) C07 { cycle = in(CycleA); c07_control }`; `CycleA { next = in(CycleB); c07_rule_in_cycle_a }`; `CycleB { back = in(CycleA) }` | engine discovery fails (`StackOverflowError`); nothing in the package runs | `c07_control`: A; rules under the cyclic inclusion: path with unknown scope, so metadata-only unless another path proves a scope |
| c03l | `@AnalyzeClasses(a) abstract C03l { instance rule }` | engine discovery fails (`InstantiationException`) | not modeled: A |
| c10 | `C10Unreferenced { c10_unreferenced_* }`; `abstract C10AbstractBase { c10_abstract_base_rule }`; `C10UnrunIncluder { library = in(C10IncludedLibrary) }`; `C10CycleOne { next = in(C10CycleTwo); c10_cycle_rule }` ↔ `C10CycleTwo { back = in(C10CycleOne) }`; `@AnalyzeClasses(a) C10ControlTest { c10_control_* }` | from the engine sources, not rerun: no class with `@AnalyzeClasses` reaches the rules, so none runs (`ArchUnitTestDescriptor` 74-82); `c10_control_*`: A | unconfirmed, not evaluated, also the `ArchTests` fields; `c10_control_*`: A |
| duplicate name | `@AnalyzeClasses(a) com.x.ArchitectureTest { dup_rule }` in one module and `@AnalyzeClasses(b) com.x.ArchitectureTest { dup_rule }` in another | from the class loading model, not rerun: each module's test run loads its own class, so each `dup_rule` runs with its own scope | each declaration keeps the paths of its own file: A for the first, B for the second; a declaration that no class runs is unconfirmed even when the other runs; a shared rule class that both run gets A ∪ B |
| compiled hiding | a JAR's `CompiledBase { hidden_rule }`; `CompiledMid extends CompiledBase`; `interface HidingRules { hidden_rule; visible_rule }`; `@AnalyzeClasses(a) HidingTest extends CompiledMid implements HidingRules`; `@AnalyzeClasses(b) InterfaceOnlyTest implements HidingRules` | from `ReflectionUtils` 43-71, not rerun: the superclass chain comes before the interfaces, so `CompiledBase.hidden_rule` hides the interface member for HidingTest | `HidingRules.hidden_rule`: B; `visible_rule`: A ∪ B |

## JUnit 4 runner cases

The JUnit 4 runner (`@RunWith(ArchUnitRunner.class)`) agrees with the engine on meta-annotations, superclass rules, shadowing, and inclusion, and differs in four ways:

| Case | ArchUnit 1.4.1 (JUnit 4) | Lens |
| --- | --- | --- |
| `d_interface_rule`: interface rule of a `@RunWith(ArchUnitRunner.class)` test class | not run | not counted for that class |
| `d_meta_ignored_rule`, `d_rule_in_meta_ignored_lib`: `@ArchIgnore` only as a meta-annotation | run | left out, as the JUnit 5 engine does |
| `d_rule_in_ignored_base`: `@ArchIgnore` on the superclass | run | run (the same as JUnit 5) |
| `d03a_own_rule`, `d03d_own_rule`, `d03f_lib_rule`, `d03g_lib_rule`: the c08 classes with `@RunWith(ArchUnitRunner.class)`, `@ArchIgnore` on an interface or carried by an `@Inherited` annotation of a superclass | run | left out, as the JUnit 5 engine does |
| D01g/D02: `@RunWith` without a reachable `@AnalyzeClasses` | `initializationError` | not a test class |

## Engine source references

Paths are relative to the `archunit-junit5-engine` 1.4.1 sources, package `com.tngtech.archunit.junit.internal`.

- `ArchUnitTestEngine` 119-124, 183-185, 196-203: a candidate class is any class with an `@ArchTest` member, its own or inherited; abstract classes and interfaces are not filtered out.
- `ArchUnitTestDescriptor` 74-82: a class without `@AnalyzeClasses` is logged and skipped; 294-296: the scope is `findAnnotation(testClass, AnalyzeClasses.class)` of the class that runs, also for included members.
- `ReflectionUtils` 147-165: `tryFindAnnotation` searches `clazz.getAnnotations()` depth-first with a visited set; only runtime-retained annotations are visible to it.
- `ReflectionUtils` 43-71: `getAllFields`/`getAllMethods` walk the type, its superclass chain with each superclass's interfaces, then its own interfaces in declaration order, each type once.
- `ArchUnitTestDescriptor` 93-96, 112-135, 214-251, 282-288: `@ArchTest` members, `ArchTests` fields, and the members of the included class collected with `getAllFields`; `ElementResolver` 59-76, 133-150: member IDs are `field:<name>` and `method:<name>` (no parameter types), and the first member with an ID wins, which hides later same-kind, same-name members.
- `AbstractArchUnitTestDescriptor` 45-54: `@ArchIgnore` is looked up with JUnit's `AnnotationSupport.findAnnotation` on the test class, the inclusion field, the included class, and the member. On a class, `findAnnotation` (`junit-platform-commons` 1.12.2 `AnnotationUtils` 134-206) searches the class's own annotations and their meta-annotations, then its interfaces transitively, then the superclass only for an `@Inherited` annotation type, which `@ArchIgnore` is not, and last the meta-annotations of `getAnnotations()`, which include the `@Inherited` annotations of superclasses. `@ArchIgnore` written on a superclass, or on an interface of a superclass, therefore has no effect, while `@ArchIgnore` on an interface of the class, or carried by an `@Inherited` annotation of a superclass, skips the class.
- `archunit-junit4` `ArchUnitRunnerInternal` 93-105: JUnit 4's `TestClass` collects fields of superclasses only, not interfaces; `ArchRuleDeclaration` 60-63: `@ArchIgnore` through `getAnnotation` on the class and the member only, without meta-annotations or interfaces.
- `com.tngtech.archunit.junit.AnalyzeClasses` 47-51: `@Target(TYPE) @Retention(RUNTIME)`, not `@Inherited`.

## What ArchUnit Lens does not prove

| Situation | Lens | Overview |
| --- | --- | --- |
| An annotation of the class that cannot be followed (its retention, or a meta-annotation searched before `@AnalyzeClasses`, does not resolve), followed by another annotation of the class that leads to `@AnalyzeClasses` | the path has an unknown scope | `Run by: <class> (…), scope: unresolved or unsupported import scope` |
| The same annotation without a later annotation of the class that leads to `@AnalyzeClasses` | the class is not treated as a test class and adds no path; without another path the rule is execution path unconfirmed | no line for that class |
| `@AnalyzeClasses` attributes that cannot be read (as before) | the path has an unknown scope | the same |
| An inclusion whose argument is not a class literal of a resolvable class | no path through it | the inclusion entry: "whose included class could not be resolved" |
| A cyclic inclusion route | every path below the top-level field has an unknown scope | `scope: not counted, the inclusion route has a cycle` |
| Every path unknown | the rule is metadata-only, as before | each path line |
| No path | not evaluated, no warnings; the rule lint still checks it | `Status: execution path unconfirmed`, `Run by: no test class found that runs this member`, in the group of rules that no test class runs |

Limits that are documented rather than modeled: a test class in a JUnit 4 project without `@RunWith` is evaluated as a JUnit 5 one; a meta-annotated `@ArchIgnore`, or one found through an interface or an `@Inherited` annotation of a superclass, is honored although the JUnit 4 runner ignores it; engine-wide discovery failures (c03l, c07) are not modeled; a subclass that is a test class only through an `@Inherited` meta-annotation and declares no `@ArchTest` member is not found, which matters when that annotation has empty `packages`, whose scope is the subclass's own package, and when no other class runs the rules, which then stay execution path unconfirmed.
