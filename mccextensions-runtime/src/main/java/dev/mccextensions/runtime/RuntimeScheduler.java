package dev.mccextensions.runtime;

import dev.mccextensions.api.service.Scheduler;

import java.util.ArrayList;
import java.util.List;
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

    private final List<TickTask> tickTasks = new ArrayList<>();
    private final List<TickTask> ready = new ArrayList<>();

    private final AtomicBoolean tasksChanged = new AtomicBoolean();
    private long tick;
    private long nextDue = Long.MAX_VALUE;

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
    public synchronized TaskHandle scheduleRepeatingTicks(Runnable task, int initialDelayTicks, int periodTicks) {
        if (periodTicks <= 0) {
            throw new IllegalArgumentException("periodTicks must be > 0");
        }
        TickTask tt = new TickTask(task, Math.max(0, initialDelayTicks), periodTicks, tasksChanged);
        tickTasks.add(tt);
        tasksChanged.set(true);
        return tt;
    }

    public void onServerTick() {
        collectDueTasks();
        for (TickTask tt : ready) {
            if (!tt.isCancelled()) runSafe(tt.task);
        }
        ready.clear();
    }

    private synchronized void collectDueTasks() {
        long now = ++tick;
        if (now < nextDue && !tasksChanged.get()) return;

        // Clear before taking the snapshot so concurrent changes wake the next tick.
        tasksChanged.set(false);
        long nearest = Long.MAX_VALUE;
        boolean cancelled = false;
        for (TickTask tt : tickTasks) {
            if (tt.isCancelled()) {
                cancelled = true;
                continue;
            }
            if (tt.due <= now) {
                if (tt.due < 0) {
                    tt.due = now - tt.due;
                } else {
                    ready.add(tt);
                    tt.due = now + tt.periodTicks;
                }
            }
            nearest = Math.min(nearest, tt.due);
        }
        nextDue = nearest;
        if (cancelled) tickTasks.removeIf(TickTask::isCancelled);
    }

    public synchronized void shutdown() {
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
        final AtomicBoolean tasksChanged;
        long due;
        volatile boolean cancelled;

        TickTask(Runnable task, int initialDelayTicks, int periodTicks, AtomicBoolean tasksChanged) {
            this.task = task;
            // Resolve the delay on the first snapshot that includes this task.
            this.due = -initialDelayTicks;
            this.tasksChanged = tasksChanged;
            this.periodTicks = periodTicks;
        }

        @Override public void cancel() { cancelled = true; tasksChanged.set(true); }
        @Override public boolean isCancelled() { return cancelled; }
    }
}
