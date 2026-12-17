package com.example.app;

import com.example.lib.Base;
import com.example.lib.Guarded;
import com.example.lib.Hidden;
import com.example.lib.Parent;
import com.example.lib.Varargs;

public class ImplicitSuper {
    static class Child extends Base { // generated-constructor
    }

    static class ConstructorWithoutSuper extends Base {
        final int value;

        ConstructorWithoutSuper(int value) { // constructor-without-super
            this.value = value;
        }
    }

    static class Delegating extends Base {
        Delegating() {
            this(1);
        }

        Delegating(int value) { // delegated-to
        }
    }

    static class ExplicitSuper extends Base {
        ExplicitSuper() {
            super(); // explicit-super
        }
    }

    static class ChildOfParent extends Parent { // declared-no-argument-constructor
    }

    static class NamedChildOfParent extends Parent {
        NamedChildOfParent() {
            super("named"); // explicit-super-with-argument
        }
    }

    static class GuardedChild extends Guarded { // protected-constructor-in-other-package
    }

    static class VarargsChild extends Varargs {
    }

    static class Shell {
        class Inner {
        }

        class InnerChild extends Inner { // inner-superclass
        }

        class InnerChildWithConstructor extends Inner {
            InnerChildWithConstructor(int value) { // inner-superclass-constructor
            }
        }

        static class StaticInnerChild extends Inner {
        }
    }

    static class Unrelated {
    }
}

// javac rejects HiddenChild, because the constructor of Hidden is private, and StaticInnerChild above, which has no
// enclosing instance for its inner superclass.
class HiddenChild extends Hidden {
}
