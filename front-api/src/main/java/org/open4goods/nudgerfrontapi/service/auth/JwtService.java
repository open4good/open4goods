package org.open4goods.nudgerfrontapi.service.auth;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.open4goods.nudgerfrontapi.config.properties.GoogleSsoProperties;
import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties;
import org.open4goods.nudgerfrontapi.service.exception.GoogleIdentityVerificationException;
import org.open4goods.nudgerfrontapi.utils.EmailMaskUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

/**
 * Utility service to issue and validate JWT tokens for the frontend API.
 * <p>
 * The service wraps Spring Security's encoder/decoder beans and centralises claim construction so controllers
 * and filters keep a single source of truth for token lifetimes and payloads.
 * </p>
 */
@Service
public class JwtService {

    /** Authentication Method Reference claim identifying how a session's roles were established. */
    public static final String AMR_CLAIM = "amr";

    /**
     * Marks a session established through Google SSO. Its roles come from the allowlist rather than
     * from credentials we control, so every refresh re-checks {@link GoogleSsoProperties#rolesFor(String)}
     * instead of trusting the roles embedded at login time.
     */
    public static final String AMR_GOOGLE_SSO = "google-sso";

    /**
     * Marks the read-only session of the beta service login ({@link ServiceLoginService}, GOU-4879): an access token
     * alone, refused by {@link #validateRefreshToken(String)} so that it never becomes a longer session.
     */
    public static final String AMR_SERVICE = "service";

    /**
     * Claim carried by the access tokens alone (GOU-4884): both tokens are otherwise signed with the same claims, so
     * {@link #validateRefreshToken(String)} refuses any token holding it, and the resource server refuses any bearer
     * token whose value is not {@value #TOKEN_USE_ACCESS} (GOU-4893). Refresh tokens stay without it: requiring a value
     * on them would log out every session opened before the claim existed.
     */
    public static final String TOKEN_USE_CLAIM = "token_use";

    /** Value of {@link #TOKEN_USE_CLAIM} on every access token, the service session included. */
    public static final String TOKEN_USE_ACCESS = "access";

    private static final String AMR_PASSWORD = "pwd";

    private final JwtEncoder encoder;
    private final JwtDecoder decoder;
    private final SecurityProperties properties;
    private final GoogleSsoProperties googleSsoProperties;

    public JwtService(JwtEncoder encoder, JwtDecoder decoder, SecurityProperties properties,
            GoogleSsoProperties googleSsoProperties) {
        this.encoder = encoder;
        this.decoder = decoder;
        this.properties = properties;
        this.googleSsoProperties = googleSsoProperties;
    }

    /**
     * Expose the current security properties (mainly used for configuration endpoints).
     */
    public SecurityProperties getProperties() {
        return properties;
    }

    /**
     * Generate an access token for the given authentication.
     *
     * @param auth authenticated principal
     * @return signed JWT containing the principal username and authorities, marked by {@value #TOKEN_USE_CLAIM}
     */
    public String generateAccessToken(Authentication auth) {
        return issueAccessToken(auth, properties.getAccessTokenExpiry());
    }

    /**
     * Generate a refresh token for the given authentication.
     *
     * @param auth authenticated principal
     * @return signed JWT usable to request a new access token
     */
    public String generateRefreshToken(Authentication auth) {
        return sign(claims(auth, properties.getRefreshTokenExpiry()));
    }

    /**
     * Generate the access token of a beta service session. No refresh token exists for it.
     *
     * @param auth     authenticated service principal, with {@link #AMR_SERVICE} as details
     * @param validity validity of the session
     * @return signed JWT containing the principal name, its authorities and {@code amr=service}
     */
    String generateServiceAccessToken(Authentication auth, Duration validity) {
        return issueAccessToken(auth, validity);
    }

    private String issueAccessToken(Authentication auth, Duration validity) {
        return sign(claims(auth, validity).claim(TOKEN_USE_CLAIM, TOKEN_USE_ACCESS));
    }

    private JwtClaimsSet.Builder claims(Authentication auth, Duration validity) {
        Instant now = Instant.now();
        return JwtClaimsSet.builder()
                .subject(auth.getName())
                .claim("roles", auth.getAuthorities().stream()
                        .map(GrantedAuthority::getAuthority).toList())
                .claim(AMR_CLAIM, amrOf(auth))
                .issuedAt(now)
                .expiresAt(now.plus(validity));
    }

    private String sign(JwtClaimsSet.Builder claims) {
        JwsHeader header = JwsHeader.with(() -> "HS256").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    private String amrOf(Authentication auth) {
        Object details = auth.getDetails();
        return AMR_GOOGLE_SSO.equals(details) || AMR_SERVICE.equals(details) ? details.toString() : AMR_PASSWORD;
    }

    /**
     * Validate a refresh token and rebuild the authentication it carries.
     * <p>
     * A session established through Google SSO ({@value #AMR_GOOGLE_SSO}, per the {@value #AMR_CLAIM}
     * claim) has its roles re-checked against {@link GoogleSsoProperties#rolesFor(String)} on every
     * refresh: an email removed from the allowlist revokes the session immediately instead of waiting
     * for the refresh token's own expiry, and a reduced allowlist only grants the remaining roles.
     * Password sessions are not allowlist-backed, so their roles claim is trusted as-is.
     * </p>
     * <p>
     * An access token, recognised by its {@value #TOKEN_USE_CLAIM} claim, is refused: sent as a refresh token, it would
     * be exchanged for a session of several days (GOU-4884). A service session ({@value #AMR_SERVICE}) is refused on
     * its own claim too, whatever the token (GOU-4879).
     * </p>
     *
     * @param token refresh token value
     * @return authentication rebuilt from the token's subject and (possibly narrowed) roles claim
     * @throws GoogleIdentityVerificationException if a Google SSO session's email is no longer allowlisted
     * @throws BadJwtException if the token is an access token or belongs to a service session
     */
    public Authentication validateRefreshToken(String token) {
        Jwt jwt = decoder.decode(token);
        String subject = jwt.getSubject();
        List<String> roles = jwt.getClaimAsStringList("roles");
        List<String> tokenRoles = roles == null ? List.of() : roles;
        String amr = jwt.getClaimAsString(AMR_CLAIM);

        if (AMR_SERVICE.equals(amr)) {
            throw new BadJwtException("A service session cannot be refreshed");
        }
        if (jwt.hasClaim(TOKEN_USE_CLAIM)) {
            throw new BadJwtException("An access token cannot be used as a refresh token");
        }

        List<String> effectiveRoles = tokenRoles;
        if (AMR_GOOGLE_SSO.equals(amr)) {
            List<String> allowlisted = googleSsoProperties.rolesFor(subject);
            if (allowlisted.isEmpty()) {
                throw new GoogleIdentityVerificationException(
                        "Email no longer present in the Google SSO role allowlist: "
                                + EmailMaskUtils.mask(subject));
            }
            effectiveRoles = tokenRoles.stream().filter(allowlisted::contains).toList();
        }

        List<GrantedAuthority> authorities = effectiveRoles.stream()
                .<GrantedAuthority>map(SimpleGrantedAuthority::new).toList();
        UsernamePasswordAuthenticationToken auth =
                new UsernamePasswordAuthenticationToken(subject, "N/A", authorities);
        auth.setDetails(amr);
        return auth;
    }
}
