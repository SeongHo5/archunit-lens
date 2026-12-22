package com.example;
class VarargLoggerCalls {
    void run(org.slf4j.Logger logger, java.lang.String text, java.lang.Object argument) {
        logger.error(text, argument, argument);
        logger.error(text, argument);
    }
}
