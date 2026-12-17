package com.example.model;

import com.example.acc.Aggregate;
import com.example.acc.Base;

@Aggregate
class BothInOwnCode {
    Base both() {
        int read = Base.counter;
        return new Base();
    }
}

@Aggregate
class SplitAroundAnonymous {
    Runnable split() {
        int read = Base.counter;
        return new Runnable() {
            @Override
            public void run() {
                new Base();
            }
        };
    }
}

@Aggregate
class BothInAnonymous {
    Runnable both() {
        return new Runnable() {
            @Override
            public void run() {
                int read = Base.counter;
                new Base();
            }
        };
    }
}

class PlainBoth {
    Base both() {
        int read = Base.counter;
        return new Base();
    }
}
