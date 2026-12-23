package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.lang.reflect.Method;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.open4goods.brand.service.BrandService;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

/**
 * Verifies the schedules of the api: feed indexation remains externally configurable, and the brand referential is
 * reloaded outside the batch.
 */
class BatchServiceSchedulingTest {

    @Test
    void fetchFeedsUsesConfigurableCron() throws NoSuchMethodException {
        Method method = BatchService.class.getMethod("fetchFeeds");

        Scheduled scheduled = method.getAnnotation(Scheduled.class);

        assertThat(scheduled).isNotNull();
        assertThat(scheduled.cron()).isEqualTo("${feed.indexation.cron:19 13 23 * * ?}");
    }

    /** A batch must read a single referential: the reload runs shortly before it, so long after the previous one. */
    @Test
    void brandReferentialIsReloadedEveryDayShortlyBeforeTheBatch() throws Exception {
        Scheduled reload = BrandService.class.getMethod("reloadReferential").getAnnotation(Scheduled.class);
        Scheduled batch = BatchService.class.getMethod("batch").getAnnotation(Scheduled.class);
        LocalDateTime midnight = LocalDate.of(2026, 12, 24).atStartOfDay();

        LocalDateTime reloadAt = next(applicationYml().resolveRequiredPlaceholders(reload.cron()), midnight);
        LocalDateTime batchAt = next(batch.cron(), midnight);

        assertThat(Duration.between(reloadAt, batchAt)).isBetween(Duration.ofHours(1), Duration.ofHours(4));
        assertThat(next(applicationYml().resolveRequiredPlaceholders(reload.cron()), reloadAt))
                .isEqualTo(reloadAt.plusDays(1));
        assertThat(reload.zone()).isEqualTo(batch.zone());
    }

    private static LocalDateTime next(String cron, LocalDateTime from) {
        return CronExpression.parse(cron).next(from);
    }

    private static StandardEnvironment applicationYml() throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);
        return environment;
    }
}
