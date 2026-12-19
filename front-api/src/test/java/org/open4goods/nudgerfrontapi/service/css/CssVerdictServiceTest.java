package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.google.shopping.css.v1.CssProduct;
import com.google.shopping.css.v1.CssProductStatus;
import com.google.shopping.css.v1.CssProductStatus.DestinationStatus;
import com.google.shopping.css.v1.CssProductStatus.ItemLevelIssue;
import com.google.shopping.css.v1.ListCssProductsResponse;
import com.google.shopping.css.v1.ListQuotaGroupsResponse;
import com.google.shopping.css.v1.QuotaGroup;

/** Daily read of the verdict of Google (GOU-4496) with the simulated client: no network call. */
@ExtendWith(OutputCaptureExtension.class)
class CssVerdictServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-19T06:00:00Z");

    @TempDir
    Path tmp;

    private CssProperties properties;
    private final List<String> pageTokens = new ArrayList<>();
    private final List<Long> sleeps = new ArrayList<>();
    /** Pages of two products, then one page of quotas. */
    private final SimulatedCssProductsClient client = new SimulatedCssProductsClient() {
        @Override
        public ListCssProductsResponse listProducts(int pageSize, String pageToken) {
            pageTokens.add(pageToken);
            ListCssProductsResponse all = super.listProducts(pageSize, pageToken);
            int from = pageToken.isEmpty() ? 0 : Integer.parseInt(pageToken);
            int to = Math.min(all.getCssProductsCount(), from + 2);
            return ListCssProductsResponse.newBuilder().addAllCssProducts(all.getCssProductsList().subList(from, to))
                    .setNextPageToken(to < all.getCssProductsCount() ? String.valueOf(to) : "").build();
        }

        @Override
        public ListQuotaGroupsResponse listQuotaGroups(String pageToken) {
            super.listQuotaGroups(pageToken);
            return ListQuotaGroupsResponse.newBuilder().addQuotaGroups(QuotaGroup.newBuilder()
                    .setName("accounts/123/quotas/css-products-list").setQuotaUsage(3).setQuotaLimit(1000)
                    .setQuotaMinuteLimit(100)).build();
        }
    };

    @BeforeEach
    void setUp() {
        properties = new CssProperties();
        properties.setEnabled(true);
        properties.setOutputDirectory(tmp.toString());
        properties.getVerdict().setEnabled(true);
        properties.getSync().setMaxRequestsPerSecond(2);
        client.hold(product("4006381333931", status("FR", null, null), issue("image_link_broken", "FR")));
        client.hold(product("4006381333948", status(null, null, "FR"), issue("image_link_broken", null),
                issue("image_link_broken", "FR")));
        client.hold(product("4006381333955", status(null, "FR", null), issue("gtin_mismatch", "DE")));
        client.hold(product("4006381333962", status("DE", null, null)));
        client.hold(product("4006381333979", status("FR", null, "FR")));
    }

    private CssVerdictService service() {
        return new CssVerdictService(client, properties, Clock.fixed(NOW, ZoneOffset.UTC), sleeps::add);
    }

    @Test
    void readsEveryPageWritesOneLinePerGtinAndTheTotalsOnly(CapturedOutput output) throws Exception {
        CssVerdictSummary summary = service().run();

        assertThat(pageTokens).containsExactly("", "2", "4");
        assertThat(sleeps).hasSize(3).containsOnly(500L); // 2 requests/s between the 4 calls
        assertThat(summary.products()).isEqualTo(5);
        assertThat(summary.approved()).isEqualTo(1);
        assertThat(summary.disapproved()).isEqualTo(2); // a refusal wins over an approval elsewhere
        assertThat(summary.pending()).isEqualTo(1);
        assertThat(summary.noStatus()).isEqualTo(1);
        assertThat(summary.withIssues()).isEqualTo(2); // the issue applying to DE only is not counted
        assertThat(summary.issues()).containsExactly(
                new CssVerdictSummary.Issue("image_link_broken", "image_link", "disapproved", 2));
        assertThat(summary.destinations()).containsExactly("css_organic_experiences");
        assertThat(summary.quotas()).containsExactly(new CssVerdictSummary.Quota("css-products-list", 3, 1000, 100));
        assertThat(summary.failure()).isNull();

        List<String> lines = Files.readAllLines(tmp.resolve("verdict").resolve("2026-12-19.ndjson"));
        assertThat(lines).hasSize(5);
        assertThat(lines.getFirst()).contains("\"rawProvidedId\":\"4006381333931\"").contains("approvedCountries")
                .contains("itemLevelIssues").contains("lastUpdateDate").doesNotContain("attributes");
        assertThat(CssVerdictStore.of(properties).readSummary()).isEqualTo(summary);
        assertThat(Files.readString(tmp.resolve("verdict").resolve("summary.json"))).doesNotContain("40063813339");
        assertThat(client.inserted()).isEmpty();
        assertThat(client.deleted()).isEmpty();
        assertThat(output).contains("WARN").contains("CSS verdict: 5 products").contains("css_organic_experiences");
        try (var files = Files.list(tmp.resolve("verdict"))) {
            assertThat(files.map(f -> f.getFileName().toString())).containsExactlyInAnyOrder("2026-12-19.ndjson",
                    "summary.json");
        }
    }

    @Test
    void failedReadRecordsItsCauseAndKeepsTheFileOfTheDay() throws Exception {
        service().run();
        Path day = tmp.resolve("verdict").resolve("2026-12-19.ndjson");
        String before = Files.readString(day);
        client.failLists(true);

        assertThatThrownBy(() -> service().run()).isInstanceOf(CssClientException.class);

        CssVerdictSummary failed = CssVerdictStore.of(properties).readSummary();
        assertThat(failed.failure()).isEqualTo("SIMULATED_FAILURE");
        assertThat(failed.readAt()).isEqualTo(NOW.toString());
        assertThat(Files.readString(day)).isEqualTo(before);
        try (var files = Files.list(tmp.resolve("verdict"))) {
            assertThat(files.filter(f -> f.toString().endsWith(".tmp"))).isEmpty();
        }
    }

    @Test
    void filesOlderThanThirtyDaysAreDropped() throws Exception {
        Path directory = Files.createDirectories(tmp.resolve("verdict"));
        Files.writeString(directory.resolve("2026-11-19.ndjson"), "{}\n");
        Files.writeString(directory.resolve("2026-11-20.ndjson"), "{}\n");
        Files.writeString(directory.resolve("notes.ndjson"), "{}\n");

        service().run();

        assertThat(directory.resolve("2026-11-19.ndjson")).doesNotExist();
        assertThat(directory.resolve("2026-11-20.ndjson")).exists();
        assertThat(directory.resolve("notes.ndjson")).exists();
    }

    private static CssProduct product(String gtin, CssProductStatus.Builder status, ItemLevelIssue... issues) {
        for (ItemLevelIssue issue : issues) {
            status.addItemLevelIssues(issue);
        }
        status.setLastUpdateDate(com.google.protobuf.Timestamp.newBuilder().setSeconds(NOW.getEpochSecond()));
        return CssProduct.newBuilder().setName("accounts/123/cssProducts/fr~FR~" + gtin).setRawProvidedId(gtin)
                .setContentLanguage("fr").setFeedLabel("FR").setCssProductStatus(status).build();
    }

    private static CssProductStatus.Builder status(String approved, String pending, String disapproved) {
        DestinationStatus.Builder destination = DestinationStatus.newBuilder()
                .setDestination("css_organic_experiences");
        if (approved != null) {
            destination.addApprovedCountries(approved);
        }
        if (pending != null) {
            destination.addPendingCountries(pending);
        }
        if (disapproved != null) {
            destination.addDisapprovedCountries(disapproved);
        }
        return CssProductStatus.newBuilder().addDestinationStatuses(destination);
    }

    private static ItemLevelIssue issue(String code, String country) {
        ItemLevelIssue.Builder issue = ItemLevelIssue.newBuilder().setCode(code).setAttribute("image_link")
                .setServability("disapproved").setDestination("css_organic_experiences");
        if (country != null) {
            issue.addApplicableCountries(country);
        }
        return issue.build();
    }
}
