package com.example;

class Sample {
    static final boolean DEBUG = false;
    static final boolean ON = true;

    void run(boolean param) {
        if (keptLeft() && DEBUG) removedThen(); else keptElse();
        if (param && DEBUG) removedUnderParameter();
        if (keptLeft() || !DEBUG) keptThenOfTrue(); else removedElseOfTrue();
        if (!(keptLeft() && DEBUG)) keptThenOfNegation(); else removedElseOfNegation();
        if (!(keptLeft() || ON)) removedThenOfNegation(); else keptElseOfFalse();
        if (keptLeft() && ON) keptThenOfOpen(); else keptElseOfOpen();
        if (keptLeft() && DEBUG || ON && keptLeft()) keptThenOfMixedChain(); else keptElseOfMixedChain();
        Object picked = keptLeft() && DEBUG ? removedTernaryThen() : keptTernaryElse();
        boolean a = keptFirst() && DEBUG && removedAfterAnd();
        boolean b = keptFirst() || !DEBUG || removedAfterOr();
        boolean c = (keptFirst() && DEBUG) && removedAfterNestedFalse();
        boolean d = (keptFirst() || ON) || removedAfterNestedTrue();
        boolean e = keptFirst() && DEBUG || keptAfterFalseInOr();
        boolean f = keptFirst() || ON && keptAfterTrueInAnd();
        boolean g = keptFirst() & DEBUG & keptAfterBitwiseAnd();
        while (keptLeft() && DEBUG) removedWhileBody();
        while (keptLeft() && ON) keptWhileBodyOfOpen();
        for (keptInit(); keptLeft() && DEBUG; removedForUpdate()) removedForBody();
        for (int i = 0; keptLeft() && ON; keptForUpdateOfOpen()) keptForBodyOfOpen();
        do keptDoBody(); while (keptLeft() && DEBUG);
        if (keptLeft() && DEBUG) {
            Runnable task = () -> removedInLambda();
            class Local { void go() { keptInLocalClass(); if (DEBUG) removedInLocalClassBranch(); } }
            new Object() { void go() { keptInAnonymousClass(); if (keptLeft() && DEBUG) removedInAnonymousClassBranch(); } };
        }
        if (DEBUG) {
            class Removed { void go() { removedInClassOfRemovedBranch(); } }
        }
    }
}
