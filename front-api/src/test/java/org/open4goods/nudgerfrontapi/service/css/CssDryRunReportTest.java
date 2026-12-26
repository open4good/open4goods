package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.EnumMap;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

class CssDryRunReportTest {

    @Test
    void reportsEligibleExaminedAndReasonsPerVertical() {
        Map<CssExclusionReason, Long> tv = new EnumMap<>(CssExclusionReason.class);
        tv.put(CssExclusionReason.NOT_ENOUGH_MERCHANT_DOMAINS, 7L);
        tv.put(CssExclusionReason.NO_IMAGE, 1L);
        Map<String, CssDryRunReport.VerticalReport> verticals = new TreeMap<>();
        verticals.put("tv", new CssDryRunReport.VerticalReport(10, 3, tv,
                new CssDryRunReport.ImageReport(1, 4, 2), new CssHeadlineStock(3, 2, 1, 0, 6),
                Map.of("shop-a.fr", 1L, "shop-b.fr", 2L),
                Map.of("shop-a.fr", new CssHeadlineDelivery(1, 0, 0, 0, 0), "shop-b.fr",
                        new CssHeadlineDelivery(1, 1, 1, 1, 1))));
        verticals.put("fridge", new CssDryRunReport.VerticalReport(5, 5, new EnumMap<>(CssExclusionReason.class),
                null, new CssHeadlineStock(1, 4, 0, 0, 0), Map.of("shop-a.fr", 4L),
                Map.of("shop-a.fr", new CssHeadlineDelivery(0, 5, 0, 0, 2))));
        CssDryRunReport report = new CssDryRunReport("2026-11-10T10:00:00Z", verticals);

        assertThat(report.examined()).isEqualTo(15);
        assertThat(report.eligible()).isEqualTo(8);
        assertThat(report.toMarkdown())
                .contains("**8** / 15")
                .contains("| tv | 10 | 3 | 1 | 4 | 2 | NOT_ENOUGH_MERCHANT_DOMAINS: 7, NO_IMAGE: 1 |")
                .contains("| fridge | 5 | 5 | - | - | - |")
                .contains("| tv | 3 | 6 | 2 | 1 | 0 |").contains("| fridge | 1 | 0 | 4 | 0 | 0 |")
                // Every vertical together, the heaviest source first
                .contains("| shop-a.fr | 5 |\n| shop-b.fr | 2 |\n")
                .endsWith("| shop-a.fr | 8 | 1 | 5 | 0 | 0 | 2 |\n| shop-b.fr | 5 | 1 | 1 | 1 | 1 | 1 |\n"
                        + "| **All** | 13 | 2 | 6 | 1 | 1 | 3 |\n");
    }
}
