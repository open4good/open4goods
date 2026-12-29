package org.open4goods.services.brandsites.service;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

/**
 * The next allowed request time of each host, shared by the sessions of a reader: two sessions in a row never send
 * two requests to one host closer than the delay of the host.
 */
public class HostThrottle {

    private final Map<String, Long> nextRequestNanos = new HashMap<>();

    /**
     * Waits until a request to the host is allowed.
     *
     * @param origin the origin of the host
     * @throws InterruptedException when the thread is interrupted
     */
    public void await(String origin) throws InterruptedException {
        long wait;
        synchronized (this) {
            wait = nextRequestNanos.getOrDefault(origin, Long.MIN_VALUE);
        }
        long remaining = wait == Long.MIN_VALUE ? 0 : wait - System.nanoTime();
        if (remaining > 0) {
            Thread.sleep(Duration.ofNanos(remaining));
        }
    }

    /**
     * Records the end of a request to the host.
     *
     * @param origin the origin of the host
     * @param delay the delay before the next request to the host
     */
    public synchronized void done(String origin, Duration delay) {
        nextRequestNanos.put(origin, System.nanoTime() + delay.toNanos());
    }
}
