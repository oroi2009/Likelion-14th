package org.hansung.likelion14th.project;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import org.hansung.likelion14th.domain.member.entity.MemberRole;
import org.hansung.likelion14th.domain.project.config.ProjectImageProperties;
import org.hansung.likelion14th.domain.project.service.ProjectCache;
import org.hansung.likelion14th.domain.project.service.ProjectData;
import org.hansung.likelion14th.domain.project.service.ProjectImageUrlResolver;
import org.hansung.likelion14th.domain.project.service.ProjectReader;
import org.hansung.likelion14th.domain.project.service.ProjectService;
import org.hansung.likelion14th.global.cache.InMemoryCacheStore;
import org.hansung.likelion14th.global.cache.RedisCache;
import org.hansung.likelion14th.global.exception.BaseException;
import org.hansung.likelion14th.global.security.LoginUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

/** 프로젝트 조회 캐시의 cache-aside 동작(ADR-0013). 트랜잭션·HTTP까지 본 확인은 ProjectCacheIntegrationTests. */
class ProjectCacheTests {
    private static final String LIST_KEY = "likelion14:test:project:v1:list";
    private static final String DETAIL_KEY = "likelion14:test:project:v1:detail:3";
    private static final LoginUser OB = new LoginUser(7L, 12L, MemberRole.OB);
    private static final ProjectData.Cards CARDS = new ProjectData.Cards(List.of(
            new ProjectData.Card(3L, "작품", "요약", "projects/3/cover.png"),
            new ProjectData.Card(4L, "이미지 없음", "요약", null)));
    private static final ProjectData.Detail DETAIL = new ProjectData.Detail(3L, "작품", "요약", "설명",
            List.of(new ProjectData.Image(31L, "projects/3/cover.png", "첫 화면", 0)));

    private final ProjectReader reader = mock(ProjectReader.class);
    private final InMemoryCacheStore store = new InMemoryCacheStore();
    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final AtomicLong now = new AtomicLong(1_000);
    private final RedisCache redis = new RedisCache(store, registry, "likelion14:test", 5, Duration.ofSeconds(10), now::get);
    private final ObjectMapper json = new ObjectMapper();

    private ProjectCache cache(boolean enabled) {
        return new ProjectCache(reader, redis, json, registry, enabled, Duration.ofMinutes(10));
    }

    private ProjectService service(ProjectCache cache, String baseUrl) {
        return new ProjectService(cache, new ProjectImageUrlResolver(new ProjectImageProperties(baseUrl)));
    }

    private double count(String kind, String result) {
        var counter = registry.find("project.cache").tag("kind", kind).tag("result", result).counter();
        return counter == null ? 0 : counter.count();
    }

    @BeforeEach
    void connect() {
        // 차단기는 첫 연결 시험이 성공해야 닫힌다
        redis.get("warmup");
        store.calls = 0;
    }

    @DisplayName("목록: 처음은 DB에서 읽어 10분 TTL로 저장하고, 다음은 DB 없이 Redis에서 읽는다")
    @Test
    void listMissThenHit() {
        // given
        when(reader.loadCards()).thenReturn(CARDS);
        var cache = cache(true);
        // when
        var first = cache.cards();
        var second = cache.cards();
        // then
        assertThat(first).isEqualTo(CARDS);
        assertThat(second).isEqualTo(CARDS);
        verify(reader, times(1)).loadCards();
        assertThat(store.ttls.get(LIST_KEY)).isEqualTo(Duration.ofMinutes(10));
        assertThat(count("list", "miss")).isEqualTo(1);
        assertThat(count("list", "cache_hit")).isEqualTo(1);
    }

    @DisplayName("저장 값에는 완성된 URL이 아니라 objectKey가 들어간다")
    @Test
    void storesObjectKeyNotUrl() {
        // given
        when(reader.loadDetail(3L)).thenReturn(Optional.of(DETAIL));
        // when
        service(cache(true), "https://images.example.com").getProject(OB, 3L);
        // then
        assertThat(store.values.get(DETAIL_KEY)).contains("\"objectKey\":\"projects/3/cover.png\"").doesNotContain("https://");
    }

    @DisplayName("baseUrl이 바뀌면 캐시 적중 응답의 이미지 URL도 바뀐다")
    @Test
    void urlFollowsBaseUrlOnHit() {
        // given: 옛 주소로 응답하면서 캐시를 채운다
        when(reader.loadCards()).thenReturn(CARDS);
        var cache = cache(true);
        service(cache, "https://old.example.com").getProjects(OB);
        // when: 같은 캐시를 새 주소 설정으로 읽는다
        var result = service(cache, "https://new.example.com").getProjects(OB);
        // then
        verify(reader, times(1)).loadCards();
        assertThat(result.get(0).thumbnailUrl()).isEqualTo("https://new.example.com/projects/3/cover.png");
        assertThat(result.get(1).thumbnailUrl()).isNull();
    }

    @DisplayName("OB가 아니면 캐시와 DB를 보기 전에 403이다")
    @Test
    void rejectsNonObBeforeCache() {
        // given
        var service = service(cache(true), "https://images.example.com");
        var member = new LoginUser(8L, 13L, MemberRole.MEMBER);
        // when / then
        assertThatThrownBy(() -> service.getProjects(member)).isInstanceOf(BaseException.class);
        assertThatThrownBy(() -> service.getProject(member, 3L)).isInstanceOf(BaseException.class);
        verifyNoInteractions(reader);
        assertThat(store.calls).isZero();
    }

    @DisplayName("없는 ID는 보관하지 않고 매번 DB를 읽는다")
    @Test
    void missingDetailNotStored() {
        // given
        when(reader.loadDetail(3L)).thenReturn(Optional.empty());
        var cache = cache(true);
        // when
        var first = cache.detail(3L);
        var second = cache.detail(3L);
        // then
        assertThat(first).isEmpty();
        assertThat(second).isEmpty();
        verify(reader, times(2)).loadDetail(3L);
        assertThat(store.values).doesNotContainKey(DETAIL_KEY);
    }

    @DisplayName("Redis 장애면 DB로 읽고 저장은 시도하지 않는다")
    @Test
    void redisDownReadsDbWithoutWrite() {
        // given
        when(reader.loadCards()).thenReturn(CARDS);
        store.failing = true;
        // when
        var result = cache(true).cards();
        // then
        assertThat(result).isEqualTo(CARDS);
        assertThat(store.calls).isEqualTo(1);
        assertThat(count("list", "redis_error")).isEqualTo(1);
    }

    @DisplayName("읽을 수 없는 값은 DB 값으로 덮어쓰고, 없는 ID면 지운다")
    @Test
    void undecodableValueReplacedOrDeleted() {
        // given
        when(reader.loadCards()).thenReturn(CARDS);
        when(reader.loadDetail(3L)).thenReturn(Optional.empty());
        store.values.put(LIST_KEY, "{broken");
        store.values.put(DETAIL_KEY, "{\"projectId\":null}");
        var cache = cache(true);
        // when
        var cards = cache.cards();
        var detail = cache.detail(3L);
        // then
        assertThat(cards).isEqualTo(CARDS);
        assertThat(store.values.get(LIST_KEY)).contains("projects/3/cover.png");
        assertThat(detail).isEmpty();
        assertThat(store.values).doesNotContainKey(DETAIL_KEY);
        assertThat(count("list", "decode_error") + count("detail", "decode_error")).isEqualTo(2);
    }

    @DisplayName("꺼져 있으면 Redis를 쓰지 않고 매번 DB를 읽는다")
    @Test
    void disabledAlwaysReadsDb() {
        // given
        when(reader.loadCards()).thenReturn(CARDS);
        var cache = cache(false);
        // when
        cache.cards();
        cache.cards();
        // then
        verify(reader, times(2)).loadCards();
        assertThat(store.calls).isZero();
    }
}
