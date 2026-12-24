package org.open4goods.nudgerfrontapi.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mockito;
import org.open4goods.model.RolesConstants;
import org.open4goods.nudgerfrontapi.config.properties.GoogleSsoProperties;
import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties;
import org.open4goods.nudgerfrontapi.controller.advice.GlobalExceptionHandler;
import org.open4goods.nudgerfrontapi.controller.api.AdminController;
import org.open4goods.nudgerfrontapi.controller.api.QuestionsEditorController;
import org.open4goods.nudgerfrontapi.controller.auth.AuthController;
import org.open4goods.nudgerfrontapi.service.auth.GoogleIdentityService;
import org.open4goods.nudgerfrontapi.service.auth.JwtService;
import org.open4goods.nudgerfrontapi.service.auth.ServiceLoginService;
import org.open4goods.nudgerfrontapi.service.question.QuestionMapper;
import org.open4goods.nudgerfrontapi.service.question.QuestionService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.cache.CacheManager;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit.jupiter.web.SpringJUnitWebConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import com.jayway.jsonpath.JsonPath;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import jakarta.servlet.http.Cookie;

/**
 * HTTP-level tests of the beta service login (GOU-4879) through the real {@link WebSecurityConfig} chain, the real
 * {@link AuthController} and the real editor controllers, one context per Spring profile set. Every context enables the
 * login with a valid fingerprint unless it says otherwise: only the profiles close it.
 */
@SpringJUnitWebConfig(ServiceLoginSecurityTest.SecurityTestConfig.class)
@ActiveProfiles({ "nudger", "beta" })
@TestPropertySource(properties = {
        "front.security.enabled=true",
        "front.security.jwt-secret=service-login-test-placeholder-signing-value",
        "front.security.service-login.enabled=true"
})
@ExtendWith(OutputCaptureExtension.class)
class ServiceLoginSecurityTest {

    private static final String LOGIN = "/auth/service";
    private static final String TOKEN_HEADER = "X-Service-Token";
    private static final String TOKEN = "test-service-token";
    private static final String FINGERPRINT = sha256(TOKEN);

    @Autowired
    private WebApplicationContext context;

    @Autowired
    private JwtDecoder jwtDecoder;

    @DynamicPropertySource
    static void fingerprint(DynamicPropertyRegistry registry) {
        registry.add("front.security.service-login.token-sha256", () -> FINGERPRINT);
    }

    @Test
    void goodTokenOpensAReadOnlySessionOfThirtyMinutesWithoutRefreshToken(CapturedOutput output) throws Exception {
        String body = mockMvc(context).perform(post(LOGIN).header(TOKEN_HEADER, TOKEN))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(jsonPath("$.length()").value(1))
                .andReturn().getResponse().getContentAsString();

        Jwt jwt = jwtDecoder.decode(JsonPath.read(body, "$.accessToken"));
        assertThat(jwt.getSubject()).isEqualTo("qa-service");
        assertThat(jwt.getClaimAsStringList("roles")).containsExactly(RolesConstants.ROLE_ADMIN_READ);
        assertThat(jwt.getClaimAsString(JwtService.AMR_CLAIM)).isEqualTo("service");
        assertThat(jwt.getClaimAsString("token_use")).isEqualTo("access");
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(30));
        assertThat(output).doesNotContain(TOKEN).doesNotContain(FINGERPRINT).doesNotContain(jwt.getTokenValue());
    }

    @Test
    void missingBlankOrWrongTokenIsUnauthorizedAndNeverLogged(CapturedOutput output) throws Exception {
        MockMvc mockMvc = mockMvc(context);
        mockMvc.perform(post(LOGIN)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(LOGIN).header(TOKEN_HEADER, " ")).andExpect(status().isUnauthorized());
        mockMvc.perform(post(LOGIN).header(TOKEN_HEADER, TOKEN + "x")).andExpect(status().isUnauthorized());
        // Neither the fingerprint, nor the token outside its header, opens a session.
        mockMvc.perform(post(LOGIN).header(TOKEN_HEADER, FINGERPRINT)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(LOGIN).param(TOKEN_HEADER, TOKEN)).andExpect(status().isUnauthorized());

        assertThat(output).contains("Service login refused (401)").doesNotContain(TOKEN).doesNotContain(FINGERPRINT);
    }

    @Test
    void serviceSessionCannotBeRefreshed() throws Exception {
        mockMvc(context).perform(post("/auth/refresh").cookie(new Cookie("refresh-token", session())))
                .andExpect(status().isUnauthorized())
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    }

    @Test
    void serviceSessionIsForbiddenOnActuatorCacheResetAndEditorRoutes() throws Exception {
        String bearer = "Bearer " + session();
        MockMvc mockMvc = mockMvc(context);
        mockMvc.perform(get("/actuator").header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isForbidden());
        mockMvc.perform(get("/actuator/env").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/cache/reset").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/questions/editor").param("edition", "fr-FR")
                .header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isForbidden());
        mockMvc.perform(post("/questions/editor/q1/approve").param("edition", "fr-FR")
                .header(HttpHeaders.AUTHORIZATION, bearer)).andExpect(status().isForbidden());
    }

    @Test
    void onlyTheBetaYamlEnablesTheLogin() throws IOException {
        assertThat(yamlValue("application.yml")).isEqualTo(false);
        assertThat(yamlValue("application-beta.yml")).isEqualTo(true);
    }

    @Test
    void sessionLongerThanThirtyMinutesPreventsTheStartup() {
        ApplicationContextRunner runner = new ApplicationContextRunner()
                .withUserConfiguration(PropertiesOnly.class)
                .withPropertyValues("front.security.jwt-secret=service-login-test-placeholder-signing-value");
        runner.withPropertyValues("front.security.service-login.session-duration=30m")
                .run(started -> assertThat(started).hasNotFailed());
        runner.withPropertyValues("front.security.service-login.session-duration=31m")
                .run(started -> assertThat(started).hasFailed().getFailure()
                        .rootCause().hasMessageContaining("must not exceed 30 minutes"));
    }

    @Nested
    @ActiveProfiles(profiles = { "nudger", "prod" }, inheritProfiles = false)
    class InProduction {

        @Autowired
        private WebApplicationContext nestedContext;

        @Test
        void enabledLoginWithAValidFingerprintIsNotFound() throws Exception {
            assertNotFound(nestedContext);
        }
    }

    @Nested
    @ActiveProfiles(profiles = { "nudger", "beta", "prod" }, inheritProfiles = false)
    class WithBetaAndProdProfiles {

        @Autowired
        private WebApplicationContext nestedContext;

        @Test
        void enabledLoginWithAValidFingerprintIsNotFound() throws Exception {
            assertNotFound(nestedContext);
        }
    }

    @Nested
    @ActiveProfiles(inheritProfiles = false)
    class WithoutProfile {

        @Autowired
        private WebApplicationContext nestedContext;

        @Test
        void enabledLoginWithAValidFingerprintIsNotFound() throws Exception {
            assertThat(nestedContext.getEnvironment().getActiveProfiles()).isEmpty();
            assertNotFound(nestedContext);
        }
    }

    /** The beta before the secret is rendered. */
    @Nested
    class WithoutValidFingerprint {

        @Test
        void blankOrMalformedFingerprintIsNotFound() {
            for (String fingerprint : List.of("", " ", "revoked", FINGERPRINT.substring(1), FINGERPRINT + "0")) {
                assertDisabled(true, fingerprint);
            }
        }

        @Test
        void switchedOffLoginIsNotFound() {
            assertDisabled(false, FINGERPRINT);
        }

        private void assertDisabled(boolean enabled, String fingerprint) {
            SecurityProperties properties = new SecurityProperties();
            properties.getServiceLogin().setEnabled(enabled);
            properties.getServiceLogin().setTokenSha256(fingerprint);
            AuthController controller = new AuthController(null, null,
                    new ServiceLoginService(properties, context.getEnvironment(), context.getBean(JwtService.class)));
            assertThat(controller.loginAsService(TOKEN).getStatusCode().value()).as(fingerprint).isEqualTo(404);
        }
    }

    private String session() {
        return context.getBean(ServiceLoginService.class).login(TOKEN);
    }

    private static void assertNotFound(WebApplicationContext context) throws Exception {
        assertThat(context.getBean(SecurityProperties.class).getServiceLogin().isEnabled()).isTrue();
        assertThat(context.getBean(SecurityProperties.class).getServiceLogin().getTokenSha256()).isEqualTo(FINGERPRINT);
        mockMvc(context).perform(post(LOGIN).header(TOKEN_HEADER, TOKEN)).andExpect(status().isNotFound());
        mockMvc(context).perform(post(LOGIN)).andExpect(status().isNotFound());
    }

    private static MockMvc mockMvc(WebApplicationContext context) {
        return MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    private static Object yamlValue(String file) throws IOException {
        return new YamlPropertySourceLoader().load(file, new ClassPathResource(file)).stream()
                .map(source -> source.getProperty("front.security.service-login.enabled"))
                .filter(value -> value != null).findFirst().orElse(null);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(SecurityProperties.class)
    static class PropertiesOnly {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableConfigurationProperties({ SecurityProperties.class, GoogleSsoProperties.class })
    @Import({ WebSecurityConfig.class, SharedTokenFilter.class, AuthController.class, JwtService.class,
            GoogleIdentityService.class, ServiceLoginService.class, AdminController.class,
            QuestionsEditorController.class, GlobalExceptionHandler.class, EditionWebConfig.class })
    static class SecurityTestConfig {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        CacheManager cacheManager() {
            return new ConcurrentMapCacheManager();
        }

        @Bean
        QuestionService questionService() {
            return Mockito.mock(QuestionService.class);
        }

        @Bean
        QuestionMapper questionMapper() {
            return Mockito.mock(QuestionMapper.class);
        }
    }
}
