package org.open4goods.ui.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.ui.config.yml.UiConfig;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

/**
 * Access rules of {@link WebSecurityConfig} with {@code web-authentication: true}, the beta setting of
 * beta.static.nudger.fr: the front's IPX reads images, videos and PDFs without a session, so only {@code GET}
 * on those three paths is anonymous; every other route stays behind authentication (GOU-4034).
 */
@SpringJUnitWebConfig(WebSecurityConfigWebAuthenticationTest.TestConfig.class)
@TestPropertySource(properties = {
        "o4g.actuator.monitor.username=monitor",
        "o4g.actuator.monitor.password=monitor-secret"
})
class WebSecurityConfigWebAuthenticationTest {

    @Autowired
    private WebApplicationContext context;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @Test
    void resourcesAreAnonymousForGet() throws Exception {
        mockMvc.perform(get("/images/lave-linge-bosch_3f2a9c.webp")).andExpect(status().isOk());
        mockMvc.perform(get("/videos/notice_8b1d4e.mp4")).andExpect(status().isOk());
        mockMvc.perform(get("/pdfs/fiche-eprel_c0ffee.pdf")).andExpect(status().isOk());
    }

    @Test
    void writingAResourceStillNeedsAuthentication() throws Exception {
        assertRefused(post("/images/lave-linge-bosch_3f2a9c.webp"));
    }

    @Test
    void otherRoutesStillNeedAuthentication() throws Exception {
        assertRefused(get("/"));
        assertRefused(get("/opendata/gtin-open-data.zip"));
        assertRefused(get("/actuator/health"));
    }

    private void assertRefused(RequestBuilder request) throws Exception {
        int status = mockMvc.perform(request).andReturn().getResponse().getStatus();
        assertThat(status).isIn(401, 403);
    }

    @Configuration
    @EnableWebMvc
    @Import({ WebSecurityConfig.class, ProbeController.class })
    static class TestConfig {

        @Bean
        UiConfig uiConfig() {
            UiConfig config = new UiConfig();
            config.getWebConfig().setWebAuthentication(true);
            return config;
        }
    }

    /** Stand-ins for the real endpoints: only the security rules in front of them are under test. */
    @RestController
    static class ProbeController {

        @GetMapping({ "/images/{name}", "/videos/{name}", "/pdfs/{name}" })
        String resource(@PathVariable String name) {
            return name;
        }

        @PostMapping("/images/{name}")
        String writeImage(@PathVariable String name) {
            return name;
        }

        @GetMapping({ "/", "/opendata/{name}", "/actuator/health" })
        String other() {
            return "ok";
        }
    }
}
