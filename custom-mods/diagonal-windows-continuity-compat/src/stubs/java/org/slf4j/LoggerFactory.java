package org.slf4j;

public final class LoggerFactory {
    private LoggerFactory() {}

    public static Logger getLogger(String name) {
        return new Logger() {
            @Override public void info(String msg) {}
            @Override public void info(String format, Object... arguments) {}
            @Override public void debug(String format, Object... arguments) {}
            @Override public void warn(String format, Object... arguments) {}
            @Override public void error(String msg, Throwable t) {}
        };
    }
}
