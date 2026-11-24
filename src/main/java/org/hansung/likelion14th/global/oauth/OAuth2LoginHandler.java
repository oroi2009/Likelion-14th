package org.hansung.likelion14th.global.oauth;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;
import org.springframework.web.util.UriComponentsBuilder;
import java.io.IOException;
import java.net.URI;

@Component
public class OAuth2LoginHandler implements AuthenticationSuccessHandler, AuthenticationFailureHandler {
    private final LoginCodeStore codes;
    private final String redirectUri;
    public OAuth2LoginHandler(LoginCodeStore codes, @Value("${app.auth.frontend-callback-uri}") String redirectUri) {
        URI uri = URI.create(redirectUri);
        boolean local = "localhost".equals(uri.getHost()) || "127.0.0.1".equals(uri.getHost());
        if (uri.getHost() == null || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || !("https".equals(uri.getScheme()) || (local && "http".equals(uri.getScheme()))))
            throw new IllegalArgumentException("프론트 콜백은 HTTPS 고정 주소여야 합니다. localhost HTTP만 허용합니다.");
        this.codes = codes; this.redirectUri = redirectUri;
    }
    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        String code = codes.issue(Long.valueOf(authentication.getName()));
        invalidateSession(request);
        redirect(response, "code", code);
    }
    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        invalidateSession(request);
        redirect(response, "error", "KAKAO_LOGIN_FAILED");
    }
    // 인가 요청 보관용 임시 세션은 카카오 콜백 처리 후 필요 없다.
    private void invalidateSession(HttpServletRequest request) {
        var session = request.getSession(false);
        if (session != null) session.invalidate();
    }
    private void redirect(HttpServletResponse response, String key, String value) throws IOException {
        response.setHeader("Cache-Control", "no-store");
        response.setHeader("Referrer-Policy", "no-referrer");
        response.sendRedirect(UriComponentsBuilder.fromUriString(redirectUri).queryParam(key, value).build().toUriString());
    }
}
