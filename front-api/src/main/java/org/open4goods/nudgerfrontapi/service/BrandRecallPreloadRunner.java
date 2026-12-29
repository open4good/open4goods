package org.open4goods.nudgerfrontapi.service;

import org.open4goods.brand.service.BrandRecallService;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Starts the loads of the product recalls once front-api is ready (GOU-5498), so that the first brand page rendered
 * after a restart, then kept by the CDN, is not missing them. The loads run on the threads of
 * {@link BrandRecallService}: the startup neither waits for them nor fails with them.
 * <p>
 * Not in the {@code local} profile, which starts without network: the first call starts the loads there.
 */
@Component
@Profile("!local")
public class BrandRecallPreloadRunner {

    private final BrandRecallService brandRecallService;

    public BrandRecallPreloadRunner(BrandRecallService brandRecallService) {
        this.brandRecallService = brandRecallService;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        brandRecallService.preload();
    }
}
