package org.open4goods.services.opendata.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.Test;

class GenerationDurationWatchTest {

    private final AtomicLong clock = new AtomicLong(0);

    @Test
    void warnsOnceBeyondTheBoundWithoutStoppingThePass() {
        GenerationDurationWatch watch = new GenerationDurationWatch(Duration.ofHours(20), clock::get);
        watch.progress("Open data main pass: 100 / 200 products read (50.0 %)");

        clock.set(Duration.ofHours(20).toNanos());
        assertThat(watch.check()).isNull();

        clock.set(Duration.ofHours(20).plusMinutes(1).toNanos());
        assertThat(watch.check()).isEqualTo("Open data generation still running after 20h01m00s (bound 20h00m00s, "
                + "not stopped): Open data main pass: 100 / 200 products read (50.0 %)");

        clock.set(Duration.ofHours(23).toNanos());
        watch.progress("R2 publication");
        assertThat(watch.check()).isNull();
    }

    @Test
    void noAlertWhenTheBoundIsDisabled() {
        GenerationDurationWatch zero = new GenerationDurationWatch(Duration.ZERO, clock::get);
        GenerationDurationWatch none = new GenerationDurationWatch(null, clock::get);
        clock.set(Duration.ofDays(3).toNanos());

        assertThat(zero.check()).isNull();
        assertThat(none.check()).isNull();
    }

    @Test
    void summaryListsTheTotalAndEachStep() {
        GenerationDurationWatch watch = new GenerationDurationWatch(Duration.ofHours(20), clock::get);
        assertThat(watch.summary()).isEqualTo("Open data generation ended in 0h00m00s (no step finished)");

        watch.step("main pass", Duration.ofMinutes(955));
        watch.step("impact pass", Duration.ofSeconds(173));
        watch.step("publication", Duration.ofSeconds(3572));
        watch.outcome("succeeded");
        clock.set(Duration.ofMinutes(1018).toNanos());

        assertThat(watch.summary()).isEqualTo("Open data generation succeeded in 16h58m00s (main pass 15h55m00s, "
                + "impact pass 0h02m53s, publication 0h59m32s)");
    }
}
