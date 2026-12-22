package org.open4goods.nudgerfrontapi.service.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.regex.Pattern;

import org.open4goods.model.RolesConstants;
import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties;
import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties.ServiceLogin;
import org.open4goods.nudgerfrontapi.service.exception.ServiceLoginDisabledException;
import org.open4goods.nudgerfrontapi.service.exception.ServiceTokenRejectedException;
import org.springframework.core.env.Environment;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Service;

/**
 * Opens the read-only service session of the beta (GOU-4879), used by QA to check the admin pages without Google SSO.
 * <ul>
 * <li>It exists only when {@code front.security.service-login.enabled} is on, the configured fingerprint is a valid
 * SHA-256, the {@code beta} profile is active and the {@code prod} one is not. The profiles are set by
 * {@code jvm-launch.sh}: a configuration mistake alone never opens it in production.</li>
 * <li>front-api knows the SHA-256 of the token only, never the token.</li>
 * <li>The session holds {@link RolesConstants#ROLE_ADMIN_READ} alone, lasts 30 minutes at most and cannot be
 * refreshed.</li>
 * </ul>
 * Neither the token nor its fingerprint may reach a log or an exception message.
 */
@Service
public class ServiceLoginService {

    /** Subject of every service session. */
    static final String SUBJECT = "qa-service";

    private static final String BETA_PROFILE = "beta";
    private static final String PROD_PROFILE = "prod";
    private static final Pattern SHA_256_HEX = Pattern.compile("[0-9a-fA-F]{64}");

    private final ServiceLogin properties;
    private final Environment environment;
    private final JwtService jwtService;

    public ServiceLoginService(SecurityProperties securityProperties, Environment environment, JwtService jwtService) {
        this.properties = securityProperties.getServiceLogin();
        this.environment = environment;
        this.jwtService = jwtService;
    }

    /**
     * Exchange the service token for a read-only access token.
     *
     * @param token token presented by the caller, may be null
     * @return signed access token, the only token of the session
     * @throws ServiceLoginDisabledException when the service login does not exist in this environment
     * @throws ServiceTokenRejectedException when the token is missing or does not match the configured fingerprint
     */
    public String login(String token) {
        String fingerprint = fingerprint();
        if (!properties.isEnabled() || !isBetaOnly() || !SHA_256_HEX.matcher(fingerprint).matches()) {
            throw new ServiceLoginDisabledException();
        }
        // Checked before the comparison: a fingerprint computed by mistake from an empty value opens nothing.
        if (token == null || token.isBlank()) {
            throw new ServiceTokenRejectedException("missing token");
        }
        if (!MessageDigest.isEqual(sha256(token), HexFormat.of().parseHex(fingerprint))) {
            throw new ServiceTokenRejectedException("wrong token");
        }
        UsernamePasswordAuthenticationToken authentication = UsernamePasswordAuthenticationToken.authenticated(SUBJECT,
                null, List.of(new SimpleGrantedAuthority(RolesConstants.ROLE_ADMIN_READ)));
        authentication.setDetails(JwtService.AMR_SERVICE);
        return jwtService.generateServiceAccessToken(authentication, properties.getSessionDuration());
    }

    /** The configured fingerprint, without the line break a secret store may add. */
    private String fingerprint() {
        return properties.getTokenSha256() == null ? "" : properties.getTokenSha256().strip();
    }

    /** Active profiles only: without any, Spring's default profile must not count as the beta. */
    private boolean isBetaOnly() {
        List<String> profiles = List.of(environment.getActiveProfiles());
        return profiles.contains(BETA_PROFILE) && !profiles.contains(PROD_PROFILE);
    }

    private static byte[] sha256(String token) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is required by the Java platform", ex);
        }
    }
}
