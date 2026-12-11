package dev.mccextensions.api.service;

public interface Scheduler {
    interface TaskHandle {
        void cancel();
        boolean isCancelled();
    }

    TaskHandle runAsync(Runnable task);
    TaskHandle scheduleAsync(Runnable task, long delayMillis);
    TaskHandle scheduleRepeatingTicks(Runnable task, int initialDelayTicks, int periodTicks);
}
