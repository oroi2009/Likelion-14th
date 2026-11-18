package org.hansung.likelion14th.global.jwt;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.hansung.likelion14th.domain.user.repository.UserRepository;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.jwt.exception.TokenInvalidException;
import org.hansung.likelion14th.global.security.LoginUser;
import org.hansung.likelion14th.global.security.SecurityErrorHandler;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;
import java.io.IOException;
import java.util.List;

@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {
    private final JwtTokenUtil jwtTokenUtil;
    private final UserRepository userRepository;
    private final SecurityErrorHandler errorHandler;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        try {
            String token = jwtTokenUtil.resolveToken(request);
            if (token != null) {
                Long userId = jwtTokenUtil.getUserId(token);
                if (!userRepository.existsById(userId)) throw new TokenInvalidException();
                var authentication = new UsernamePasswordAuthenticationToken(
                        new LoginUser(userId), null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
                authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                var context = SecurityContextHolder.createEmptyContext();
                context.setAuthentication(authentication);
                SecurityContextHolder.setContext(context);
            }
        } catch (BaseException exception) {
            SecurityContextHolder.clearContext();
            errorHandler.write(response, exception.getBaseResponseCode());
            return;
        }
        // 하위 계층의 비즈니스 예외를 토큰 오류로 바꾸지 않는다.
        chain.doFilter(request, response);
    }
}
