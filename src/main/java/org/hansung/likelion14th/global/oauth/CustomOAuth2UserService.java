package org.hansung.likelion14th.global.oauth;
import org.hansung.likelion14th.domain.user.service.KakaoAccountService;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.client.userinfo.DefaultOAuth2UserService;
import org.springframework.security.oauth2.client.userinfo.OAuth2UserRequest;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.user.DefaultOAuth2User;
import org.springframework.security.oauth2.core.user.OAuth2User;
import org.springframework.stereotype.Service;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestTemplate;
import org.springframework.security.oauth2.client.http.OAuth2ErrorResponseErrorHandler;
import java.util.List;
import java.util.Map;

@Service
public class CustomOAuth2UserService extends DefaultOAuth2UserService {
    private final KakaoAccountService accounts;
    public CustomOAuth2UserService(KakaoAccountService accounts) {
        this.accounts = accounts;
        var factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(3000); factory.setReadTimeout(5000);
        var rest = new RestTemplate(factory);
        rest.setErrorHandler(new OAuth2ErrorResponseErrorHandler());
        setRestOperations(rest);
    }
    @Override
    public OAuth2User loadUser(OAuth2UserRequest request) {
        if (!"kakao".equals(request.getClientRegistration().getRegistrationId()))
            throw new OAuth2AuthenticationException(new OAuth2Error("unsupported_provider"));
        OAuth2User kakao = super.loadUser(request);
        String subject = String.valueOf(kakao.getAttributes().get("id"));
        if (!subject.matches("[1-9][0-9]{0,99}"))
            throw new OAuth2AuthenticationException(new OAuth2Error("invalid_user_info"));
        try {
            Long userId = accounts.findOrCreate(subject);
            return new DefaultOAuth2User(List.of(new SimpleGrantedAuthority("ROLE_USER")),
                    Map.of("userId", userId), "userId");
        } catch (RuntimeException failure) {
            throw new OAuth2AuthenticationException(new OAuth2Error("account_login_failed"));
        }
    }
}
