package org.open4goods.nudgerfrontapi.service.css;

import java.util.concurrent.atomic.AtomicBoolean;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Starts one CSS dry run once the application is ready (GOU-4484), through the same path as
 * {@code POST /admin/css/dry-run} ({@link CssDryRunService#start()}): same background thread, same files, no Google
 * client.
 * <p>
 * Exists only with {@code front.css.enabled=true} and {@code front.css.dry-run-on-startup=true}. Ops sets both, restarts
 * front-api, reads {@code report.json} in {@code front.css.output-directory}, then sets the startup option back to
 * {@code false}. A failure of the run ends in an ERROR log line and never fails the startup.
 */
@Component
@ConditionalOnProperty(prefix = "front.css", name = { "enabled", "dry-run-on-startup" }, havingValue = "true")
public class CssDryRunStartupRunner {

    private static final Logger LOGGER = LoggerFactory.getLogger(CssDryRunStartupRunner.class);

    private final CssDryRunService dryRunService;
    private final AtomicBoolean started = new AtomicBoolean();

    /**
     * @param dryRunService the CSS dry run
     */
    public CssDryRunStartupRunner(CssDryRunService dryRunService) {
        this.dryRunService = dryRunService;
    }

    /**
     * Starts the run in the background and returns at once; later events are ignored.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!started.compareAndSet(false, true)) {
            return;
        }
        if (dryRunService.start()) {
            LOGGER.info("CSS dry run started at startup (front.css.dry-run-on-startup=true)");
        } else {
            LOGGER.warn("CSS dry run at startup skipped: a run is already in progress");
        }
    }
}
