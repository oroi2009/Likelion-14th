package org.hansung.likelion14th.domain.project.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import lombok.extern.slf4j.Slf4j;
import org.hansung.likelion14th.global.cache.RedisCache;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 프로젝트 목록·상세를 Redis에 cache-aside로 보관한다. 근거는 ADR-0013.
 *
 * <ul>
 *   <li>적중: Redis 값만 돌려준다. DB와 트랜잭션에 가지 않는다</li>
 *   <li>미적중: {@link ProjectReader}로 DB를 읽고 TTL을 걸어 저장한다</li>
 *   <li>Redis 장애·차단기 열림: DB만 읽고 저장하지 않는다(Redis가 아픈 동안 SET까지 timeout을 기다리지 않게)</li>
 *   <li>없는 ID: 저장하지 않는다. 매번 DB를 읽고 404다</li>
 * </ul>
 * 차단기는 인증 캐시와 같은 {@link RedisCache}를 쓰므로 공유된다. 꺼져 있으면({@code app.cache.project.enabled=false})
 * 매번 DB를 읽는다. 수정 API가 없으므로 무효화는 운영 절차(DB 직접 수정 뒤 DEL)로 한다.
 */
@Slf4j
@Component
public class ProjectCache {
    private static final String METRIC = "project.cache";
    static final String LIST_KEY = "project:v1:list";
    static final String DETAIL_KEY = "project:v1:detail:";

    private final ProjectReader reader;
    private final RedisCache redis;
    private final ObjectMapper json;
    private final MeterRegistry registry;
    private final boolean enabled;
    private final Duration ttl;
    private final Map<String, Counter> counters = new ConcurrentHashMap<>();

    public ProjectCache(ProjectReader reader, RedisCache redis, ObjectMapper json, MeterRegistry registry,
            @Value("${app.cache.project.enabled:false}") boolean enabled,
            @Value("${app.cache.project.ttl:10m}") Duration ttl) {
        if (ttl.isNegative() || ttl.isZero()) throw new IllegalArgumentException("app.cache.project.ttl must be positive");
        this.reader = reader;
        this.redis = redis;
        this.json = json;
        this.registry = registry;
        this.enabled = enabled;
        this.ttl = ttl;
        log.info("Project cache enabled={} ttl={} key={}", enabled, ttl, enabled ? redis.key("project:v1:*") : "-");
    }

    public ProjectData.Cards cards() {
        return read("list", LIST_KEY, ProjectData.Cards.class, () -> Optional.of(reader.loadCards())).orElseThrow();
    }

    public Optional<ProjectData.Detail> detail(Long projectId) {
        return read("detail", DETAIL_KEY + projectId, ProjectData.Detail.class, () -> reader.loadDetail(projectId));
    }

    private <T> Optional<T> read(String kind, String suffix, Class<T> type, Supplier<Optional<T>> load) {
        if (!enabled) {
            count(kind, "db");
            return load.get();
        }
        String key = redis.key(suffix);
        var lookup = redis.get(key);
        switch (lookup.status()) {
            case HIT -> {
                var decoded = decode(key, lookup.value(), type);
                if (decoded.isPresent()) {
                    count(kind, "cache_hit");
                    return decoded;
                }
                count(kind, "decode_error");
            }
            case MISS -> count(kind, "miss");
            case ERROR -> count(kind, "redis_error");
            case SKIPPED -> count(kind, "skipped");
        }
        count(kind, "db");
        var loaded = load.get();
        // Redis 조회가 고장으로 실패했으면(값이 없는 것과 다름) 저장도 건너뛴다. SET도 timeout까지 기다리게 된다.
        if (lookup.unavailable()) return loaded;
        if (loaded.isPresent()) {
            encode(loaded.get()).ifPresent(value -> redis.set(key, value, ttl));
        } else if (lookup.status() == RedisCache.Status.HIT) {
            // 읽을 수 없는 값을 덮어쓸 새 값이 없다(없는 ID). 남겨 두면 TTL까지 매번 decode_error가 난다.
            redis.delete(key);
        }
        return loaded;
    }

    private Optional<String> encode(Object value) {
        try {
            return Optional.of(json.writeValueAsString(value));
        } catch (Exception exception) {
            log.warn("Project cache value not encodable; skipping SET: {}", exception.toString());
            return Optional.empty();
        }
    }

    private <T> Optional<T> decode(String key, String value, Class<T> type) {
        try {
            return Optional.ofNullable(json.readValue(value, type));
        } catch (Exception exception) {
            log.debug("Project cache value unreadable: key={}, cause={}", key, exception.toString());
            return Optional.empty();
        }
    }

    private void count(String kind, String result) {
        counters.computeIfAbsent(kind + ":" + result, ignored -> Counter.builder(METRIC)
                .tag("kind", kind).tag("result", result)
                .description("프로젝트 조회 캐시 결과(cache_hit, miss, db, redis_error, decode_error, skipped)")
                .register(registry)).increment();
    }
}
