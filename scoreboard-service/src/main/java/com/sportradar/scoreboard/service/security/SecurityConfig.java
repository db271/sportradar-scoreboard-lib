package com.sportradar.scoreboard.service.security;

import com.sportradar.scoreboard.service.config.ScoreboardProperties;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeIn;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

import java.nio.charset.StandardCharsets;

/**
 * Who may do what:
 * <ul>
 *     <li>reads ({@code GET /api/v1/**}, including the event stream) are public;</li>
 *     <li>changes ({@code POST}, {@code PUT}, {@code DELETE}) need the API key in the
 *     {@code X-API-Key} header;</li>
 *     <li>health, info and the API docs are public; other actuator endpoints need the key.</li>
 * </ul>
 * The API is stateless: no sessions, no cookies, and so no CSRF protection is needed.
 */
@Configuration(proxyBeanMethods = false)
@SecurityScheme(name = SecurityConfig.API_KEY_SCHEME, type = SecuritySchemeType.APIKEY,
        in = SecuritySchemeIn.HEADER, paramName = ApiKeyAuthenticationFilter.HEADER)
public class SecurityConfig {

    /** Name of the security scheme in the OpenAPI document. */
    public static final String API_KEY_SCHEME = "apiKey";

    private static final String UNAUTHORIZED_BODY = """
            {"type":"about:blank","title":"Unauthorized","status":401,\
            "detail":"This request needs a valid X-API-Key header"}""";

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, ScoreboardProperties properties) {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(new ApiKeyAuthenticationFilter(properties.apiKey()),
                        AnonymousAuthenticationFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/api/v1/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/health/**", "/actuator/info",
                                "/v3/api-docs/**", "/swagger-ui.html", "/swagger-ui/**").permitAll()
                        .requestMatchers("/error").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized()))
                .build();
    }

    /** Answers 401 with a problem detail, like every other error of the API. */
    private static AuthenticationEntryPoint unauthorized() {
        return (request, response, exception) -> {
            response.setStatus(HttpStatus.UNAUTHORIZED.value());
            response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
            response.getOutputStream().write(UNAUTHORIZED_BODY.getBytes(StandardCharsets.UTF_8));
        };
    }
}
