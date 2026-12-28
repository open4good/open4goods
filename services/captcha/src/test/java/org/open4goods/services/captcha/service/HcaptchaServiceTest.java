package org.open4goods.services.captcha.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.services.captcha.config.HcaptchaProperties;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseActions;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

public class HcaptchaServiceTest {

    private static final String ROLE = "ROLE_CAPTCHA_VERIFIED";

    private MockRestServiceServer server;
    private HcaptchaService hcaptchaService;

    @BeforeEach
    public void setUp() {
        HcaptchaProperties captchaProperties = new HcaptchaProperties();
        captchaProperties.setSecretKey("dummySecret");
        captchaProperties.setValidRole(ROLE);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("user", "pass", new ArrayList<>()));

        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        hcaptchaService = new HcaptchaService(captchaProperties, builder);
    }

    @AfterEach
    public void tearDown() {
        SecurityContextHolder.clearContext();
        server.verify();
    }

    @Test
    public void testVerifyRecaptchaSuccess() {
        expectVerification()
                .andExpect(content().json("{\"secret\":\"dummySecret\",\"response\":\"dummyResponse\",\"remoteip\":\"127.0.0.1\"}"))
                .andRespond(withSuccess("{\"success\":true,\"hostname\":\"nudger.fr\"}", MediaType.APPLICATION_JSON));

        assertThatCode(this::verify).doesNotThrowAnyException();

        assertThat(authorities()).containsExactly(ROLE);
    }

    @Test
    public void testVerifyRecaptchaFailure() {
        expectVerification().andRespond(withSuccess(
                "{\"success\":false,\"error-codes\":[\"missing-input-response\"]}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(this::verify).isInstanceOf(SecurityException.class)
                .hasMessageContaining("missing-input-response");
        assertThat(authorities()).isEmpty();
    }

    /** An unavailable hCaptcha is not a refused captcha: callers answer 400 to a SecurityException only. */
    @Test
    public void testHttpErrorIsNotACaptchaRefusal() {
        expectVerification().andRespond(withServerError());

        assertThatThrownBy(this::verify).isInstanceOf(HttpServerErrorException.InternalServerError.class);
        assertThat(authorities()).isEmpty();
    }

    @Test
    public void testTimeoutIsNotACaptchaRefusal() {
        expectVerification().andRespond(withException(new SocketTimeoutException("Read timed out")));

        assertThatThrownBy(this::verify).isInstanceOf(ResourceAccessException.class)
                .hasCauseInstanceOf(SocketTimeoutException.class);
        assertThat(authorities()).isEmpty();
    }

    private ResponseActions expectVerification() {
        return server.expect(requestTo("https://api.hcaptcha.com/siteverify"
                        + "?secret=dummySecret&response=dummyResponse&remoteip=127.0.0.1"))
                .andExpect(method(HttpMethod.POST));
    }

    private void verify() {
        hcaptchaService.verifyRecaptcha("127.0.0.1", "dummyResponse");
    }

    private static List<String> authorities() {
        return SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                .map(GrantedAuthority::getAuthority).toList();
    }
}
