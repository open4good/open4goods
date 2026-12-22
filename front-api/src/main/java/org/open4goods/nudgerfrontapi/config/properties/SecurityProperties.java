package org.open4goods.nudgerfrontapi.config.properties;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.hibernate.validator.constraints.time.DurationMax;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Configuration properties to enable or disable Spring Security for the
 * frontend API.
 */
@Validated
@ConfigurationProperties(prefix = "front.security")
public class SecurityProperties {

    /**
     * Whether Spring Security is enabled.
     */
    private boolean enabled = true;

    /**
     * List of origins allowed for CORS requests.
     */
    private List<String> corsAllowedHosts = new ArrayList<>();

    /**
     * Secret key used to sign JWT tokens.
     */
    @NotBlank(message = "front.security.jwt-secret must be provided")
    @Size(min = 33, message = "front.security.jwt-secret must contain more than 32 characters")
    private String jwtSecret;

    /**
     * Shared secret expected in the {@code X-Shared-Token} header for
     * authenticated requests.
     */
    private String sharedToken;

    /**
     * Key of the Metriks workflow (GOU-4498), presented raw in the {@code Authorization} header. It grants
     * {@code ROLE_METRIKS} alone, and only on a {@code /api/metriks/<segment>} path ({@code MetriksKeyFilter}).
     * Absent or blank (the default), no Metriks key is accepted. Rendered by Ops, never committed, never logged.
     */
    private String metriksKey;

    /**
     * Access token validity duration.
     */
    private Duration accessTokenExpiry = Duration.ofMinutes(15);

    /**
     * Refresh token validity duration.
     */
    private Duration refreshTokenExpiry = Duration.ofDays(7);

    /**
     * Whether authentication cookies must be flagged {@code Secure}. Defaults to
     * {@code true}; only disable for local HTTP development.
     */
    private boolean cookieSecure = true;

    /**
     * {@code SameSite} attribute applied to authentication cookies.
     */
    private String cookieSameSite = "Lax";

    /**
     * Beta service login (GOU-4879), off by default.
     */
    @Valid
    private final ServiceLogin serviceLogin = new ServiceLogin();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<String> getCorsAllowedHosts() {
        return corsAllowedHosts;
    }

    public void setCorsAllowedHosts(List<String> corsAllowedHosts) {
        this.corsAllowedHosts = corsAllowedHosts;
    }

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret;
    }

    public String getSharedToken() {
        return sharedToken;
    }

    public void setSharedToken(String sharedToken) {
        this.sharedToken = sharedToken;
    }

    public String getMetriksKey() {
        return metriksKey;
    }

    public void setMetriksKey(String metriksKey) {
        this.metriksKey = metriksKey;
    }

    public Duration getAccessTokenExpiry() {
        return accessTokenExpiry;
    }

    public void setAccessTokenExpiry(Duration accessTokenExpiry) {
        this.accessTokenExpiry = accessTokenExpiry;
    }

    public Duration getRefreshTokenExpiry() {
        return refreshTokenExpiry;
    }

    public void setRefreshTokenExpiry(Duration refreshTokenExpiry) {
        this.refreshTokenExpiry = refreshTokenExpiry;
    }

    public boolean isCookieSecure() {
        return cookieSecure;
    }

    public void setCookieSecure(boolean cookieSecure) {
        this.cookieSecure = cookieSecure;
    }

    public String getCookieSameSite() {
        return cookieSameSite;
    }

    public void setCookieSameSite(String cookieSameSite) {
        this.cookieSameSite = cookieSameSite;
    }

    public ServiceLogin getServiceLogin() {
        return serviceLogin;
    }

    /**
     * Read-only service login of the beta ({@code POST /auth/service}, GOU-4879). These properties are not enough to
     * open it: {@code ServiceLoginService} also requires the {@code beta} profile without the {@code prod} one.
     */
    public static class ServiceLogin {

        /**
         * Switch of the service login. {@code true} in {@code application-beta.yml} only.
         */
        private boolean enabled = false;

        /**
         * SHA-256 of the service token, 64 hexadecimal characters; the token itself is never known here. Any other
         * value (blank by default) keeps the login closed. Rendered by Ops, never committed.
         */
        private String tokenSha256 = "";

        /**
         * Validity of the session, without refresh. Above 30 minutes, the application does not start.
         */
        @DurationMin(seconds = 1, message = "front.security.service-login.session-duration must be positive")
        @DurationMax(minutes = 30, message = "front.security.service-login.session-duration must not exceed 30 minutes")
        private Duration sessionDuration = Duration.ofMinutes(30);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getTokenSha256() {
            return tokenSha256;
        }

        public void setTokenSha256(String tokenSha256) {
            this.tokenSha256 = tokenSha256;
        }

        public Duration getSessionDuration() {
            return sessionDuration;
        }

        public void setSessionDuration(Duration sessionDuration) {
            this.sessionDuration = sessionDuration;
        }
    }
}
