package dev.mccextensions.runtime;

import dev.mccextensions.api.service.Scheduler;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

public final class RuntimeScheduler implements Scheduler {
    private static final AtomicInteger THREAD_COUNTER = new AtomicInteger(1);

    private final ScheduledThreadPoolExecutor asyncExecutor = new ScheduledThreadPoolExecutor(4, r -> {
        Thread t = new Thread(r, "MCCExtensions-Async-" + THREAD_COUNTER.getAndIncrement());
        t.setDaemon(true);
        return t;
    });

    private int running;
    private boolean paused;

    synchronized boolean busy() {
        return running != 0 || asyncExecutor.getActiveCount() != 0 ||
                asyncExecutor.getQueue().stream().anyMatch(task ->
                        ((java.util.concurrent.Delayed) task).getDelay(TimeUnit.NANOSECONDS) <= 0);
    }

    synchronized boolean pauseIfIdle() {
        if (busy()) return false;
        paused = true;
        return true;
    }

    private void runAsyncTask(Runnable task) {
        synchronized (this) {
            if (paused) return;
            running++;
        }
        try {
            runSafe(task);
        } finally {
            synchronized (this) {
                running--;
            }
        }
    }

    public RuntimeScheduler() {
        asyncExecutor.setRemoveOnCancelPolicy(true);
    }

    private static final Comparator<TickTask> REGISTRATION_ORDER = Comparator.comparingLong(t -> t.order);
    private final TreeMap<Long, List<TickTask>> deadlines = new TreeMap<>();
    private final Set<Long> cancelledDeadlines = new HashSet<>();
    private boolean compactEveryTick;
    private List<TickTask> everyTick = new ArrayList<>();
    private long tick;
    private long sequence;

    @Override
    public TaskHandle runAsync(Runnable task) {
        ScheduledFuture<?> future = asyncExecutor.schedule(() -> runAsyncTask(task), 0L, TimeUnit.MILLISECONDS);
        return new FutureTaskHandle(future);
    }

    @Override
    public TaskHandle scheduleAsync(Runnable task, long delayMillis) {
        ScheduledFuture<?> future = asyncExecutor.schedule(() -> runAsyncTask(task), Math.max(0L, delayMillis), TimeUnit.MILLISECONDS);
        return new FutureTaskHandle(future);
    }

    @Override
    public synchronized TaskHandle scheduleRepeatingTicks(Runnable task, int initialDelayTicks, int periodTicks) {
        if (asyncExecutor.isShutdown()) {
            throw new java.util.concurrent.RejectedExecutionException("Scheduler is shut down");
        }
        if (periodTicks <= 0) {
            throw new IllegalArgumentException("periodTicks must be > 0");
        }
        TickTask tt = new TickTask(task, sequence++, periodTicks);
        enqueue(tick + 1 + Math.max(0, initialDelayTicks), tt);
        return tt;
    }

    private void enqueue(long due, TickTask task) {
        task.deadline = due;
        deadlines.computeIfAbsent(due, ignored -> new ArrayList<>()).add(task);
    }

    public void onServerTick() {
        for (TickTask tt : collectDueTasks()) {
            if (asyncExecutor.isShutdown()) break;
            if (!tt.isCancelled()) runSafe(tt.task);
        }
    }

    private synchronized List<TickTask> collectDueTasks() {
        tick++;
        if (compactEveryTick) {
            everyTick.removeIf(TickTask::isCancelled);
            compactEveryTick = false;
        }
        if (!cancelledDeadlines.isEmpty()) {
            for (Long deadline : cancelledDeadlines) {
                List<TickTask> tasks = deadlines.get(deadline);
                tasks.removeIf(TickTask::isCancelled);
                if (tasks.isEmpty()) deadlines.remove(deadline);
            }
            cancelledDeadlines.clear();
        }
        if (deadlines.isEmpty() || deadlines.firstKey() > tick) return everyTick;

        List<TickTask> due = deadlines.pollFirstEntry().getValue();
        // Tasks with different periods can reach the same tick in any order.
        due.addAll(everyTick);
        due.sort(REGISTRATION_ORDER);
        everyTick.clear();
        for (TickTask tt : due) {
            if (tt.periodTicks == 1) {
                tt.deadline = 0;
                everyTick.add(tt);
            } else {
                enqueue(tick + tt.periodTicks, tt);
            }
        }
        return due;
    }

    public synchronized void shutdown() {
        for (List<TickTask> tasks : deadlines.values()) {
            for (TickTask task : tasks) task.cancelled = true;
        }
        for (TickTask task : everyTick) task.cancelled = true;
        cancelledDeadlines.clear();
        deadlines.clear();
        everyTick = new ArrayList<>();
        for (Runnable pending : asyncExecutor.shutdownNow()) {
            if (pending instanceof ScheduledFuture<?>) ((ScheduledFuture<?>) pending).cancel(false);
        }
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

    private final class TickTask implements TaskHandle {
        final Runnable task;
        final int periodTicks;
        long deadline;
        final long order;
        volatile boolean cancelled;

        TickTask(Runnable task, long order, int periodTicks) {
            this.task = task;
            this.order = order;
            this.periodTicks = periodTicks;
        }

        @Override public void cancel() {
            synchronized (RuntimeScheduler.this) {
                if (cancelled) return;
                cancelled = true;
                if (deadline == 0) compactEveryTick = true;
                else cancelledDeadlines.add(deadline);
            }
        }
        @Override public boolean isCancelled() { return cancelled; }
    }
}
