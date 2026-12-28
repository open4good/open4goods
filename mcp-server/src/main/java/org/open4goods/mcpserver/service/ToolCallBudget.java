package org.open4goods.mcpserver.service;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

/**
 * Budget of {@code tools/call} per client address: {@code mcp.rate-limit.tool-calls-per-minute} in a fixed minute that
 * starts with its first call, and {@code mcp.rate-limit.tool-calls-per-day} in a calendar day of the server clock
 * (Paris). Every accepted call counts, whatever its outcome; a refused call uses neither.
 *
 * <p>The counters are in memory only: they restart with the server, and the addresses, their keys, are never logged,
 * measured nor sent.</p>
 */
@Service
public class ToolCallBudget {

    private static final Logger LOGGER = LoggerFactory.getLogger(ToolCallBudget.class);
    private static final long MINUTE_NANOS = TimeUnit.MINUTES.toNanos(1);

    private final int callsPerMinute;
    private final int callsPerDay;
    private final Clock clock;
    private final LongSupplier nanoTime;
    // Kept longer than the longest day (25 h, end of summer time), or a slow client would get a new day's budget.
    private final Cache<String, Counters> clients = Caffeine.newBuilder()
            .expireAfterAccess(Duration.ofHours(26))
            .maximumSize(100_000)
            .build();

    /**
     * @param properties server settings ({@code mcp.rate-limit.*})
     * @param clock      server clock, gives the day
     */
    @Autowired
    public ToolCallBudget(McpServerProperties properties, Clock clock) {
        this(properties, clock, System::nanoTime);
    }

    /**
     * @param properties server settings
     * @param clock      gives the day
     * @param nanoTime   monotonic time source of the minute, replaced in tests
     */
    public ToolCallBudget(McpServerProperties properties, Clock clock, LongSupplier nanoTime) {
        this.callsPerMinute = properties.getRateLimit().getToolCallsPerMinute();
        this.callsPerDay = properties.getRateLimit().getToolCallsPerDay();
        this.clock = clock;
        this.nanoTime = nanoTime;
    }

    /**
     * Counts a call, unless one of the two budgets is spent.
     *
     * @param client throttling key of the client address
     * @return {@code null} when the call is accepted, else why it is refused
     */
    public Refusal tryAcquire(String client) {
        if (callsPerMinute <= 0 && callsPerDay <= 0) {
            return null;
        }
        return clients.get(client, unused -> new Counters()).tryAcquire(nanoTime.getAsLong(), LocalDate.now(clock));
    }

    /** The budget that refused a call. */
    public enum Period {

        MINUTE("minute"),
        DAY("day");

        private final String tag;

        Period(String tag) {
            this.tag = tag;
        }

        /**
         * @return the metric tag value
         */
        public String tag() {
            return tag;
        }
    }

    /**
     * A refused call.
     *
     * @param period            the spent budget
     * @param limit             its calls
     * @param retryAfterSeconds seconds before the next minute, 0 for a day, which ends at midnight
     */
    public record Refusal(Period period, int limit, long retryAfterSeconds) {
    }

    /** Both counters of one client, under one lock: a call takes from the two or from none. */
    private final class Counters {

        private long minuteStart;
        private int minuteCalls;
        private boolean minuteWarned;
        private LocalDate day;
        private int dayCalls;
        private boolean dayWarned;

        synchronized Refusal tryAcquire(long now, LocalDate today) {
            // Never back: a call that read the date just before midnight may come after one that read it just after.
            if (day == null || today.isAfter(day)) {
                if (day == null) {
                    minuteStart = now;
                }
                day = today;
                dayCalls = 0;
                dayWarned = false;
            }
            if (now - minuteStart >= MINUTE_NANOS) {
                minuteStart = now;
                minuteCalls = 0;
                minuteWarned = false;
            }
            if (callsPerDay > 0 && dayCalls >= callsPerDay) {
                if (!dayWarned) {
                    dayWarned = true;
                    LOGGER.warn("MCP budget of {} tool calls per day reached by one client", callsPerDay);
                }
                return new Refusal(Period.DAY, callsPerDay, 0);
            }
            if (callsPerMinute > 0 && minuteCalls >= callsPerMinute) {
                if (!minuteWarned) {
                    minuteWarned = true;
                    LOGGER.warn("MCP budget of {} tool calls per minute reached by one client", callsPerMinute);
                }
                long wait = minuteStart + MINUTE_NANOS - now;
                return new Refusal(Period.MINUTE, callsPerMinute,
                        Math.max(1, Math.ceilDiv(wait, TimeUnit.SECONDS.toNanos(1))));
            }
            minuteCalls++;
            dayCalls++;
            return null;
        }
    }
}
