package io.github.archunitlens.testing

import com.intellij.ide.highlighter.JavaFileType
import com.intellij.openapi.module.Module
import com.intellij.openapi.projectRoots.JavaSdk
import com.intellij.openapi.projectRoots.Sdk
import com.intellij.openapi.roots.ContentEntry
import com.intellij.openapi.roots.ModifiableRootModel
import com.intellij.psi.PsiFile
import com.intellij.psi.PsiFileFactory
import com.intellij.psi.PsiJavaFile
import com.intellij.testFramework.LightProjectDescriptor
import com.intellij.testFramework.PsiTestUtil
import com.intellij.testFramework.fixtures.CodeInsightTestFixture
import java.io.File

/** Attaches the JDK that runs the tests, so `java.*` resolves to compiled classes instead of source stubs. */
object RealJdkProjectDescriptor : LightProjectDescriptor() {
    override fun getSdk(): Sdk = JavaSdk.getInstance().createJdk("Test JDK", System.getProperty("java.home"), false)
}

/** System property that Gradle fills with the ArchUnit JAR of the oracle configuration; see `build.gradle.kts`. */
const val ARCHUNIT_JAR_PROPERTY = "archunitlens.oracle.archunitJar"

/**
 * System property that Gradle fills with the JAR of the ArchUnit release that the oracle compares with the reference
 * version (#142). Like the reference JAR, it is only ever attached as a PSI library root.
 */
const val COMPARED_ARCHUNIT_JAR_PROPERTY = "archunitlens.oracle.comparedArchUnitJar"

/** The JAR that the system property [name] names, failing with a hint when the test does not run through Gradle. */
fun oracleArchUnitJar(name: String): File {
    val jar = File(checkNotNull(System.getProperty(name)) { "System property $name is not set. Run this test through Gradle: ./gradlew test" })
    check(jar.isFile) { "The ArchUnit JAR $jar does not exist" }
    return jar
}

/**
 * Attaches the JDK and the real ArchUnit JAR as a PSI library root.
 *
 * The JAR is the artifact that the oracle configuration already resolves. It is never on the test classpath
 * (`verifyArchUnitOracleIsolation` guards that); the fixture only reads it as a compiled library, as an IDE does
 * for a user's dependency. The `archunit-junit` artifacts are not part of it, so `@ArchTest` and
 * `@AnalyzeClasses` still need source declarations in such a fixture.
 */
object RealJdkAndArchUnitProjectDescriptor : LightProjectDescriptor() {
    override fun getSdk(): Sdk = RealJdkProjectDescriptor.sdk

    override fun configureModule(module: Module, model: ModifiableRootModel, contentEntry: ContentEntry) {
        super.configureModule(module, model, contentEntry)
        val jar = File(
            checkNotNull(System.getProperty(ARCHUNIT_JAR_PROPERTY)) {
                "System property $ARCHUNIT_JAR_PROPERTY is not set. Run this test through Gradle: ./gradlew test"
            },
        )
        check(jar.isFile) { "The ArchUnit JAR $jar does not exist" }
        PsiTestUtil.addLibrary(model, "ArchUnit", jar.parent, jar.name)
    }
}

/**
 * Adds [text] at the path its package declaration implies under the light fixture's source root, as javac and
 * the IDE see a source file. A path that does not match the package changes how same-package names resolve.
 */
fun CodeInsightTestFixture.addJavaFileAtPackagePath(fileName: String, text: String): PsiFile {
    val packageName = (PsiFileFactory.getInstance(project).createFileFromText(fileName, JavaFileType.INSTANCE, text) as PsiJavaFile)
        .packageName
    val directory = if (packageName.isEmpty()) "" else packageName.replace('.', '/') + "/"
    return addFileToProject(directory + fileName, text)
}
