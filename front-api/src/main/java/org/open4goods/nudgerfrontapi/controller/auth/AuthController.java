package org.open4goods.nudgerfrontapi.controller.auth;

import java.time.Duration;
import java.util.List;

import org.open4goods.nudgerfrontapi.dto.auth.AuthTokensDto;
import org.open4goods.nudgerfrontapi.dto.auth.GoogleSsoLoginRequest;
import org.open4goods.nudgerfrontapi.dto.auth.LogoutResponse;
import org.open4goods.nudgerfrontapi.dto.auth.ServiceSessionDto;
import org.open4goods.nudgerfrontapi.service.auth.GoogleIdentity;
import org.open4goods.nudgerfrontapi.service.auth.GoogleIdentityService;
import org.open4goods.nudgerfrontapi.service.auth.JwtService;
import org.open4goods.nudgerfrontapi.service.auth.ServiceLoginService;
import org.open4goods.nudgerfrontapi.service.exception.GoogleIdentityVerificationException;
import org.open4goods.nudgerfrontapi.service.exception.GoogleSsoDisabledException;
import org.open4goods.nudgerfrontapi.service.exception.ServiceLoginDisabledException;
import org.open4goods.nudgerfrontapi.service.exception.ServiceTokenRejectedException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Authentication endpoints for the frontend.
 */
@RestController
@RequestMapping("/auth")
@Tag(name = "Authentication", description = "Login and refresh tokens")
public class AuthController {

    private static final Logger LOGGER = LoggerFactory.getLogger(AuthController.class);

    private final JwtService jwtService;
    private final GoogleIdentityService googleIdentityService;
    private final ServiceLoginService serviceLoginService;

    public AuthController(JwtService jwtService, GoogleIdentityService googleIdentityService,
            ServiceLoginService serviceLoginService) {
        this.jwtService = jwtService;
        this.googleIdentityService = googleIdentityService;
        this.serviceLoginService = serviceLoginService;
    }

    @PostMapping("/google")
    @Operation(
            summary = "Login with Google SSO",
            description = "Verify a Google ID token forwarded by the BFF (signature, issuer, audience, expiry, "
                    + "nonce and verified email) and issue JWT tokens as cookies when the resolved email is present "
                    + "in the environment role allowlist. Disabled by default.",
            requestBody = @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(schema = @Schema(implementation = GoogleSsoLoginRequest.class))
            ),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Authentication success",
                            content = @Content(schema = @Schema(implementation = AuthTokensDto.class))),
                    @ApiResponse(responseCode = "401", description = "Token verification failed or email not allowlisted"),
                    @ApiResponse(responseCode = "404", description = "Google SSO is disabled")
            }
    )
    public ResponseEntity<AuthTokensDto> loginWithGoogle(@RequestBody GoogleSsoLoginRequest request) {
        try {
            GoogleIdentity identity = googleIdentityService.verify(request.idToken(), request.nonce());
            List<GrantedAuthority> authorities = identity.roles().stream()
                    .<GrantedAuthority>map(SimpleGrantedAuthority::new).toList();
            UsernamePasswordAuthenticationToken auth =
                    new UsernamePasswordAuthenticationToken(identity.email(), "N/A", authorities);
            auth.setDetails(JwtService.AMR_GOOGLE_SSO);

            String access = jwtService.generateAccessToken(auth);
            String refresh = jwtService.generateRefreshToken(auth);

            ResponseCookie accessTokenCookie = buildCookie("access-token", access,
                    jwtService.getProperties().getAccessTokenExpiry());
            ResponseCookie refreshTokenCookie = buildCookie("refresh-token", refresh,
                    jwtService.getProperties().getRefreshTokenExpiry());

            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, accessTokenCookie.toString(), refreshTokenCookie.toString())
                    .body(new AuthTokensDto(access, refresh));
        } catch (GoogleSsoDisabledException ex) {
            return ResponseEntity.notFound().build();
        } catch (GoogleIdentityVerificationException ex) {
            LOGGER.warn("Google SSO login refused (401): {}", refusalReason(ex));
            return ResponseEntity.status(401).build();
        }
    }

    /**
     * Describe why a Google SSO login was refused, for the WARN log.
     * <p>
     * Only exception messages are used: {@link GoogleIdentityService} never puts
     * the ID token or the nonce in them, and masks the e-mail address. The cause
     * (e.g. an expired or badly signed token) is appended when present.
     * </p>
     *
     * @param ex refusal raised by {@link GoogleIdentityService#verify(String, String)}
     * @return a log-safe reason
     */
    private static String refusalReason(GoogleIdentityVerificationException ex) {
        Throwable cause = ex.getCause();
        if (cause == null) {
            return ex.getMessage();
        }
        return ex.getMessage() + " (" + cause.getClass().getSimpleName() + ": " + cause.getMessage() + ")";
    }

    /**
     * Open the read-only service session of the beta (GOU-4879). The Nuxt server relays the call and sets the session
     * cookie itself. Hidden from the frontend contract, as it exists on the beta only.
     *
     * @param token service token, never logged
     * @return 200 with the access token alone, 401 for a missing or wrong token, 404 where the login does not exist
     */
    @Hidden
    @PostMapping("/service")
    @Operation(
            summary = "Open a read-only service session (beta only)",
            description = "Exchange the service token for an access token with ROLE_ADMIN_READ alone, without refresh "
                    + "token. Answers 404 outside the beta.",
            parameters = @Parameter(name = "X-Service-Token", in = ParameterIn.HEADER, description = "Service token",
                    schema = @Schema(type = "string")),
            responses = {
                    @ApiResponse(responseCode = "200", description = "Session opened",
                            content = @Content(schema = @Schema(implementation = ServiceSessionDto.class))),
                    @ApiResponse(responseCode = "401", description = "Missing or wrong service token"),
                    @ApiResponse(responseCode = "404", description = "Service login is disabled")
            }
    )
    public ResponseEntity<ServiceSessionDto> loginAsService(
            @RequestHeader(name = "X-Service-Token", required = false) String token) {
        try {
            String access = serviceLoginService.login(token);
            LOGGER.info("Service session opened");
            return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ServiceSessionDto(access));
        } catch (ServiceLoginDisabledException ex) {
            return ResponseEntity.notFound().build();
        } catch (ServiceTokenRejectedException ex) {
            LOGGER.warn("Service login refused (401): {}", ex.getMessage());
            return ResponseEntity.status(401).build();
        }
    }

    @PostMapping("/refresh")
    @Operation(
            summary = "Refresh access token",
            description = "Issue a new access token using the refresh token cookie.",

            responses = {
                    @ApiResponse(responseCode = "200", description = "Token refreshed",
                            headers = @io.swagger.v3.oas.annotations.headers.Header(name = "X-Locale",
                                    description = "Resolved locale for textual payloads.",
                                    schema = @Schema(type = "string", example = "fr-FR")),
                            content = @Content(schema = @Schema(implementation = AuthTokensDto.class))),
                    @ApiResponse(responseCode = "401", description = "Missing or invalid refresh token")
            }
    )
    public ResponseEntity<AuthTokensDto> refresh(
            @CookieValue(name = "refresh-token", required = false) String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return ResponseEntity.status(401).build();
        }
        try {
            Authentication auth = jwtService.validateRefreshToken(refreshToken);
            String access = jwtService.generateAccessToken(auth);
            String newRefresh = jwtService.generateRefreshToken(auth);

            ResponseCookie accessTokenCookie = buildCookie("access-token", access,
                    jwtService.getProperties().getAccessTokenExpiry());
            ResponseCookie refreshTokenCookie = buildCookie("refresh-token", newRefresh,
                    jwtService.getProperties().getRefreshTokenExpiry());

            return ResponseEntity.ok()
                    .header(HttpHeaders.SET_COOKIE, accessTokenCookie.toString(), refreshTokenCookie.toString())
                    .body(new AuthTokensDto(access, newRefresh));
        } catch (Exception ex) {
            return ResponseEntity.status(401).build();
        }
    }

    private ResponseCookie buildCookie(String name, String value, Duration maxAge) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(jwtService.getProperties().isCookieSecure())
                .sameSite(jwtService.getProperties().getCookieSameSite())
                .maxAge(maxAge)
                .path("/")
                .build();
    }

    @PostMapping("/logout")
    @Operation(
            summary = "Logout user",
            description = "Expire the access and refresh token cookies so the session becomes invalid.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "Logout successful",
                            content = @Content(schema = @Schema(implementation = LogoutResponse.class)))
            }
    )
    public ResponseEntity<LogoutResponse> logout() {
        ResponseCookie clearAccessToken = buildCookie("access-token", "", Duration.ZERO);
        ResponseCookie clearRefreshToken = buildCookie("refresh-token", "", Duration.ZERO);

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, clearAccessToken.toString(), clearRefreshToken.toString())
                .body(new LogoutResponse(true));
    }
}
