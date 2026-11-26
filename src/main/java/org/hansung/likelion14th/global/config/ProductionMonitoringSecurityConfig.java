package org.hansung.likelion14th.global.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
@Profile("monitoring-prod")
public class ProductionMonitoringSecurityConfig {
    @Bean
    @Order(1)
    public SecurityFilterChain productionMonitoringSecurityFilterChain(HttpSecurity http) throws Exception {
        // Only the dedicated management connector can use this chain.
        return http
                .securityMatcher(request -> request.getLocalPort() == 9091)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/prometheus").permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
