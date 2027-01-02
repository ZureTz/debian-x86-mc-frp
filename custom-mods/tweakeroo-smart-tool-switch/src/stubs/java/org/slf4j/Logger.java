package org.slf4j;

public interface Logger {
    void info(String msg);
    void warn(String msg, Object arg);
    void warn(String msg, Object arg1, Object arg2);
    void warn(String msg, Throwable t);
}
