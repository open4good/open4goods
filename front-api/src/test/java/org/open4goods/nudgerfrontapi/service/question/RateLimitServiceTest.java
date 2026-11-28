package org.open4goods.nudgerfrontapi.service.question;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.open4goods.nudgerfrontapi.config.properties.RateLimitProperties;

/**
 * Unit tests of {@link RateLimitService}.
 */
class RateLimitServiceTest {

    @Test
    void refusesBeyondTheAnonymousLimitPerMinuteAndPerClient() {
        RateLimitProperties props = new RateLimitProperties();
        props.setAnonymous(2);
        RateLimitService limiter = new RateLimitService(props);
        long now = 120_000L;

        assertThat(limiter.tryAcquire("s", "ip1", now)).isTrue();
        assertThat(limiter.tryAcquire("s", "ip1", now + 10)).isTrue();
        assertThat(limiter.tryAcquire("s", "ip1", now + 20)).isFalse();
        assertThat(limiter.tryAcquire("s", "ip2", now)).as("other client").isTrue();
        assertThat(limiter.tryAcquire("other", "ip1", now)).as("other scope").isTrue();
        assertThat(limiter.tryAcquire("s", "ip1", now + 60_000)).as("next minute").isTrue();
    }
}
