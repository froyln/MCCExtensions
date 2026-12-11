package dev.mccextensions.runtime;

import dev.mccextensions.api.service.Scheduler;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public final class RuntimeScheduler implements Scheduler {
    private static final AtomicInteger THREAD_COUNTER = new AtomicInteger(1);

    private final ScheduledExecutorService asyncExecutor = Executors.newScheduledThreadPool(4, r -> {
        Thread t = new Thread(r, "MCCExtensions-Async-" + THREAD_COUNTER.getAndIncrement());
        t.setDaemon(true);
        return t;
    });

    private final List<TickTask> tickTasks = new CopyOnWriteArrayList<>();

    @Override
    public TaskHandle runAsync(Runnable task) {
        ScheduledFuture<?> future = asyncExecutor.schedule(() -> runSafe(task), 0L, TimeUnit.MILLISECONDS);
        return new FutureTaskHandle(future);
    }

    @Override
    public TaskHandle scheduleAsync(Runnable task, long delayMillis) {
        ScheduledFuture<?> future = asyncExecutor.schedule(() -> runSafe(task), Math.max(0L, delayMillis), TimeUnit.MILLISECONDS);
        return new FutureTaskHandle(future);
    }

    @Override
    public TaskHandle scheduleRepeatingTicks(Runnable task, int initialDelayTicks, int periodTicks) {
        if (periodTicks <= 0) {
            throw new IllegalArgumentException("periodTicks must be > 0");
        }
        TickTask tt = new TickTask(task, Math.max(0, initialDelayTicks), periodTicks);
        tickTasks.add(tt);
        return tt;
    }

    public void onServerTick() {
        for (TickTask tt : tickTasks) {
            if (tt.isCancelled()) {
                tickTasks.remove(tt);
                continue;
            }
            if (tt.remainingTicks <= 0) {
                runSafe(tt.task);
                tt.remainingTicks = tt.periodTicks - 1;
            } else {
                tt.remainingTicks--;
            }
        }
    }

    public void shutdown() {
        tickTasks.clear();
        asyncExecutor.shutdownNow();
    }

    private static void runSafe(Runnable task) {
        try {
            task.run();
        } catch (Throwable t) {
            System.err.println("[MCCExtensions] Scheduled task failed: " + t);
            t.printStackTrace(System.err);
        }
    }

    private static final class FutureTaskHandle implements TaskHandle {
        private final ScheduledFuture<?> future;
        FutureTaskHandle(ScheduledFuture<?> future) { this.future = future; }
        @Override public void cancel() { future.cancel(false); }
        @Override public boolean isCancelled() { return future.isCancelled(); }
    }

    private static final class TickTask implements TaskHandle {
        final Runnable task;
        final int periodTicks;
        int remainingTicks;
        final AtomicBoolean cancelled = new AtomicBoolean(false);

        TickTask(Runnable task, int initialDelayTicks, int periodTicks) {
            this.task = task;
            this.remainingTicks = initialDelayTicks;
            this.periodTicks = periodTicks;
        }

        @Override public void cancel() { cancelled.set(true); }
        @Override public boolean isCancelled() { return cancelled.get(); }
    }
}
