package com.example.domain;

import com.example.infrastructure.InfraLog;

// Lower replaces a try statement without a statement in its block by its finally block.
class EmptyTry {
    void use() {
        try {
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// The same with a finally block, which stays.
class EmptyTryWithFinally {
    void use() {
        try {
        } catch (RuntimeException e) {
            InfraLog.write();
        } finally {
            hashCode();
        }
    }
}

// Control: the finally block itself.
class EmptyTryFinallyBlock {
    void use() {
        try {
        } catch (RuntimeException e) {
            hashCode();
        } finally {
            InfraLog.write();
        }
    }
}

// The code generator writes no handler for a block without code.
class TryOfEmptyStatement {
    void use() {
        try {
            ;
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// Nested blocks, a variable without an initializer, and a local class generate no code.
class TryOfDeclarations {
    void use() {
        try {
            { ; }
            int unused;
            class Local {
            }
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// A label generates no code.
class TryOfLabel {
    void use() {
        try {
            label:
            ;
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// An if statement whose constant condition selects no branch generates no code.
class TryOfRemovedBranch {
    void use() {
        try {
            if (false) {
                hashCode();
            }
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// A try statement of this kind generates no code itself.
class TryOfEmptyTry {
    void use() {
        try {
            try {
            } catch (IllegalStateException inner) {
                hashCode();
            }
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// Control: a try block with code.
class TryOfCall {
    void use() {
        try {
            hashCode();
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// Control: a labeled statement with code.
class TryOfLabeledCall {
    void use() {
        try {
            label:
            {
                hashCode();
            }
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// Control: a variable with an initializer is code.
class TryOfInitializer {
    void use() {
        try {
            int used = 1;
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// Control: the condition of an if statement is code.
class TryOfCondition {
    void use() {
        try {
            if (hashCode() == 0) {
            }
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// Control: a return statement is code.
class TryOfReturn {
    void use() {
        try {
            return;
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// Control: a try statement with a finally block that has code.
class TryOfFinally {
    void use() {
        try {
            try {
            } finally {
                hashCode();
            }
        } catch (RuntimeException e) {
            InfraLog.write();
        }
    }
}

// Control: closing the resource is code.
class EmptyTryWithResources {
    void use() {
        try (AutoCloseable resource = open()) {
        } catch (Exception e) {
            InfraLog.write();
        }
    }

    static AutoCloseable open() {
        return () -> { };
    }
}

// A class in a removed catch clause vanishes with it.
class AnonymousClassInCatchOfEmptyTry {
    void use() {
        try {
        } catch (RuntimeException e) {
            new Object() {
                void log() {
                    InfraLog.write();
                }
            };
        }
    }
}

// A class in a catch clause that only the code generator skips is still written.
class AnonymousClassInCatchOfEmptyStatement {
    void use() {
        try {
            ;
        } catch (RuntimeException e) {
            new Object() {
                void log() {
                    InfraLog.write();
                }
            };
        }
    }
}

// The code of a lambda belongs to the method that creates it, whose code is not generated.
class LambdaInCatchOfEmptyStatement {
    void use() {
        try {
            ;
        } catch (RuntimeException e) {
            Runnable task = () -> InfraLog.write();
        }
    }
}
