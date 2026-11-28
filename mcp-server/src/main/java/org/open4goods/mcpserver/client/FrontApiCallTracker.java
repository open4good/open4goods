package org.open4goods.mcpserver.client;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * Tally of the front-api calls made by one MCP tool call: how many, and whether one of them failed.
 *
 * <p>The tool call observer ({@code ObservedServerTransport}) opens a tracker on the request thread before the tool
 * runs and closes it when the call ends; {@link FrontApiMetricsInterceptor} records every HTTP call made meanwhile.
 * Spring AI runs the synchronous tools of a servlet application on the request thread (immediate execution), so a
 * thread-local is enough. A call made on another thread, or outside any tool call, is simply not counted.</p>
 */
public final class FrontApiCallTracker implements AutoCloseable {

    private static final ThreadLocal<FrontApiCallTracker> CURRENT = new ThreadLocal<>();

    private final AtomicInteger calls = new AtomicInteger();
    private volatile boolean failed;
    private volatile boolean closed;

    private FrontApiCallTracker() {
    }

    /**
     * Opens a tracker on the current thread, replacing any tracker a previous call failed to close.
     *
     * @return the new tracker
     */
    public static FrontApiCallTracker open() {
        FrontApiCallTracker tracker = new FrontApiCallTracker();
        CURRENT.set(tracker);
        return tracker;
    }

    /**
     * Records one front-api call in the tracker of the current thread, if one is open.
     *
     * @param failure whether front-api failed (unreachable, unavailable or refusing the token), as opposed to an
     *                answer, including 404 and 400
     */
    static void record(boolean failure) {
        FrontApiCallTracker tracker = CURRENT.get();
        if (tracker == null || tracker.closed) {
            return;
        }
        tracker.calls.incrementAndGet();
        if (failure) {
            tracker.failed = true;
        }
    }

    /**
     * @return front-api calls recorded so far
     */
    public int calls() {
        return calls.get();
    }

    /**
     * @return whether at least one recorded front-api call failed
     */
    public boolean failed() {
        return failed;
    }

    /**
     * Stops recording; the counts stay readable. Safe to call more than once, and from another thread.
     */
    @Override
    public void close() {
        closed = true;
        if (CURRENT.get() == this) {
            CURRENT.remove();
        }
    }
}
