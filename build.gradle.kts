@file:Suppress("UnstableApiUsage")

import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.jetbrains.intellij.platform.gradle.TestFrameworkType
import org.jetbrains.intellij.platform.gradle.performanceTest.ProfilerName
import org.jetbrains.intellij.platform.gradle.tasks.ComposedJarTask
import org.jetbrains.intellij.platform.gradle.tasks.PublishPluginTask
import org.jetbrains.intellij.platform.gradle.tasks.SignPluginTask
import org.jetbrains.intellij.platform.gradle.tasks.TestIdePerformanceTask
import org.jetbrains.intellij.platform.gradle.tasks.VerifyPluginTask
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import java.util.zip.ZipFile

plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.intellij.platform")
    id("org.jetbrains.changelog")
    id("org.jlleitschuh.gradle.ktlint")
}

/** The JDK the plugin builds with, which is also the javac of the oracle baseline. */
val pluginJavaVersion = 21

kotlin {
    jvmToolchain(pluginJavaVersion)

    compilerOptions {
        // The plugin ships without a Kotlin stdlib (kotlin.stdlib.default.dependency = false) and runs on the one
        // bundled with the IDE. Keep the API version at the stdlib of the lowest supported platform (IntelliJ IDEA
        // 2025.3 bundles kotlin-stdlib 2.2.20) and raise it only together with the intellijIdea(...) target below.
        apiVersion = KotlinVersion.KOTLIN_2_2
    }
}

// Issue #291: with the configuration cache, the Kotlin compile tasks get no classpath snapshot for the directories on
// their classpath, such as build/classes/kotlin/main for compileTestKotlin. The IntelliJ Platform Gradle Plugin
// registers the artifact type "directory" with attributes of its own, the configuration cache keeps the snapshot
// transform only for that attribute set, and a classpath directory, which carries the artifact type alone, then
// matches nothing and is dropped. Without this input, a change of the main classes left the build cache key and the
// up-to-date check of compileTestKotlin unchanged. ClasspathNormalizer hashes the full class files, so a changed
// inline function body or const value also counts; the ABI-only CompileClasspathNormalizer would miss both.
tasks.withType<KotlinCompile>().configureEach {
    inputs.files(libraries.filter { it.isDirectory })
        .withPropertyName("classpathDirectories")
        .withNormalizer(ClasspathNormalizer::class)
}

val archUnitReferenceSources: NamedDomainObjectProvider<Configuration> = configurations.register("archUnitReferenceSources") {
    description = "ArchUnit source JAR for local DSL reference only; not used on plugin compile/runtime classpaths."
    isCanBeConsumed = false
    isCanBeResolved = true
    isTransitive = false
}
// Selects the version that compareArchUnitDsl compares with the reference version; the latest stable release when absent.
val archUnitComparedVersion = providers.gradleProperty("archUnitCompareVersion")
val archUnitDslPinned: NamedDomainObjectProvider<Configuration> = configurations.register("archUnitDslPinned") {
    description = "ArchUnit JAR of the reference version, read by compareArchUnitDsl only."
    isCanBeConsumed = false
    isTransitive = false
}
val archUnitDslCompared: NamedDomainObjectProvider<Configuration> = configurations.register("archUnitDslCompared") {
    description = "ArchUnit JAR that compareArchUnitDsl compares with the reference version; read by that task only."
    isCanBeConsumed = false
    isTransitive = false
    if (!archUnitComparedVersion.isPresent) {
        resolutionStrategy.componentSelection.all {
            if (!Regex("""\d+(\.\d+)*""").matches(candidate.version)) reject("not a stable release")
        }
    }
}

/**
 * The ArchUnit release whose verdicts the oracle records next to those of the reference version, so that the verdicts
 * that change with the ArchUnit version are pinned in archunit-version-dependent.txt (#142). It is the newest ArchUnit
 * that VersionBehaviorTable knows, which a test checks; raise the two together. It is not the reference version.
 */
val archUnitOracleComparedVersion = "1.5.1"
val archUnitOracleCompared: NamedDomainObjectProvider<Configuration> = configurations.register("archUnitOracleCompared") {
    description = "ArchUnit $archUnitOracleComparedVersion for the oracle run that pins the verdicts that depend on the " +
        "ArchUnit version; read by that run, and by the tests as a PSI library root only."
    isCanBeConsumed = false
}

/**
 * Pure-JVM source set that runs real ArchUnit as the oracle of the differential tests. Its configurations
 * extend nothing from the plugin, so ArchUnit and SLF4J stay off every plugin and IntelliJ test classpath, and
 * its resources leave out the plugin descriptor.
 */
val oracle: SourceSet = sourceSets.create("oracle")

/** Unit tests of the oracle programs that run without ArchUnit, the IntelliJ Platform, and the network. */
val oracleTest: SourceSet = sourceSets.create("oracleTest")

/**
 * Classes that run only inside an IDE that a test task starts: the testIdePerformance smoke and the testIdeScenarios
 * scenarios run them through %runClassInPlugin. They are compiled against the plugin, including its internal
 * declarations, and never packaged into it.
 */
val performanceSmoke: SourceSet = sourceSets.create("performanceSmoke")

kotlin.target.compilations.named(performanceSmoke.name) {
    associateWith(kotlin.target.compilations.getByName(SourceSet.MAIN_SOURCE_SET_NAME))
}

// The association copies the dependencies declared in the main configurations, not the IntelliJ Platform that
// compileOnly extends from. The IDE provides the platform and the Kotlin stdlib at run time.
configurations.named(performanceSmoke.compileOnlyConfigurationName) {
    extendsFrom(configurations.compileOnly.get())
}

// The IntelliJ Platform Gradle Plugin resolves the IDE into class path JARs through artifact transforms that the
// intellijPlatform* attributes select, and it sets them on the main and test classpaths only.
configurations.named(performanceSmoke.compileClasspathConfigurationName) {
    val mainAttributes = configurations.compileClasspath.get().attributes
    mainAttributes.keySet().filter { it.name.startsWith("intellijPlatform") }.forEach { key ->
        @Suppress("UNCHECKED_CAST")
        attributes.attribute(key as Attribute<Any>, mainAttributes.getAttribute(key)!!)
    }
}

listOf(oracle, oracleTest, performanceSmoke).forEach { sourceSet ->
    tasks.named<ProcessResources>(sourceSet.processResourcesTaskName) {
        // The IntelliJ Platform Gradle Plugin copies the patched plugin.xml into META-INF of every ProcessResources
        // task. Exclude patterns match source paths, and that copy has the source path plugin.xml.
        exclude("**/plugin.xml")
    }
}

dependencies {
    archUnitReferenceSources(variantOf(libs.archunit) { classifier("sources") })
    // Brings the SLF4J API transitively; approved for the oracle source set only (issue #143).
    "oracleImplementation"(libs.archunit)
    "oracleTestImplementation"(oracle.output)
    "oracleTestImplementation"(libs.junit)

    archUnitDslPinned(libs.archunit)
    archUnitOracleCompared("${libs.archunit.get().module}:$archUnitOracleComparedVersion")
    archUnitDslCompared("${libs.archunit.get().module}:${archUnitComparedVersion.getOrElse("+")}")

    testImplementation(libs.junit)

    // IntelliJ Platform Gradle Plugin Dependencies Extension - read more: https://plugins.jetbrains.com/docs/intellij/tools-intellij-platform-gradle-plugin-dependencies-extension.html
    intellijPlatform {
        // The compile target; the since-build of the plugin is derived from it. -PplatformVersion=<version> replaces it
        // to run the tests on another IntelliJ IDEA release. Such a build is for tests only: signPlugin and
        // publishPlugin below refuse it.
        intellijIdea(providers.gradleProperty("platformVersion").orElse("2025.3.6.3"))
        bundledPlugin("com.intellij.java")
        javaCompiler()
        testFramework(TestFrameworkType.Platform)
    }
}

intellijPlatform {
    pluginVerification {
        // The gate of docs/compatibility-policy.md. DEPRECATED_API_USAGES stays out: the policy allows a deprecated
        // call while the since-build release line has no replacement. NOT_DYNAMIC fails when Plugin Verifier says the
        // plugin probably cannot be enabled or disabled without an IDE restart; Plugin Verifier prints that verdict to
        // its console output only, and the task reads it from there.
        failureLevel = listOf(
            VerifyPluginTask.FailureLevel.COMPATIBILITY_PROBLEMS,
            VerifyPluginTask.FailureLevel.INTERNAL_API_USAGES,
            VerifyPluginTask.FailureLevel.OVERRIDE_ONLY_API_USAGES,
            VerifyPluginTask.FailureLevel.NON_EXTENDABLE_API_USAGES,
            VerifyPluginTask.FailureLevel.SCHEDULED_FOR_REMOVAL_API_USAGES,
            VerifyPluginTask.FailureLevel.EXPERIMENTAL_API_USAGES,
            VerifyPluginTask.FailureLevel.NOT_DYNAMIC,
        )
        ides {
            recommended()
        }
    }
}

/**
 * Unpacks selected ArchUnit source files for local DSL analysis without adding
 * ArchUnit to the plugin compile or runtime classpaths.
 */
tasks.register<Copy>("unpackArchUnitReferenceSources") {
    group = "documentation"
    description = "Unpack ArchUnit source reference into build/reference-sources/archunit/<version>."

    from({ archUnitReferenceSources.get().files.map { zipTree(it) } })
    include(
        "com/tngtech/archunit/lang/syntax/**",
        "com/tngtech/archunit/lang/conditions/**",
        "com/tngtech/archunit/lang/ArchRule*.java",
    )
    into(layout.buildDirectory.dir("reference-sources/archunit/${libs.versions.archunit.get()}"))
}

tasks.register<JavaExec>("compareArchUnitDsl") {
    group = "verification"
    description = "Compare the public DSL surface of the ArchUnit reference version with -ParchUnitCompareVersion=<version> " +
        "or the latest stable release in build/reports/archunit-dsl/comparison.md."

    val pinnedJar: FileCollection = files(archUnitDslPinned)
    val comparedJar: FileCollection = files(archUnitDslCompared)
    val report = layout.buildDirectory.file("reports/archunit-dsl/comparison.md")
    // The classes alone: the resources of the oracle source set depend on the patched plugin.xml, which would make
    // the task download the IntelliJ Platform.
    classpath = files(oracle.java.classesDirectory)
    mainClass = "io.github.archunitlens.oracle.ArchUnitDslSurface"
    inputs.files(pinnedJar).withPropertyName("pinnedJar").withPathSensitivity(PathSensitivity.NONE)
    inputs.files(comparedJar).withPropertyName("comparedJar").withPathSensitivity(PathSensitivity.NONE)
    outputs.file(report).withPropertyName("report")
    argumentProviders.add(
        CommandLineArgumentProvider { listOf(pinnedJar.singleFile.path, comparedJar.singleFile.path, report.get().asFile.path) },
    )
}

val oracleTestTask = tasks.register<Test>("oracleTest") {
    group = "verification"
    description = "Run the unit tests of the oracle programs."
    testClassesDirs = oracleTest.output.classesDirs
    classpath = oracleTest.runtimeClasspath
}

val archUnitOracleCorpus = layout.projectDirectory.dir("src/test/testData/archunitOracle")

/** The javac versions the oracle compiles the corpus with. The first is the baseline of the differential test. */
val archUnitOracleJavacVersions = listOf(pluginJavaVersion, 17, 25)
val archUnitOracleBaselineJavacVersion = archUnitOracleJavacVersions.first()

tasks.named<JavaCompile>(oracle.compileJavaTaskName) {
    // The oracle must start on the oldest javac of the matrix.
    options.release = archUnitOracleJavacVersions.min()
    // RuleLintSuggestions relies on it: a predicate chain whose `.and(...)` resolves to the static DescribedPredicate.and
    // compiles but drops the predicates before it.
    options.compilerArgs.addAll(listOf("-Xlint:static", "-Werror"))
}

/**
 * Compiles every corpus scenario with the javac of the JDK that runs the task and records the verdicts of real
 * ArchUnit, which the differential test in the `test` task compares with the warnings ArchUnit Lens reports.
 * The javac version of the baseline is the one the plugin builds with; the other versions pin the verdicts
 * that depend on the compiler (issue #144).
 */
val archUnitOracleVerdictTasks: Map<Int, TaskProvider<JavaExec>> = archUnitOracleJavacVersions.associateWith { javacVersion ->
    val baseline = javacVersion == archUnitOracleBaselineJavacVersion
    val outputDirectory = if (baseline) "archunit-oracle" else "archunit-oracle/javac$javacVersion"
    tasks.register<JavaExec>(if (baseline) "generateArchUnitOracleVerdicts" else "generateArchUnitOracleVerdictsJavac$javacVersion") {
        group = "verification"
        description = "Record real ArchUnit verdicts for the oracle corpus compiled with javac $javacVersion in " +
            "build/$outputDirectory/verdicts.tsv."

        val corpus = archUnitOracleCorpus
        val verdicts = layout.buildDirectory.file("$outputDirectory/verdicts.tsv")
        val workDirectory = temporaryDir
        classpath = oracle.runtimeClasspath
        mainClass = "io.github.archunitlens.oracle.ArchUnitOracle"
        javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(javacVersion) }
        // The oracle needs no log output; this silences the notice about the absent SLF4J binding.
        systemProperty("slf4j.internal.verbosity", "ERROR")
        inputs.dir(corpus).withPropertyName("corpus").withPathSensitivity(PathSensitivity.RELATIVE)
        outputs.file(verdicts).withPropertyName("verdicts")
        argumentProviders.add(
            CommandLineArgumentProvider { listOf(corpus.asFile.path, verdicts.get().asFile.path, workDirectory.path) },
        )
    }
}

/**
 * Records the verdicts of ArchUnit [archUnitOracleComparedVersion] for the corpus compiled with the baseline javac. The
 * oracle program is compiled against the reference version and runs on this one.
 */
val archUnitOracleComparedVerdictTask = tasks.register<JavaExec>("generateArchUnitOracleVerdictsComparedArchUnit") {
    group = "verification"
    description = "Record ArchUnit $archUnitOracleComparedVersion verdicts for the oracle corpus compiled with javac " +
        "$archUnitOracleBaselineJavacVersion in build/archunit-oracle/archunit$archUnitOracleComparedVersion/verdicts.tsv."

    val corpus = archUnitOracleCorpus
    val verdicts = layout.buildDirectory.file("archunit-oracle/archunit$archUnitOracleComparedVersion/verdicts.tsv")
    val workDirectory = temporaryDir
    classpath = files(oracle.output.classesDirs, archUnitOracleCompared)
    mainClass = "io.github.archunitlens.oracle.ArchUnitOracle"
    javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(archUnitOracleBaselineJavacVersion) }
    systemProperty("slf4j.internal.verbosity", "ERROR")
    inputs.dir(corpus).withPropertyName("corpus").withPathSensitivity(PathSensitivity.RELATIVE)
    outputs.file(verdicts).withPropertyName("verdicts")
    argumentProviders.add(
        CommandLineArgumentProvider { listOf(corpus.asFile.path, verdicts.get().asFile.path, workDirectory.path) },
    )
}

/** Hands the generated oracle verdicts to the test JVM as declared, relocatable task inputs. */
class ArchUnitOracleVerdicts(
    @get:Internal
    val verdictsByJavacVersion: Map<Int, Provider<File>>,
    @get:Internal
    val baselineVersion: Int,
    private val verdictFiles: ConfigurableFileCollection,
) : CommandLineArgumentProvider {
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    val verdicts: FileCollection get() = verdictFiles

    override fun asArguments(): Iterable<String> = listOf(
        "-Darchunitlens.oracle.verdicts=${verdictsByJavacVersion.getValue(baselineVersion).get().path}",
    ) + verdictsByJavacVersion.map { (version, file) -> "-Darchunitlens.oracle.verdicts.javac$version=${file.get().path}" }
}

/**
 * Hands the ArchUnit JAR that the oracle configuration already resolves to the test JVM as a declared, relocatable
 * task input. The real-library fixtures attach it as a PSI library root; it never reaches the test JVM classpath.
 */
class ArchUnitOracleLibrary(
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    val archUnitJar: FileCollection,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> = listOf("-Darchunitlens.oracle.archunitJar=${archUnitJar.singleFile.path}")
}

/**
 * Hands the verdicts and the JAR of ArchUnit [archUnitOracleComparedVersion] to the test JVM as declared, relocatable task
 * inputs. Like the reference JAR, the compared JAR is attached as a PSI library root only.
 */
class ArchUnitOracleComparedRun(
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    val verdicts: FileCollection,
    @get:InputFiles
    @get:PathSensitive(PathSensitivity.NONE)
    val archUnitJar: FileCollection,
) : CommandLineArgumentProvider {
    override fun asArguments(): Iterable<String> = listOf(
        "-Darchunitlens.oracle.verdicts.comparedArchUnit=${verdicts.singleFile.path}",
        "-Darchunitlens.oracle.comparedArchUnitJar=${archUnitJar.singleFile.path}",
    )
}

tasks.test {
    // Tests read fixtures by relative path at run time, so edits must invalidate the up-to-date and build cache checks.
    inputs.dir("src/test/testData").withPropertyName("testFixtures").withPathSensitivity(PathSensitivity.RELATIVE)
    inputs.dir(archUnitOracleCorpus).withPropertyName("archUnitOracleCorpus").withPathSensitivity(PathSensitivity.RELATIVE)
    // CitedDslNameTest reads these documents, and DslSupportAppendixTest the first one, by relative path.
    inputs.files(
        "docs/rule-support-matrix.md",
        "README.md",
        "README.ko.md",
        "src/main/resources/inspectionDescriptions/ArchUnitLens.html",
        "src/main/resources/inspectionDescriptions/ArchUnitLens_ko.html",
    ).withPropertyName("citedDslDocuments").withPathSensitivity(PathSensitivity.RELATIVE)
    // IdeScenarioExpectationTest reads the scenario classes, their script, and the files of their project.
    inputs.files(
        fileTree("src/performanceSmoke/kotlin/io/github/archunitlens/performance/scenarios"),
        fileTree("src/test/ide-scenarios") { exclude("README.md") },
    ).withPropertyName("ideScenarioExpectations").withPathSensitivity(PathSensitivity.RELATIVE)
    val verdictFiles = archUnitOracleVerdictTasks.mapValues { (_, task) -> task.map { it.outputs.files.singleFile } }
    jvmArgumentProviders.add(
        ArchUnitOracleVerdicts(verdictFiles, archUnitOracleBaselineJavacVersion, objects.fileCollection().from(verdictFiles.values)),
    )
    val archUnitGroup = libs.archunit.get().module.group
    val archUnitName = libs.archunit.get().module.name
    val archUnitJar = configurations.named(oracle.runtimeClasspathConfigurationName).map { oracleRuntime ->
        oracleRuntime.incoming.artifactView {
            componentFilter { id -> id is ModuleComponentIdentifier && id.group == archUnitGroup && id.module == archUnitName }
        }.files
    }
    jvmArgumentProviders.add(ArchUnitOracleLibrary(objects.fileCollection().from(archUnitJar)))
    val comparedArchUnitJar = archUnitOracleCompared.map { compared ->
        compared.incoming.artifactView {
            componentFilter { id -> id is ModuleComponentIdentifier && id.group == archUnitGroup && id.module == archUnitName }
        }.files
    }
    jvmArgumentProviders.add(
        ArchUnitOracleComparedRun(
            objects.fileCollection().from(archUnitOracleComparedVerdictTask.map { it.outputs.files.singleFile }),
            objects.fileCollection().from(comparedArchUnitJar),
        ),
    )
}

/**
 * Guards the condition under which the oracle dependencies were approved: ArchUnit and SLF4J are resolved
 * for the `oracle` source set and the compared ArchUnit run only and never for a plugin or IntelliJ test classpath.
 */
val verifyArchUnitOracleIsolation = tasks.register("verifyArchUnitOracleIsolation") {
    group = "verification"
    description = "Fail when ArchUnit or SLF4J reaches a plugin compile, runtime, or test classpath."

    val oracleOnlyGroups = setOf(libs.archunit.get().module.group, "org.slf4j")
    val archUnitJarName = Regex("""${Regex.escape(libs.archunit.get().module.name)}-\d.*\.jar""")
    val pluginClasspaths = listOf("compileClasspath", "runtimeClasspath", "testCompileClasspath", "testRuntimeClasspath")
        .associateWith { name -> configurations.named(name).flatMap { it.incoming.resolutionResult.rootComponent } }
    // Files added to a source set or test task classpath directly never show up in a dependency graph, so they
    // are compared too.
    val oracleFiles: FileCollection = oracle.runtimeClasspath + files(archUnitOracleCompared)
    val pluginFiles: FileCollection = files(
        sourceSets.main.map { it.compileClasspath + it.runtimeClasspath },
        sourceSets.test.map { it.compileClasspath + it.runtimeClasspath },
    )
    // The test task classpath is compared by path only and is not declared as an input: the IntelliJ Platform
    // Gradle Plugin puts the test sandbox on it without a dependency on the task that prepares the sandbox. A plain
    // provider reads it, because a value mapped from the task provider counts as an output of the test task.
    val testTask = tasks.test
    val testTaskFiles: FileCollection = files(providers.provider { testTask.get().classpath })
    inputs.files(oracleFiles).withPropertyName("oracleFiles")
    inputs.files(pluginFiles).withPropertyName("pluginFiles")
    doLast {
        val leakedFiles = (pluginFiles.files + testTaskFiles.files).intersect(oracleFiles.files)
        check(leakedFiles.isEmpty()) {
            "Oracle classpath entries must stay off the plugin and test source set classpaths and the test task " +
                "classpath: ${leakedFiles.map { it.name }}"
        }
        // compareArchUnitDsl resolves an ArchUnit version that is not on the oracle classpath. Its JAR is recognized by
        // name, because resolving the latest release here would make check depend on the network.
        val archUnitJars = (pluginFiles.files + testTaskFiles.files).filter { archUnitJarName.matches(it.name) }
        check(archUnitJars.isEmpty()) {
            "ArchUnit JARs must stay off the plugin and test classpaths: ${archUnitJars.map { it.name }}"
        }
        pluginClasspaths.forEach { (name, root) ->
            val pending = ArrayDeque(listOf(root.get()))
            val seen = mutableSetOf<ResolvedComponentResult>()
            while (pending.isNotEmpty()) {
                val component = pending.removeFirst()
                if (!seen.add(component)) continue
                check(component.moduleVersion?.group !in oracleOnlyGroups) {
                    "${component.id} must stay on the oracle source set classpath, but it is resolved for $name."
                }
                component.dependencies.filterIsInstance<ResolvedDependencyResult>().forEach { pending += it.selected }
            }
        }
    }
}

/**
 * Keeps the classes of the performanceSmoke source set, which run only in an IDE that a test task starts, out of the
 * plugin JAR, which prepareSandbox copies unchanged into the lib directory of the distribution that buildPlugin
 * archives.
 */
val verifyPluginJarExcludesTestOnlyCode = tasks.register("verifyPluginJarExcludesTestOnlyCode") {
    group = "verification"
    description = "Fail when the plugin JAR contains classes of the performanceSmoke source set."

    val pluginJar = tasks.named<ComposedJarTask>("composedJar").flatMap { it.archiveFile }
    inputs.file(pluginJar).withPropertyName("pluginJar").withPathSensitivity(PathSensitivity.NONE)
    doLast {
        val testOnlyEntries = ZipFile(pluginJar.get().asFile).use { jar ->
            // Directory entries are skipped: an incremental build can keep the empty package directory in the output.
            jar.entries().asSequence()
                .filter { !it.isDirectory && it.name.startsWith("io/github/archunitlens/performance/") }
                .map { it.name }
                .toList()
        }
        check(testOnlyEntries.isEmpty()) {
            "The plugin JAR must not contain the classes of the performanceSmoke source set (src/performanceSmoke): $testOnlyEntries"
        }
    }
}

/**
 * Fails when a CHANGELOG.md section that a release publishes has a link that is not an absolute URL. A relative target
 * works on GitHub, but the same text is published as the `<change-notes>` of the plugin and as the notes of the GitHub
 * Release, where nothing resolves it against the repository. [Unreleased] is always read. The section of the project
 * version is read when the build is for a release: on a tag build of the workflows (GITHUB_REF_TYPE=tag) or with
 * -PcheckChangelogVersionSection=true, which the release preparation runs. The Gradle Changelog Plugin takes the
 * `<change-notes>` from the section of the version, or from [Unreleased] when that is absent, and getChangelog writes
 * the GitHub Release notes from the section of the version. Between a release and the next version bump, the project
 * version names a section that is published already, so an ordinary build leaves it out, as it leaves out the sections
 * of earlier versions.
 */
val verifyChangelogLinks = tasks.register("verifyChangelogLinks") {
    group = "verification"
    description = "Fail when the CHANGELOG.md section of the project version or [Unreleased] has a link that is not an absolute URL."

    val changelog = layout.projectDirectory.file("CHANGELOG.md")
    val report = layout.buildDirectory.file("reports/changelog-links/checked-sections.txt")
    val versionName = project.version.toString()
    val checkVersionSection = providers.gradleProperty("checkChangelogVersionSection").map(String::toBoolean)
        .orElse(providers.environmentVariable("GITHUB_REF_TYPE").map { it == "tag" })
        .orElse(false)
    inputs.file(changelog).withPropertyName("changelog").withPathSensitivity(PathSensitivity.NONE)
    inputs.property("projectVersion", versionName)
    inputs.property("checkVersionSection", checkVersionSection)
    outputs.file(report).withPropertyName("report")
    doLast {
        // The targets that are not absolute http(s) or mailto URLs in a section, with the 1-based line, counted from
        // the first line of the section, where the target starts. CommonMark allows a line ending before the
        // destination of an inline link and of a reference definition, so the regexes read the text as a whole.
        // Fenced code blocks and inline code spans hold no links; they are replaced by spaces, which keeps the
        // offsets of the text and its line endings.
        fun relativeTargets(lines: List<String>): List<Pair<Int, String>> {
            val fenceStart = Regex("""^ {0,3}(`{3,}|~{3,})""")
            val codeSpan = Regex("""(?<!`)(`+)(?!`)(?:(?!\n[ \t]*\n)[\s\S])*?(?<!`)\1(?!`)""")
            val inlineLink = Regex("""\]\(\s*<?([^)\s>]*)""")
            val referenceDefinition = Regex("""^ {0,3}\[[^\]]+]:\s*<?(\S+)""", RegexOption.MULTILINE)
            val autolink = Regex("""<([A-Za-z][A-Za-z0-9+.-]*:[^>\s]*)>""")
            val htmlAttribute = Regex("""\b(?:href|src)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>"']+))""", RegexOption.IGNORE_CASE)
            val absolute = Regex("""(?i)(https?://\S+|mailto:\S+)""")
            fun blank(text: String): String = text.replace(Regex("""[^\n]"""), " ")

            var fence: String? = null
            val withoutFences = lines.map { line ->
                val marker = fenceStart.find(line)?.groupValues?.get(1)
                val open = fence
                when {
                    open != null -> {
                        if (marker != null && marker[0] == open[0] && marker.length >= open.length) fence = null
                        blank(line)
                    }
                    marker != null -> {
                        fence = marker
                        blank(line)
                    }
                    else -> line
                }
            }.joinToString("\n")
            val text = codeSpan.replace(withoutFences) { blank(it.value) }

            val targets = mutableListOf<MatchGroup>()
            inlineLink.findAll(text).forEach { targets += it.groups[1]!! }
            referenceDefinition.findAll(text).forEach { targets += it.groups[1]!! }
            autolink.findAll(text).forEach { targets += it.groups[1]!! }
            htmlAttribute.findAll(text).forEach { match ->
                (1..3).mapNotNull { match.groups[it] }.firstOrNull { it.value.isNotEmpty() }?.let { targets += it }
            }
            return targets.filterNot { absolute.matches(it.value) }
                .map { (text.substring(0, it.range.first).count { c -> c == '\n' } + 1) to it.value }
                .sortedBy { it.first }
        }

        val lines = changelog.asFile.readLines()
        val sectionHeading = Regex("""^## \[([^\]]+)]""")
        val headings = lines.withIndex().mapNotNull { (index, line) ->
            sectionHeading.find(line)?.let { index to it.groupValues[1] }
        }
        val published = if (checkVersionSection.get()) setOf(versionName, "Unreleased") else setOf("Unreleased")
        val problems = mutableListOf<String>()
        val checked = mutableListOf<String>()
        headings.forEachIndexed { position, (start, name) ->
            if (name !in published) return@forEachIndexed
            checked += name
            val end = headings.getOrNull(position + 1)?.first ?: lines.size
            relativeTargets(lines.subList(start + 1, end)).forEach { (offset, target) ->
                problems += "CHANGELOG.md:${start + 1 + offset} (section [$name]): '$target' is not an absolute http(s) URL"
            }
        }
        report.get().asFile.apply {
            parentFile.mkdirs()
            writeText("Checked CHANGELOG.md sections: ${checked.joinToString { "[$it]" }}\n")
        }
        check(problems.isEmpty()) {
            "CHANGELOG.md has links that break in the Marketplace change notes and the GitHub Release notes, " +
                "which publish its text without the repository around it. Use an absolute https URL, such as " +
                "https://github.com/SeongHo5/archunit-lens/blob/<tag>/docs/<file>.md:\n" + problems.joinToString("\n")
        }
    }
}

tasks.check {
    dependsOn(oracleTestTask, verifyArchUnitOracleIsolation, verifyPluginJarExcludesTestOnlyCode, verifyChangelogLinks)
    // Only the IDE test tasks run the performanceSmoke classes; compiling them here catches a change of an internal
    // declaration that they use in the pull request that makes it.
    dependsOn(tasks.named(performanceSmoke.getCompileTaskName("kotlin")))
}

/** The classes directory of the performanceSmoke source set, quoted as a classpath entry of %runClassInPlugin. */
val performanceSmokeClasses = tasks.named<KotlinCompile>(performanceSmoke.getCompileTaskName("kotlin")).flatMap { it.destinationDirectory }
val performanceSmokeClassesArgument = performanceSmokeClasses.map { "\"${it.asFile.absolutePath}\"" }

/**
 * The test data directory of testIdePerformance: the scripts and projects of src/test/performance, with
 * @PERFORMANCE_SMOKE_CLASSES@ in the scripts replaced by the classes directory of the performanceSmoke source set. The
 * IDE opens each project from this directory, and %runClassInPlugin loads the classes from that directory on top of the
 * class loader of the installed plugin.
 */
val preparePerformanceSmokeTestData = tasks.register<Sync>("preparePerformanceSmokeTestData") {
    description = "Copy the performance smoke scripts and projects with the classes directory of the smoke filled in."

    inputs.files(performanceSmokeClasses).withPropertyName("performanceSmokeClasses").withNormalizer(ClasspathNormalizer::class)
    // The filter runs at execution time; it must capture this local value, because the configuration cache cannot
    // store a reference to the build script.
    val classesArgument = performanceSmokeClassesArgument
    inputs.property("performanceSmokeClassesArgument", classesArgument)
    from(layout.projectDirectory.dir("src/test/performance")) {
        exclude("README.md")
    }
    into(layout.buildDirectory.dir("performance-smoke"))
    filesMatching("*.ijperf") {
        filter { line -> line.replace("@PERFORMANCE_SMOKE_CLASSES@", classesArgument.get()) }
    }
}

/**
 * Starts the IDE of a script task unattended. The IntelliJ Platform Gradle Plugin turns off the data sharing consent and
 * the privacy notice; these properties turn off what the IntelliJ IDE Starter also turns off for every run it starts:
 * the trust dialog of the opened project, the AI Assistant privacy notice, the Marketplace EULA, and the onboarding.
 */
fun TestIdePerformanceTask.startUnattended() {
    systemProperty("idea.trust.all.projects", "true")
    systemProperty("jb.privacy.policy.ai.assistant.text", "<!--999.999-->")
    systemProperty("marketplace.eula.reviewed.and.accepted", "true")
    systemProperty("ide.newUsersOnboarding", "false")
}

val testIdePerformanceArtifacts = layout.buildDirectory.dir("reports/testIdePerformance")

tasks.named<TestIdePerformanceTask>("testIdePerformance") {
    testDataDirectory.set(layout.dir(preparePerformanceSmokeTestData.map { it.destinationDir }))
    artifactsDirectory.set(testIdePerformanceArtifacts)
    profilerName.set(ProfilerName.ASYNC)
    startUnattended()
}

/**
 * The test data directory of testIdeScenarios: the script of src/test/ide-scenarios with @PERFORMANCE_SMOKE_CLASSES@
 * filled in as for the smoke, and its project, scenario-java-project with the ArchUnit stubs of the unit tests, so that
 * the rule entry points resolve without a library.
 */
val prepareIdeScenarioTestData = tasks.register<Sync>("prepareIdeScenarioTestData") {
    description = "Copy the IDE scenario script with the classes directory filled in, and its project."

    val scenarios = layout.projectDirectory.dir("src/test/ide-scenarios")
    inputs.files(performanceSmokeClasses).withPropertyName("performanceSmokeClasses").withNormalizer(ClasspathNormalizer::class)
    // The filter runs at execution time; it must capture this local value, because the configuration cache cannot
    // store a reference to the build script.
    val classesArgument = performanceSmokeClassesArgument
    inputs.property("performanceSmokeClassesArgument", classesArgument)
    from(scenarios) {
        include("*.ijperf")
        filter { line -> line.replace("@PERFORMANCE_SMOKE_CLASSES@", classesArgument.get()) }
    }
    // The %%project of the script.
    from(scenarios.dir("scenario-java-project")) {
        into("scenario-project")
    }
    from(layout.projectDirectory.dir("src/test/testData/archunitEntryPoints")) {
        into("scenario-project/src/main/java/com/tngtech/archunit")
    }
    into(layout.buildDirectory.dir("ide-scenarios"))
}

/**
 * Runs the script of src/test/ide-scenarios/README.md in an IDE of the intellijIdea(...) target. The scenario classes
 * use internal platform classes that are tied to that release, so the task refuses another IntelliJ Platform version.
 */
intellijPlatformTesting.testIdePerformance.register("testIdeScenarios") {
    task {
        description = "Run the IDE scenarios: the suffix rename quick fix, the Rule Overview refresh, and the plugin unload."

        testDataDirectory.set(layout.dir(prepareIdeScenarioTestData.map { it.destinationDir }))
        artifactsDirectory.set(layout.buildDirectory.dir("reports/testIdeScenarios"))
        profilerName.set(ProfilerName.ASYNC)
        startUnattended()
        // The dynamic plugins troubleshooting of the IntelliJ Platform SDK documentation runs the IDE with this option
        // to diagnose a class loader that stays after an unload.
        jvmArgs("-XX:+UnlockDiagnosticVMOptions")
        // Lets the unload scenario read the inherited access control context of a thread, to name the threads that
        // keep the class loader of the plugin.
        jvmArgs("--add-opens=java.base/java.security=ALL-UNNAMED")

        val otherPlatformVersion = providers.gradleProperty("platformVersion")
        doFirst {
            check(!otherPlatformVersion.isPresent) {
                "testIdeScenarios runs only on the IDE of the intellijIdea(...) target, not with -PplatformVersion"
            }
        }
    }
}

/**
 * Downloads the dependencies of every configuration of the project, and the IDE that the tests run on with it,
 * without running a task that uses them; -PresolvePluginVerifierIdes=true adds the IDEs that verifyPlugin checks. The
 * workflows run it in a step of its own that is repeated when an artifact repository rate-limits the download, so the
 * step running the tests or Plugin Verifier needs no download and a failed test is never repeated.
 */
tasks.register("resolveDependencies") {
    description = "Downloads the dependencies of all configurations, and optionally the Plugin Verifier IDEs."
    notCompatibleWithConfigurationCache("Resolves the configurations of the project at execution time.")
    // Leaves out the IDEs of verifyPlugin, which only the jobs that run Plugin Verifier download.
    val resolvable = configurations.matching { it.isCanBeResolved && !it.name.startsWith("intellijPluginVerifierIdes") }
    val pluginVerifierIdes = tasks.named<VerifyPluginTask>("verifyPlugin").map { it.ides }
    val withPluginVerifierIdes = providers.gradleProperty("resolvePluginVerifierIdes").map(String::toBoolean)
    doLast {
        resolvable.forEach { it.incoming.files.files }
        if (withPluginVerifierIdes.getOrElse(false)) pluginVerifierIdes.get().files
    }
}

tasks.named<SignPluginTask>("signPlugin") {
    val platformVersion = providers.gradleProperty("platformVersion")
    // The since-build of a signed plugin must come from the default compile target, not from platformVersion.
    doFirst {
        platformVersion.orNull?.let {
            throw GradleException(
                "signPlugin refuses a build with -PplatformVersion=$it, which replaces the compile target " +
                    "and the since-build. Remove the platformVersion property (command line, " +
                    "ORG_GRADLE_PROJECT_platformVersion, or gradle.properties) and build again.",
            )
        }
    }
}

/**
 * Always publishes the archive produced by signPlugin and fails before the upload when it is missing.
 *
 * By default the IntelliJ Platform Gradle Plugin publishes the signed archive only when signPlugin
 * reports work in the same Gradle invocation. It falls back to the unsigned archive without failing
 * when signPlugin is up to date, restored from the build cache, or when the configuration cache is
 * enabled, and a published Marketplace version cannot be replaced.
 */
tasks.named<PublishPluginTask>("publishPlugin") {
    val signedArchive = tasks.named<SignPluginTask>("signPlugin").flatMap { it.signedArchiveFile }
    archiveFiles.setFrom(signedArchive)
    val platformVersion = providers.gradleProperty("platformVersion")
    doFirst {
        // The since-build of a published plugin must come from the default compile target, not from platformVersion.
        platformVersion.orNull?.let {
            throw GradleException(
                "publishPlugin refuses a build with -PplatformVersion=$it, which replaces the compile target " +
                    "and the since-build. Remove the platformVersion property (command line, " +
                    "ORG_GRADLE_PROJECT_platformVersion, or gradle.properties) and build again.",
            )
        }
        val signed = signedArchive.get().asFile
        if (!signed.isFile) {
            throw GradleException(
                "publishPlugin requires the signed archive ${signed.name}, but signPlugin did not produce it. " +
                    "Set the signing credentials before publishing.",
            )
        }
        logger.lifecycle("Publishing signed archive: ${signed.name}")
    }
}
