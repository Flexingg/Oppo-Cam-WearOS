package com.oppocam.mobile.shizuku;

interface IShizukuShellService {
    void destroy() = 16777114;
    String exec(String command) = 1;
    byte[] captureScreenPng() = 2;
}
