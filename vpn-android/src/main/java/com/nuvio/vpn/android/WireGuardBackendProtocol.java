package com.nuvio.vpn.android;

import android.os.IBinder;

final class WireGuardBackendProtocol {
    static final String DESCRIPTOR = "com.nuvio.vpn.android.WireGuardBackend";
    static final int START = IBinder.FIRST_CALL_TRANSACTION;
    static final int STOP = START + 1;
    static final int IS_UP = STOP + 1;
    static final int STATISTICS = IS_UP + 1;
    static final int VERSION = STATISTICS + 1;
    static final int ON_DOWN = VERSION + 1;

    private WireGuardBackendProtocol() { }
}
