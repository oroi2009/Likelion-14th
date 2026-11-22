package org.hansung.likelion14th.project;

import org.hansung.likelion14th.domain.project.config.ProjectImageProperties;
import org.hansung.likelion14th.domain.project.service.ProjectImageUrlResolver;
import org.hansung.likelion14th.domain.project.entity.*;
import org.hansung.likelion14th.global.exception.BaseException;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import static org.assertj.core.api.Assertions.*;

class ProjectImageTests {
    @DisplayName("한글·공백·특수문자는 URL 인코딩하고 경로 구분은 유지한다")
    @Test
    void encodesObjectKey() {
        // given
        var resolver = new ProjectImageUrlResolver(new ProjectImageProperties("https://images.example.com/"));
        // when
        String url = resolver.resolve("projects/1/대표 image#1%.png");
        // then
        assertThat(url).isEqualTo("https://images.example.com/projects/1/%EB%8C%80%ED%91%9C%20image%231%25.png");
    }

    @DisplayName("이미지가 없으면 null이며 이미지 기본 주소가 없으면 503 오류를 사용한다")
    @Test
    void handlesMissingConfiguration() {
        // given
        var resolver = new ProjectImageUrlResolver(new ProjectImageProperties(""));
        // when
        String noImage = resolver.resolve(null);
        Throwable error = catchThrowable(() -> resolver.resolve("projects/cover.png"));
        // then
        assertThat(noImage).isNull();
        assertThat(error).isInstanceOfSatisfying(BaseException.class,
                e -> assertThat(e.getBaseResponseCode().getCode()).isEqualTo("PROJECT_503_1"));
    }

    @DisplayName("전체 URL이나 경로 이탈 key는 저장하지 않는다")
    @ParameterizedTest
    @ValueSource(strings = {"https://example.com/image.png", "/projects/image.png", "../image.png", "projects/../image.png", " image.png"})
    void rejectsInvalidKey(String key) {
        // given
        var project = Project.create("작품", "요약", "상세", 0);
        // when
        Throwable error = catchThrowable(() -> ProjectImage.create(project, key, null, 0));
        // then
        assertThat(error).isInstanceOf(IllegalArgumentException.class);
    }

    @DisplayName("기본 주소에는 인증정보·쿼리·비 HTTP 주소를 허용하지 않는다")
    @ParameterizedTest
    @ValueSource(strings = {"ftp://example.com", "https://example.com?x=1", "https://user:pass@example.com", "https://example.com#fragment"})
    void rejectsInvalidBaseUrl(String url) {
        // given
        String input = url;
        // when
        Throwable error = catchThrowable(() -> new ProjectImageProperties(input));
        // then
        assertThat(error).isInstanceOf(IllegalArgumentException.class);
    }
}
