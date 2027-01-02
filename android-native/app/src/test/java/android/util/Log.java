package android.util;

import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * The unit tests' android.util.Log: the one in android.jar throws, and a loop
 * that logs (ThreadSocket) died on its first line there. Also provides standard
 * level constants and helper methods (isLoggable, println, getStackTraceString)
 * called by OkHttp 5.x's AndroidLog on JVM unit tests.
 */
public final class Log {
    public static final int VERBOSE = 2;
    public static final int DEBUG = 3;
    public static final int INFO = 4;
    public static final int WARN = 5;
    public static final int ERROR = 6;
    public static final int ASSERT = 7;

    private Log() {}

    public static boolean isLoggable(String tag, int level) { return false; }
    public static int println(int priority, String tag, String msg) { return 0; }

    public static String getStackTraceString(Throwable tr) {
        if (tr == null) return "";
        StringWriter sw = new StringWriter();
        tr.printStackTrace(new PrintWriter(sw));
        return sw.toString();
    }

    public static int v(String tag, String msg) { return 0; }
    public static int v(String tag, String msg, Throwable t) { return 0; }
    public static int d(String tag, String msg) { return 0; }
    public static int d(String tag, String msg, Throwable t) { return 0; }
    public static int i(String tag, String msg) { return 0; }
    public static int i(String tag, String msg, Throwable t) { return 0; }
    public static int w(String tag, String msg) { return 0; }
    public static int w(String tag, Throwable t) { return 0; }
    public static int w(String tag, String msg, Throwable t) { return 0; }
    public static int e(String tag, String msg) { return 0; }
    public static int e(String tag, String msg, Throwable t) { return 0; }
    public static int wtf(String tag, String msg) { return 0; }
    public static int wtf(String tag, Throwable t) { return 0; }
    public static int wtf(String tag, String msg, Throwable t) { return 0; }
}
