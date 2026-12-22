package com.example;

class LoggerCalls {
    void inspect(
            org.slf4j.Logger logger,
            LoggerImplementation implementation,
            java.lang.String message,
            java.lang.Throwable failure,
            java.lang.Object argument) {
        logger.error(message, failure);
        logger.warn(message, failure);
        logger.info(message, failure);
        logger.error(message, argument);
        logger.error(message, argument, argument);
        logger.error(failure, message);
        implementation.error(message, failure);
        missing.error(message, failure);
    }
}

abstract class LoggerImplementation implements org.slf4j.Logger {
    @Override public void error(java.lang.String message, java.lang.Throwable failure) {}
    @Override public void warn(java.lang.String message, java.lang.Throwable failure) {}
    @Override public void info(java.lang.String message, java.lang.Throwable failure) {}
}
