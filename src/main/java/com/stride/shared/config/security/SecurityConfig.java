package com.stride.shared.config.security;

import jakarta.servlet.DispatcherType;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.util.AntPathMatcher;

/**
 * Configures stateless route authentication: proxy claims for user routes, service tokens for
 * Finance and Identity routes, a shared key for dashboard routes, and explicit public paths for
 * probes and provider callbacks.
 */
@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    /**
     * Infrastructure probes and provider callbacks reached without Nginx {@code X-User-*} headers.
     * {@link HeaderAuthFilter} skips these (see its {@code shouldNotFilter}) so its
     * strict "missing headers = 401" rejection never pre-empts the {@code permitAll()} rule below.
     */
    static final String[] UNAUTHENTICATED_PATHS = {
            "/actuator/health", "/actuator/info", "/actuator/metrics", "/actuator/prometheus",
            "/callbacks/safke/b2c/**", "/callbacks/safke/reversal/**", "/callbacks/imke/payment/**"
    };

    /**
     * Collection dashboard configuration routes and ops-only payout reconciliation routes — still
     * {@code authenticated()} below, just by {@link DashboardApiKeyFilter} instead of
     * {@link HeaderAuthFilter}/CAS. Not in {@link #UNAUTHENTICATED_PATHS}: those are a true
     * {@code permitAll()}, these are not.
     */
    static final String[] DASHBOARD_PATHS = {"/config/**", "/ops/**"};

    static final String AUTHENTICATION_REQUIRED_MESSAGE = "Authentication required.";

    /** Stateless and thread-safe: shared by every filter below instead of each holding its own. */
    static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    private final FinanceTokenFilter financeTokenFilter;
    private final IdentityServiceTokenFilter identityServiceTokenFilter;
    private final HeaderAuthFilter headerAuthFilter;
    private final DashboardApiKeyFilter dashboardApiKeyFilter;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity httpSecurity) throws Exception {
        return httpSecurity
                .csrf(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        // The container's error dispatch must render the real status: secured, it
                        // turned every exception escaping a filter into an empty 403.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(UNAUTHENTICATED_PATHS).permitAll()
                        .anyRequest().authenticated()
                )
                // Fallback for a request no auth filter authenticated: the 401 envelope, not
                // Spring Security's default empty 403. The filters answer their own rejections.
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, authException) ->
                                AuthFailureResponses.write(response, AUTHENTICATION_REQUIRED_MESSAGE))
                )
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                // Finance-only routes are closed to everyone else before merchant headers are even read.
                .addFilterBefore(financeTokenFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(identityServiceTokenFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(headerAuthFilter, UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(dashboardApiKeyFilter, UsernamePasswordAuthenticationFilter.class)
                .build();
    }
}
