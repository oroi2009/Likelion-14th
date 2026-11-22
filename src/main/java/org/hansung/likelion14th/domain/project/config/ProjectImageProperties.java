package org.hansung.likelion14th.domain.project.config;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app.project.images")
public record ProjectImageProperties(String baseUrl) {
    public ProjectImageProperties {
        if (baseUrl != null && !baseUrl.isBlank()) {
            baseUrl = baseUrl.strip();
            URI uri = URI.create(baseUrl);
            if (!("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))
                    || uri.getHost() == null || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null || uri.getRawFragment() != null) {
                throw new IllegalArgumentException("이미지 기본 주소는 쿼리·인증정보 없는 HTTP(S) 주소여야 합니다.");
            }
            baseUrl = baseUrl.replaceAll("/+$", "");
        }
    }
}
