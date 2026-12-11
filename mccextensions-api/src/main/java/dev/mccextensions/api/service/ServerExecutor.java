package dev.mccextensions.api.service;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;

public interface ServerExecutor {
    boolean isMainThread();
    Future<?> runOnMainThread(Runnable task);
    <V> Future<V> callOnMainThread(Callable<V> task);
    int executeConsoleCommand(String commandLine);
}
