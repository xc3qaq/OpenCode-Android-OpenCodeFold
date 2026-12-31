package io.github.xc3qaq.opencodefold.port;

interface IShizukuShell {
    String execute(String command, int expectedUid) = 1;
    void destroy() = 16777114;
}
