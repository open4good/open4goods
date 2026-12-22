package org.open4goods.nudgerfrontapi.config;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import org.open4goods.nudgerfrontapi.config.properties.SecurityProperties;
import org.open4goods.nudgerfrontapi.service.auth.JwtService;
import org.open4goods.model.RolesConstants;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;
import org.springframework.web.servlet.LocaleResolver;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;

import io.jsonwebtoken.security.Keys;

/**
 * Web security configuration for the frontend API.
 * <p>
 * The Metriks workflow reads {@link #METRIKS_PATHS} with its dedicated key ({@link MetriksKeyFilter}, GOU-4498):
 * that key grants {@code ROLE_METRIKS} alone, on those paths only, and those paths require {@code ROLE_METRIKS}, so
 * neither the shared token ({@code ROLE_FRONTEND}) nor an editor session opens them. Without
 * {@code front.security.metriks-key}, no Metriks key is accepted.
 */

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
@EnableConfigurationProperties(ActuatorMonitorCredentials.class)
public class WebSecurityConfig {

    /** The Metriks endpoints (GOU-4498): {@code ROLE_METRIKS} only, given by {@link MetriksKeyFilter}. */
    static final String METRIKS_PATHS = "/api/metriks/**";

    private final SecurityProperties securityProperties;
    private final ActuatorMonitorCredentials actuatorMonitorCredentials;

    public WebSecurityConfig(SecurityProperties securityProperties,
                             ActuatorMonitorCredentials actuatorMonitorCredentials) {
        this.securityProperties = securityProperties;
        this.actuatorMonitorCredentials = actuatorMonitorCredentials;
    }

    @Bean
    JwtEncoder jwtEncoder() {
        SecretKey key = new SecretKeySpec(securityProperties.getJwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
        JWKSource<SecurityContext> jwkSource = new ImmutableSecret<>(key);
        return new NimbusJwtEncoder(jwkSource);
    }

    @Bean
    /**
     * JWT decoder using the same shared secret. It reads access and refresh tokens alike ({@link JwtService}): it never
     * authenticates a request, see {@link #accessTokenDecoder()}.
     */
    JwtDecoder jwtDecoder() {
        return newJwtDecoder();
    }

    /**
     * Decoder of the resource server: a refresh token is signed with the same key and lives for days, so only a token
     * marked as an access token authenticates a request (GOU-4893). Not a bean: the only {@link JwtDecoder} to inject
     * stays {@link #jwtDecoder()}, which the session renewal needs.
     */
    private JwtDecoder accessTokenDecoder() {
        NimbusJwtDecoder decoder = newJwtDecoder();
        // Replaces the validators of the decoder: the default ones (expiry) must stay in the list.
        decoder.setJwtValidator(JwtValidators.createDefaultWithValidators(
                new JwtClaimValidator<Object>(JwtService.TOKEN_USE_CLAIM, JwtService.TOKEN_USE_ACCESS::equals)));
        return decoder;
    }

    private NimbusJwtDecoder newJwtDecoder() {
        SecretKey key = Keys.hmacShaKeyFor(securityProperties.getJwtSecret().getBytes(StandardCharsets.UTF_8));
        return NimbusJwtDecoder.withSecretKey(key).build();
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                  LocaleResolver localeResolver,
                                                  JwtAuthenticationConverter jwtAuthenticationConverter,
                                                  SharedTokenFilter sharedTokenFilter) throws Exception {
        http
            .csrf(AbstractHttpConfigurer::disable)
            .cors(Customizer.withDefaults())
            .setSharedObject(LocaleResolver.class, localeResolver);

        if (securityProperties.isEnabled()) {
            http.authenticationProvider(new ActuatorMonitorAuthenticationProvider(actuatorMonitorCredentials));
            http.authorizeHttpRequests(auth -> {
                    auth.requestMatchers("/", "/v3/api-docs/front",  "/auth/**").permitAll()
                            .requestMatchers("/actuator", "/actuator/**")
                            .hasRole(RolesConstants.ACTUATOR_ADMIN_ROLE)
                            .requestMatchers(METRIKS_PATHS).hasAuthority(RolesConstants.ROLE_METRIKS)
                            .anyRequest().authenticated();
                })
                .oauth2ResourceServer(oauth -> oauth.jwt(jwt -> jwt.decoder(accessTokenDecoder())
                        .jwtAuthenticationConverter(jwtAuthenticationConverter)))
                .formLogin(Customizer.withDefaults())
                .httpBasic(Customizer.withDefaults())
                .addFilterBefore(sharedTokenFilter, BearerTokenAuthenticationFilter.class)
                // After the shared token filter (same position, added later): on a Metriks path, the key replaces
                // any other identity with ROLE_METRIKS alone.
                .addFilterBefore(new MetriksKeyFilter(securityProperties), BearerTokenAuthenticationFilter.class);
        } else {
            http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll());
        }

        return http.build();
    }

    @Bean
    JwtAuthenticationConverter jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter grantedAuthoritiesConverter = new JwtGrantedAuthoritiesConverter();
        grantedAuthoritiesConverter.setAuthoritiesClaimName("roles");
        grantedAuthoritiesConverter.setAuthorityPrefix("");

        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(grantedAuthoritiesConverter);
        return converter;
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(securityProperties.getCorsAllowedHosts());
        configuration.setAllowedMethods(Arrays.asList("*"));
        configuration.setAllowedHeaders(Arrays.asList("*"));
        configuration.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }
}
