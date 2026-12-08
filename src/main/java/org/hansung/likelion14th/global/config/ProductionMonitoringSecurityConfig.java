package org.hansung.likelion14th.global.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

// monitoring-prod: 운영 관리 포트(9091). monitoring-loadtest: 로컬 부하 테스트 앱의 관리 포트.
@Configuration
@Profile({"monitoring-prod", "monitoring-loadtest"})
public class ProductionMonitoringSecurityConfig {
    @Bean
    @Order(1)
    public SecurityFilterChain productionMonitoringSecurityFilterChain(HttpSecurity http,
            @Value("${management.server.port}") int managementPort,
            @Value("${server.port:8080}") int serverPort) throws Exception {
        // 관리 포트가 API 포트와 같으면 아래 denyAll이 모든 API를 막는다. 설정 실수는 시작 시점에 거부한다.
        if (managementPort == serverPort) {
            throw new IllegalStateException("management.server.port must differ from server.port");
        }
        // Only the dedicated management connector can use this chain.
        return http
                .securityMatcher(request -> request.getLocalPort() == managementPort)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/actuator/health", "/actuator/prometheus").permitAll()
                        .anyRequest().denyAll())
                .build();
    }
}
