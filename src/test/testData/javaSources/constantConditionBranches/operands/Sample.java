package com.example;

class Sample {
    static final boolean DEBUG = false;
    static boolean verbose;
    static final Object PICKED = DEBUG ? removedInInitializer() : keptInInitializer();

    void run(boolean flag) {
        if (DEBUG) removedThen(); else keptElse();
        if (Other.ON) keptThen(); else removedElse();
        if (((DEBUG))) removedParenthesized();
        if (!Other.ON || Other.LEVEL > 3) removedComposed();
        if (DEBUG && removedInCondition()) removedAfterReducedCondition();
        if (!(DEBUG && removedInNegatedCondition())) keptAfterNegation(); else removedAfterNegation();
        if (verbose) keptUnderField();
        if (flag) keptUnderParameter();
        final boolean local = false;
        if (local) removedUnderLocal();
        boolean effectivelyFinal = false;
        if (effectivelyFinal) keptUnderEffectivelyFinalLocal();
        final boolean fromParameter = flag;
        if (fromParameter) keptUnderFinalLocalWithoutConstant();
        boolean a = Other.ON && DEBUG && removedThird() || keptAfterOr();
        boolean b = flag && keptAfterUnknown();
        boolean c = keptFirst() || Other.ON;
        Object d = Other.ON ? keptSelected() : removedUnselected();
        if (DEBUG) {
            Runnable task = () -> removedInLambda();
            class Local { void go() { removedInLocalClass(); } class Step { void go() { removedInMemberOfLocalClass(); } } }
            new Object() { void go() { removedInAnonymousClass(); } };
        }
        Runnable later = () -> { if (DEBUG) removedInsideLambda(); else keptInsideLambda(); };
    }
}
