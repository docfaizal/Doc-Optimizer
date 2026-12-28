package com.poco.opthelper;

/** Static application-context holder so controller classes without a
 *  Context parameter can reach the PackageManager. */
public class AppContextHolder {
    private static android.content.Context appContext;

    public static void init(android.content.Context ctx) {
        appContext = ctx.getApplicationContext();
    }

    public static android.content.Context get() {
        return appContext;
    }
}
