package com.reactor.rust.cache.scheduler;

import com.reactor.rust.cache.core.RedisCacheException;
import com.reactor.rust.cache.projection.CacheWriterProjectionSettings;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

public final class ProjectionRefreshScheduler implements AutoCloseable {

    private static final AtomicInteger THREAD_SEQUENCE = new AtomicInteger();

    private static final class LogHolder {
        private static final System.Logger LOG = System.getLogger(ProjectionRefreshScheduler.class.getName());
    }

    private final List<ProjectionSchedule> schedules;
    private final ProjectionRefresher refresher;
    private final ProjectionRefreshObserver observer;
    private final ScheduledExecutorService executor;
    private final boolean runOnce;
    private final boolean phaseAnchored;
    private final CountDownLatch firstRunDone;
    private final long firstRunTimeoutMillis;
    private final long shutdownTimeoutMillis;
    private final ConcurrentHashMap<String, ProjectionRuntimeState> runtimeStates = new ConcurrentHashMap<>();
    private final java.util.Set<String> firstRunRecorded = ConcurrentHashMap.newKeySet();
    private final AtomicReference<Throwable> firstRunFailure = new AtomicReference<>();
    private final AtomicBoolean started = new AtomicBoolean();
    private final AtomicBoolean closed = new AtomicBoolean();

    private ProjectionRefreshScheduler(Builder builder) {
        List<ProjectionSchedule> built = new ArrayList<>(builder.settings.size());
        for (int i = 0; i < builder.settings.size(); i++) {
            built.add(ProjectionSchedule.from(builder.settings.get(i)));
        }
        this.schedules = List.copyOf(built);
        this.refresher = Objects.requireNonNull(builder.refresher, "refresher");
        this.observer = Objects.requireNonNull(builder.observer, "observer");
        this.runOnce = builder.runOnce;
        this.phaseAnchored = builder.phaseAnchored;
        this.firstRunDone = new CountDownLatch(schedules.size());
        this.firstRunTimeoutMillis = builder.firstRunTimeoutMillis;
        this.shutdownTimeoutMillis = builder.shutdownTimeoutMillis;
        for (ProjectionSchedule schedule : schedules) {
            runtimeStates.put(schedule.projection(), new ProjectionRuntimeState(schedule.projection()));
        }
        int threads = boundedThreads(builder.schedulerThreads, schedules.size());
        this.executor = Executors.newScheduledThreadPool(
                threads,
                new SchedulerThreadFactory(builder.threadNamePrefix, builder.schedulerThreadStackBytes));
    }

    public static Builder builder() {
        return new Builder();
    }

    public void start() {
        if (closed.get()) {
            throw new IllegalStateException("Projection refresh scheduler is closed");
        }
        if (!started.compareAndSet(false, true)) {
            return;
        }
        logConfigurationWarnings("startup");
        if (runOnce) {
            for (ProjectionSchedule schedule : schedules) {
                executor.schedule(new RefreshTask(this, schedule), schedule.initialDelayMillis(), TimeUnit.MILLISECONDS);
            }
            return;
        }
        long origin = System.nanoTime();
        for (ProjectionSchedule schedule : schedules) {
            if (phaseAnchored) {
                new AnchoredRefresh(schedule, origin).schedule();
            } else {
                executor.scheduleWithFixedDelay(
                    new RefreshTask(this, schedule),
                    schedule.initialDelayMillis(),
                    schedule.intervalMillis(),
                    TimeUnit.MILLISECONDS);
            }
        }
    }

    /** One outstanding task per projection; late slots are skipped, never replayed. */
    private final class AnchoredRefresh implements Runnable {
        private final ProjectionSchedule projection;
        private final long interval;
        private long next;

        AnchoredRefresh(ProjectionSchedule projection, long origin) {
            this.projection = projection;
            this.interval = TimeUnit.MILLISECONDS.toNanos(projection.intervalMillis());
            this.next = origin + TimeUnit.MILLISECONDS.toNanos(projection.initialDelayMillis());
        }

        void schedule() {
            if (closed.get()) return;
            try {
                executor.schedule(this, Math.max(0L, next - System.nanoTime()), TimeUnit.NANOSECONDS);
            } catch (RejectedExecutionException stopped) {
                if (!closed.get()) throw stopped;
            }
        }

        @Override public void run() {
            if (closed.get()) return;
            // A fatal Error must stop this projection, just as a periodic executor task would.
            safeRefresh(projection);
            next = nextPhase(next, System.nanoTime(), interval);
            schedule();
        }
    }

    static long nextPhase(long previous, long now, long interval) {
        if (interval <= 0) throw new IllegalArgumentException("interval must be positive");
        long elapsed = now - previous;
        return previous + (elapsed < 0 ? 1 : elapsed / interval + 1) * interval;
    }

    public void awaitFirstRun() {
        awaitFirstRun(firstRunTimeoutMillis, TimeUnit.MILLISECONDS);
    }

    public void awaitFirstRun(long timeout, TimeUnit unit) {
        Objects.requireNonNull(unit, "unit");
        if (!started.get()) {
            throw new IllegalStateException("Projection refresh scheduler has not been started");
        }
        if (timeout <= 0) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        try {
            if (!firstRunDone.await(timeout, unit)) {
                throw new RedisCacheException(
                        "Timed out waiting for the first cache refresh of "
                                + firstRunDone.getCount() + " projection(s)"
                );
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RedisCacheException("Interrupted while waiting for the first cache refresh", e);
        }
        Throwable failure = firstRunFailure.get();
        if (failure != null) {
            throw new RedisCacheException("At least one projection failed during its first cache refresh", failure);
        }
    }

    public boolean isReady() {
        return started.get() && firstRunDone.getCount() == 0 && firstRunFailure.get() == null;
    }

    public List<ProjectionStatus> statuses() {
        List<ProjectionStatus> out = new ArrayList<>(schedules.size());
        for (int i = 0; i < schedules.size(); i++) {
            out.add(runtimeStates.get(schedules.get(i).projection()).snapshot());
        }
        return List.copyOf(out);
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            executor.shutdownNow();
        }
        try {
            if (!executor.awaitTermination(shutdownTimeoutMillis, TimeUnit.MILLISECONDS)) {
                throw new RedisCacheException("Projection callbacks did not stop within "
                        + shutdownTimeoutMillis + " ms; their resources must remain open");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new RedisCacheException("Interrupted while draining projection callbacks", interrupted);
        }
    }

    private void safeRefresh(ProjectionSchedule schedule) {
        if (closed.get()) return;
        ProjectionRuntimeState state = runtimeStates.get(schedule.projection());
        state.start();
        Throwable failure = null;
        try {
            logConfigurationWarnings(schedule, "refresh");
            ProjectionRefreshResult result = refresher.refresh(
                    schedule.projection(),
                    schedule.lockName(),
                    schedule.lockTtlMillis());
            if (result.skippedLocked()) {
                state.skipped();
                try {
                    observer.onSkipped(result, schedule.lockName());
                } catch (RuntimeException observerFailure) {
                    logObserverFailure(observerFailure, "skipped", schedule.projection());
                }
            } else {
                state.succeeded(result);
                try {
                    observer.onPublished(result);
                } catch (RuntimeException observerFailure) {
                    logObserverFailure(observerFailure, "published", schedule.projection());
                }
            }
        } catch (Exception error) {
            failure = error;
            state.failed(error);
            try {
                observer.onFailure(schedule.projection(), error);
            } catch (RuntimeException observerFailure) {
                logObserverFailure(observerFailure, "failure", schedule.projection());
            }
        } catch (Error error) {
            // Record fatal JVM failures for readiness/diagnostics, but never turn them into a
            // recoverable scheduler outcome. The executor must observe the Error.
            failure = error;
            state.failed(error);
            try {
                observer.onFailure(schedule.projection(), error);
            } catch (RuntimeException observerFailure) {
                logObserverFailure(observerFailure, "fatal failure", schedule.projection());
            }
            throw error;
        } finally {
            state.finish();
            if (firstRunRecorded.add(schedule.projection())) {
                if (failure != null) {
                    firstRunFailure.compareAndSet(null, failure);
                }
                firstRunDone.countDown();
            }
        }
    }

    private void logConfigurationWarnings(String phase) {
        for (ProjectionSchedule schedule : schedules) {
            logConfigurationWarnings(schedule, phase);
        }
    }

    private void logConfigurationWarnings(ProjectionSchedule schedule, String phase) {
        for (String warning : schedule.warnings()) {
            try {
                observer.onConfigurationWarning(warning, phase);
            } catch (RuntimeException observerFailure) {
                logObserverFailure(observerFailure, "configuration warning", schedule.projection());
            }
        }
    }

    private static void logObserverFailure(RuntimeException observerFailure, String event, String projection) {
        LogHolder.LOG.log(
                System.Logger.Level.WARNING,
                "Cache projection observer failed for {0} during {1}: {2}",
                projection,
                event,
                observerFailure.toString());
    }

    private static final class SchedulerThreadFactory implements ThreadFactory {
        private final String prefix;
        private final long stackBytes;

        private SchedulerThreadFactory(String prefix, long stackBytes) {
            this.prefix = prefix;
            this.stackBytes = stackBytes;
        }

        @Override
        public Thread newThread(Runnable task) {
            Thread thread = new Thread(
                    null,
                    task,
                    prefix + "-" + THREAD_SEQUENCE.incrementAndGet(),
                    stackBytes,
                    false);
            thread.setDaemon(false);
            return thread;
        }
    }

    private static final class RefreshTask implements Runnable {
        private final ProjectionRefreshScheduler scheduler;
        private final ProjectionSchedule schedule;

        private RefreshTask(ProjectionRefreshScheduler scheduler, ProjectionSchedule schedule) {
            this.scheduler = scheduler;
            this.schedule = schedule;
        }

        @Override
        public void run() {
            scheduler.safeRefresh(schedule);
        }
    }

    private static int boundedThreads(int configured, int projectionCount) {
        if (configured <= 0) {
            throw new IllegalArgumentException("schedulerThreads must be positive");
        }
        return Math.max(1, Math.min(configured, Math.max(1, projectionCount)));
    }

    private static final class ProjectionSchedule {
        private final String projection;
        private final long initialDelayMillis;
        private final long intervalMillis;
        private final String lockName;
        private final long lockTtlMillis;
        private final List<String> warnings;

        private ProjectionSchedule(
                String projection,
                long initialDelayMillis,
                long intervalMillis,
                String lockName,
                long lockTtlMillis,
                List<String> warnings) {
            this.projection = projection;
            this.initialDelayMillis = initialDelayMillis;
            this.intervalMillis = intervalMillis;
            this.lockName = lockName;
            this.lockTtlMillis = lockTtlMillis;
            this.warnings = warnings;
        }

        String projection() { return projection; }
        long initialDelayMillis() { return initialDelayMillis; }
        long intervalMillis() { return intervalMillis; }
        String lockName() { return lockName; }
        long lockTtlMillis() { return lockTtlMillis; }
        List<String> warnings() { return warnings; }

        static ProjectionSchedule from(CacheWriterProjectionSettings settings) {
            return new ProjectionSchedule(
                    settings.name(),
                    settings.initialDelayMillis(),
                    settings.intervalMillis(),
                    settings.lockName(),
                    settings.lockTtlMillis(),
                    settings.warnings());
        }
    }

    @FunctionalInterface
    public interface ProjectionRefresher {
        ProjectionRefreshResult refresh(String projection, String lockName, long lockTtlMillis) throws Exception;
    }

    public record ProjectionStatus(
            String projection,
            boolean running,
            long lastStartedEpochMillis,
            long lastSuccessEpochMillis,
            long lastDurationMillis,
            long publishedCount,
            long skippedLockedCount,
            long failureCount,
            String lastVersion,
            String lastError) {
    }

    private static final class ProjectionRuntimeState {
        private final String projection;
        private volatile boolean running;
        private volatile long lastStartedEpochMillis;
        private volatile long lastSuccessEpochMillis;
        private volatile long lastDurationMillis;
        private volatile long publishedCount;
        private volatile long skippedLockedCount;
        private volatile long failureCount;
        private volatile String lastVersion = "";
        private volatile String lastError = "";

        private ProjectionRuntimeState(String projection) {
            this.projection = projection;
        }

        void start() {
            running = true;
            lastStartedEpochMillis = System.currentTimeMillis();
        }

        void succeeded(ProjectionRefreshResult result) {
            publishedCount++;
            lastVersion = result.version();
            lastSuccessEpochMillis = System.currentTimeMillis();
            lastError = "";
        }

        void skipped() {
            skippedLockedCount++;
            lastSuccessEpochMillis = System.currentTimeMillis();
            lastError = "";
        }

        void failed(Throwable error) {
            failureCount++;
            String message = error.getMessage();
            lastError = error.getClass().getSimpleName()
                    + (message == null || message.isBlank() ? "" : ": " + limit(message, 512));
        }

        void finish() {
            lastDurationMillis = Math.max(0L, System.currentTimeMillis() - lastStartedEpochMillis);
            running = false;
        }

        ProjectionStatus snapshot() {
            return new ProjectionStatus(
                    projection,
                    running,
                    lastStartedEpochMillis,
                    lastSuccessEpochMillis,
                    lastDurationMillis,
                    publishedCount,
                    skippedLockedCount,
                    failureCount,
                    lastVersion,
                    lastError
            );
        }

        private static String limit(String value, int maxChars) {
            return value.length() <= maxChars ? value : value.substring(0, maxChars);
        }
    }

    public static final class Builder {
        private List<CacheWriterProjectionSettings> settings = List.of();
        private ProjectionRefresher refresher;
        private boolean runOnce;
        private boolean phaseAnchored;
        private int schedulerThreads = 1;
        private long schedulerThreadStackBytes = 256L * 1024L;
        private String threadNamePrefix = "cache-writer";
        private long firstRunTimeoutMillis = 60_000L;
        private long shutdownTimeoutMillis = 5_000L;
        private ProjectionRefreshObserver observer = ProjectionRefreshObserver.console();

        private Builder() {}

        public Builder settings(List<CacheWriterProjectionSettings> settings) {
            this.settings = List.copyOf(Objects.requireNonNull(settings, "settings"));
            if (this.settings.isEmpty()) {
                throw new IllegalArgumentException("settings must not be empty");
            }
            return this;
        }

        public Builder refresher(ProjectionRefresher refresher) {
            this.refresher = Objects.requireNonNull(refresher, "refresher");
            return this;
        }

        public Builder runOnce(boolean runOnce) {
            this.runOnce = runOnce;
            return this;
        }

        public Builder phaseAnchored(boolean phaseAnchored) {
            this.phaseAnchored = phaseAnchored;
            return this;
        }

        public Builder schedulerThreads(int schedulerThreads) {
            this.schedulerThreads = schedulerThreads;
            return this;
        }

        public Builder schedulerThreadStackBytes(long schedulerThreadStackBytes) {
            if (schedulerThreadStackBytes < 0) {
                throw new IllegalArgumentException("schedulerThreadStackBytes must not be negative");
            }
            this.schedulerThreadStackBytes = schedulerThreadStackBytes;
            return this;
        }

        public Builder threadNamePrefix(String threadNamePrefix) {
            if (threadNamePrefix == null || threadNamePrefix.isBlank()) {
                throw new IllegalArgumentException("threadNamePrefix must not be blank");
            }
            this.threadNamePrefix = threadNamePrefix.trim();
            return this;
        }

        public Builder firstRunTimeoutMillis(long firstRunTimeoutMillis) {
            if (firstRunTimeoutMillis <= 0) {
                throw new IllegalArgumentException("firstRunTimeoutMillis must be positive");
            }
            this.firstRunTimeoutMillis = firstRunTimeoutMillis;
            return this;
        }

        public Builder shutdownTimeoutMillis(long shutdownTimeoutMillis) {
            if (shutdownTimeoutMillis <= 0) {
                throw new IllegalArgumentException("shutdownTimeoutMillis must be positive");
            }
            this.shutdownTimeoutMillis = shutdownTimeoutMillis;
            return this;
        }

        public Builder observer(ProjectionRefreshObserver observer) {
            this.observer = Objects.requireNonNull(observer, "observer");
            return this;
        }

        public ProjectionRefreshScheduler build() {
            List<String> missing = new ArrayList<>();
            if (settings.isEmpty()) {
                missing.add("settings");
            }
            if (refresher == null) {
                missing.add("refresher");
            }
            if (!missing.isEmpty()) {
                throw new IllegalStateException("Missing scheduler builder fields: " + missing);
            }
            HashSet<String> names = new HashSet<>();
            for (CacheWriterProjectionSettings setting : settings) {
                if (!names.add(setting.name())) {
                    throw new IllegalArgumentException("Duplicate projection name: " + setting.name());
                }
            }
            return new ProjectionRefreshScheduler(this);
        }
    }
}
