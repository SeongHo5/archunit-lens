package com.example;

class ErrorOnly {
    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Throwable failure) {
        logger.error(text, failure);
    }
}

class Both {
    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Throwable failure,
            java.util.List<java.lang.String> items) {
        new org.springframework.data.domain.PageImpl<java.lang.String>(items);
        logger.error(text, failure);
    }
}

class InfoOnly {
    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Throwable failure) {
        logger.info(text, failure);
    }
}

class SplitOuter {
    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Throwable failure) {
        logger.error(text, failure);
    }
    class Inner {
        void run(java.util.List<java.lang.String> items) {
            new org.springframework.data.domain.PageImpl<java.lang.String>(items);
        }
    }
}
