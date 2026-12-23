package org.open4goods.nudgerfrontapi.config.properties;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

/** Binds {@link CssProperties} as front-api does at startup, validation included (GOU-4949). */
class CssPropertiesBindingTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(Properties.class);

    @EnableConfigurationProperties(CssProperties.class)
    static class Properties {
    }

    @Test
    void merchantAndDeliveryRulesAreOffByDefault() {
        runner.run(context -> {
            CssProperties properties = context.getBean(CssProperties.class);
            assertThat(properties.getExcludedHeadlineMerchants()).isEmpty();
            assertThat(properties.getHeadlineMaxShippingDays()).isNull();
        });
    }

    /** An empty variable of the environment leaves the rules off. */
    @Test
    void emptyValuesLeaveTheRulesOff() {
        runner.withPropertyValues("front.css.excluded-headline-merchants=", "front.css.headline-max-shipping-days=")
                .run(context -> {
                    CssProperties properties = context.getBean(CssProperties.class);
                    assertThat(properties.getExcludedHeadlineMerchants()).isEmpty();
                    assertThat(properties.getHeadlineMaxShippingDays()).isNull();
                });
    }

    @Test
    void merchantListAndDeliveryLimitAreRead() {
        runner.withPropertyValues("front.css.excluded-headline-merchants=shop-a.fr, shop-b.fr",
                "front.css.headline-max-shipping-days=1").run(context -> {
                    CssProperties properties = context.getBean(CssProperties.class);
                    assertThat(properties.getExcludedHeadlineMerchants()).containsExactly("shop-a.fr", "shop-b.fr");
                    assertThat(properties.getHeadlineMaxShippingDays()).isEqualTo(1);
                });
    }

    /** Such a limit would delete from Google, with no guard, nearly every product of known delivery time. */
    @ParameterizedTest
    @ValueSource(ints = { 0, -1 })
    void deliveryLimitBelowOneDayStopsTheStartup(int days) {
        runner.withPropertyValues("front.css.headline-max-shipping-days=" + days)
                .run(context -> assertThat(context).hasFailed().getFailure().rootCause()
                        .hasMessageContaining("headlineMaxShippingDays"));
    }
}
