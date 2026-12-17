package io.github.archunitlens.oracle;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** The text form of the rule descriptions and violation messages that the oracle writes (#180). */
public class ArchUnitOracleWordingTest {
    @Test
    public void quotesTextAndEscapesTheCharactersThatWouldBreakALine() {
        assertEquals("\"classes should be public\"", ArchUnitOracle.escapedQuoted("classes should be public"));
        assertEquals("\"a\\\\b\\tc\\nd\\re\"", ArchUnitOracle.escapedQuoted("a\\b\tc\nd\re"));
    }

    @Test
    public void dropsTheLineNumbersOfSourceLocations() {
        assertEquals(
                "Method <com.example.A.run()> calls method <com.example.B.go()> in (A.java)",
                ArchUnitOracle.withoutLineNumbers("Method <com.example.A.run()> calls method <com.example.B.go()> in (A.java:12)"));
        assertEquals(
                "Class <com.example.A> is not public in (A.java), see (B.java)",
                ArchUnitOracle.withoutLineNumbers("Class <com.example.A> is not public in (A.java:0), see (B.java:7)"));
        // Text that is not a source location stays.
        assertEquals("matching '(x.java:1' and (A.java)", ArchUnitOracle.withoutLineNumbers("matching '(x.java:1' and (A.java)"));
    }
}
