package com.planmyevtrip.account;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
public class SecurityConfig {
    private static final String CSP = "default-src 'self'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; "
            + "connect-src 'self' https://tiles.openfreemap.org; worker-src blob:; object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'";

    static boolean isOn(String login) {
        return !"off".equalsIgnoreCase(login) && !"false".equalsIgnoreCase(login); // YAML may turn off into false
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    AuthenticationManager authenticationManager(Accounts accounts, PasswordEncoder encoder) {
        DaoAuthenticationProvider p = new DaoAuthenticationProvider(accounts);
        p.setPasswordEncoder(encoder);
        return new ProviderManager(p);
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /** Everything under /api needs a login, except the login itself. The page files hold no charger data. */
    @Bean
    SecurityFilterChain security(HttpSecurity http, SecurityContextRepository contexts, Limits limits, @Value("${app.login}") String login) throws Exception {
        boolean on = isOn(login);
        http.csrf(c -> c.spa())
                .securityContext(c -> c.securityContextRepository(contexts))
                .requestCache(c -> c.disable())
                .logout(l -> l.logoutUrl("/api/v1/auth/logout").deleteCookies("planmyevtrip").logoutSuccessHandler((q, r, a) -> r.setStatus(204)))
                .exceptionHandling(e -> e.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
                .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives(CSP))
                        .referrerPolicy(r -> r.policy(org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN)))
                .authorizeHttpRequests(a -> {
                    if (on) {
                        a.requestMatchers("/api/v1/auth/**").permitAll().requestMatchers("/api/v1/admin/**").hasRole("OWNER")
                                .requestMatchers("/api/**").authenticated();
                    } else {
                        // Open to everyone: nobody can sign in, so there is no password to guess and no owner page to reach.
                        a.requestMatchers("/api/v1/auth/me").permitAll().requestMatchers("/api/v1/auth/**", "/api/v1/admin/**").denyAll();
                    }
                    a.requestMatchers("/actuator/health").permitAll().requestMatchers("/actuator/**").denyAll();
                    a.anyRequest().permitAll();
                })
                .addFilterAfter(new SpeedLimit(limits), AuthorizationFilter.class);
        return http.build();
    }

    /** Protects the free map services and this server from one person sending too much. */
    private static class SpeedLimit extends OncePerRequestFilter {
        private final Limits limits;

        SpeedLimit(Limits limits) {
            this.limits = limits;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest q, HttpServletResponse r, FilterChain chain) throws ServletException, IOException {
            String path = q.getRequestURI();
            if (path.startsWith("/api/")) {
                String who = q.getUserPrincipal() == null ? address(q) : q.getUserPrincipal().getName();
                int most = path.endsWith("/trip") ? 10 : path.endsWith("/nearby") ? 20 : path.endsWith("/places") ? 40 : 400; // phones on one mobile network can share an address
                String group = most == 400 ? "other" : path.substring(path.lastIndexOf('/'));
                if (!limits.allow("speed " + group + " " + who, most, 60)) {
                    r.setStatus(429);
                    r.setHeader("Retry-After", "60");
                    r.setContentType("application/json");
                    r.getWriter().write("{\"message\":\"Too many requests. Wait a minute and try again.\"}");
                    return;
                }
            }
            chain.doFilter(q, r);
        }
    }

    /** Behind the Cloudflare Tunnel every request comes from the server itself, so Cloudflare's header names the visitor. */
    public static String address(HttpServletRequest q) {
        String cf = q.getHeader("CF-Connecting-IP");
        return cf != null && cf.length() < 60 ? cf : q.getRemoteAddr();
    }
}
