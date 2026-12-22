package com.example.polarity.joined;

import com.example.polarity.Internal;

public class Joined {
    public static final class Both {
    }

    static final class FinalOnly {
    }

    static class Neither {
    }

    @Internal
    static class InternalOnly {
    }

    interface Port {
    }

    @Internal
    interface InternalPort {
    }

    @Internal
    static final class InternalFinal {
    }
}
