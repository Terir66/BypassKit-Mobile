package com.terir66.bypasskit.vpn;

/** JNI-обёртка protect-сервера для ByeDPI (см. native/bkprotect.c). */
public final class ProtectServer {
    static {
        System.loadLibrary("bkprotect");
    }

    public static native boolean nativeStart(Object service, String path);

    public static native void nativeStop();

    private ProtectServer() {
    }
}
