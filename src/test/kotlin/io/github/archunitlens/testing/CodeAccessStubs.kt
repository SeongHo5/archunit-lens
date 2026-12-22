package io.github.archunitlens.testing

import com.intellij.testFramework.fixtures.CodeInsightTestFixture

/** Adds the JDK types whose fields and methods the code access rules of the tests name. */
fun CodeInsightTestFixture.addCodeAccessJdkStubs() {
    addJdkStubs(
        "java.lang.String",
        "java.io.PrintStream",
        "java.lang.Throwable",
        "java.lang.Exception",
        "java.lang.System",
    )
}

/** Adds [addCodeAccessJdkStubs] and the library types with overloads that rules with a signature tell apart. */
fun CodeInsightTestFixture.addSignatureCodeAccessStubs() {
    addCodeAccessJdkStubs()
    addJdkStubs("java.lang.Object", "java.util.List")
    addTestDataSources("stubs/signatureCodeAccess")
}
