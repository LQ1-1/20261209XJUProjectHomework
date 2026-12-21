package com.examtracker.security;

import com.examtracker.admin.AdminMapper;
import com.examtracker.audit.AuditService;
import jakarta.servlet.DispatcherType;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() { return new BCryptPasswordEncoder(); }

    @Bean
    UserDetailsService users(AdminMapper admins) {
        return username -> {
            var account = admins.byUsername(username);
            if (account == null) throw new UsernameNotFoundException("Unknown account");
            return new AdminPrincipal(account);
        };
    }

    @Bean
    @ConditionalOnWebApplication
    SecurityFilterChain security(HttpSecurity http, AdminMapper admins, AuditService audit) throws Exception {
        return http.authorizeHttpRequests(auth -> auth
                        // Preserve the original status on servlet error dispatches. Direct /error requests remain denied.
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf", "/api/v1/public/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/public/ai-rezeption/turns").permitAll()
                        .requestMatchers("/api/v1/admin/accounts/**", "/api/v1/admin/settings/**").hasRole("SUPER_ADMIN")
                        .requestMatchers("/api/v1/admin/**", "/api/v1/auth/**").hasAnyRole("ADMIN", "SUPER_ADMIN")
                        .anyRequest().denyAll())
                .formLogin(login -> login.loginProcessingUrl("/api/v1/auth/login")
                        .successHandler((req, res, auth) -> {
                            audit.login(((AdminPrincipal) auth.getPrincipal()).id());
                            res.setStatus(204);
                        })
                        .failureHandler((req, res, ex) -> {
                            audit.login(null);
                            res.setStatus(401);
                        }).permitAll())
                .logout(logout -> logout.logoutUrl("/api/v1/auth/logout")
                        .logoutSuccessHandler((req, res, auth) -> {
                            if (auth != null && auth.getPrincipal() instanceof AdminPrincipal user) audit.logout(user.id());
                            res.setStatus(204);
                        }))
                .exceptionHandling(errors -> errors.authenticationEntryPoint((req, res, ex) -> res.setStatus(401)))
                .requestCache(cache -> cache.disable())
                .addFilterBefore(new SessionGuard(admins), AuthorizationFilter.class)
                .build();
    }
}
