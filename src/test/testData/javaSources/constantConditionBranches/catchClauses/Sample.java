package com.example;

class Sample {
    static final boolean DEBUG = false;

    void run(AutoCloseable resource) throws Exception {
        try { } catch (RuntimeException e) { removedEmpty(); class Removed {} } finally { keptFinally(); }
        try { ; } catch (RuntimeException e) { removedStatement(); class Kept { void go() { keptInClass(); } } }
        try { { } int unused; class Local {} } catch (RuntimeException e) { removedDeclarations(); }
        try { label: ; } catch (RuntimeException e) { removedLabel(); }
        try { label: { keptBody(); } } catch (RuntimeException e) { keptLabel(); }
        try { if (DEBUG) removedThen(); } catch (RuntimeException e) { removedBranch(); }
        try { if (DEBUG) removedThen(); else keptElse(); } catch (RuntimeException e) { keptBranch(); }
        try { try { ; } catch (RuntimeException e) { } } catch (RuntimeException e) { removedNested(); }
        try { try { ; } finally { keptFinally(); } } catch (RuntimeException e) { keptNested(); }
        try (resource) { } catch (Exception e) { keptResource(); }
        try { int used = 1; } catch (RuntimeException e) { keptInitializer(); }
        try { return; } catch (RuntimeException e) { keptReturn(); }
    }
}
