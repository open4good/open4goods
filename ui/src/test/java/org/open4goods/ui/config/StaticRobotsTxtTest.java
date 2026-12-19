package org.open4goods.ui.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

/**
 * GOU-4536: {@code static.nudger.fr} serves this file. Google refused every product page sent by the CSS API while it
 * closed the product images.
 */
class StaticRobotsTxtTest {

    @Test
    void onlyTheImagesAreOpenAndOnlyToGoogle() throws IOException {
        List<String> rules = new ClassPathResource("static/robots.txt").getContentAsString(StandardCharsets.UTF_8)
                .lines().map(String::trim).filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();

        assertThat(rules).containsExactly("User-agent: Googlebot", "User-agent: Googlebot-Image",
                "User-agent: Storebot-Google", "Allow: /images/", "Disallow: /", "User-agent: *", "Disallow: /");
    }
}
