package com.example.app;

import com.example.infra.InfraBase;
import com.example.infra.InfraContract;

// Declared outside infra, so that an access through it is an access to infra only if javac records InfraBase as its owner.
class AppSub extends InfraBase {
}

// javac records the static type of the qualifier, AppSub, as the owner of the inherited method.
class CallsInheritedMethodThroughSubclass {
    void call(AppSub sub) {
        sub.helper();
    }
}

class CallsInheritedMethodThroughDeclaringClass {
    void call(InfraBase base) {
        base.helper();
    }
}

class CallsStaticMethodThroughSubclassInstance {
    void call(AppSub sub) {
        sub.utility();
    }
}

class CallsStaticMethodThroughInstance {
    void call(InfraBase base) {
        base.utility();
    }
}

// javac records the superclass, AppSub, as the owner of super.helper(), and the constructor calls the one of AppSub.
class CallsSuperMethod extends AppSub {
    @Override
    public void helper() {
        super.helper();
    }
}

// javac 17 records java.lang.Object as the owner, javac 18 and later InfraContract.
class CallsObjectMethodOnInterface {
    int hash(InfraContract contract) {
        return contract.hashCode();
    }
}
