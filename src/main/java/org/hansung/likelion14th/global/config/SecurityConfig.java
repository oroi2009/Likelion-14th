package org.hansung.likelion14th.global.config;
import org.hansung.likelion14th.global.jwt.JwtAuthenticationFilter;
import org.hansung.likelion14th.global.jwt.JwtTokenUtil;
import org.hansung.likelion14th.global.jwt.UserExistenceCache;
import org.hansung.likelion14th.global.oauth.CustomOAuth2UserService;
import org.hansung.likelion14th.global.oauth.OAuth2LoginHandler;
import org.hansung.likelion14th.global.security.SecurityErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.savedrequest.NullRequestCache;
import org.springframework.security.oauth2.client.endpoint.RestClientAuthorizationCodeTokenResponseClient;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.http.converter.FormHttpMessageConverter;
import org.springframework.security.oauth2.core.http.converter.OAuth2AccessTokenResponseHttpMessageConverter;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import org.springframework.web.client.RestClient;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {
    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http, JwtTokenUtil tokens,
            UserExistenceCache userExistence, SecurityErrorHandler errors, CustomOAuth2UserService oauthUsers,
            OAuth2LoginHandler loginHandler) throws Exception {
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000); factory.setReadTimeout(5000);
        var tokenClient = new RestClientAuthorizationCodeTokenResponseClient();
        tokenClient.setRestClient(RestClient.builder().requestFactory(factory)
                .configureMessageConverters(converters -> converters.disableDefaults()
                        .addCustomConverter(new FormHttpMessageConverter())
                        .addCustomConverter(new OAuth2AccessTokenResponseHttpMessageConverter())).defaultStatusHandler(new OAuth2ErrorResponseErrorHandler()).build());
        http.cors(Customizer.withDefaults())
                // 쿠키로 인증하는 API가 없다. 교환 API도 쿠키 없이 일회용 비밀 코드만 받는다.
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .securityContext(context -> context.securityContextRepository(new NullSecurityContextRepository()))
                .requestCache(cache -> cache.requestCache(new NullRequestCache()))
                .formLogin(form -> form.disable()).httpBasic(basic -> basic.disable()).logout(logout -> logout.disable())
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/oauth2/authorization/kakao", "/login/oauth2/code/kakao").permitAll()
                        .requestMatchers(org.springframework.http.HttpMethod.POST, "/api/auth/exchange").permitAll()
                        .anyRequest().authenticated())
                .oauth2Login(oauth -> oauth
                        .tokenEndpoint(endpoint -> endpoint.accessTokenResponseClient(tokenClient))
                        .userInfoEndpoint(info -> info.userService(oauthUsers))
                        .successHandler(loginHandler).failureHandler(loginHandler))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(errors).accessDeniedHandler(errors))
                // 서블릿 필터로 별도 등록하지 않아 Security 체인에서만 실행한다.
                .addFilterBefore(new JwtAuthenticationFilter(tokens, userExistence, errors), UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
