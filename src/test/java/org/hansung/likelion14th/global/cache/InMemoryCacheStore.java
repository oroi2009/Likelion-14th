package org.hansung.likelion14th.global.cache;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/** 테스트용 저장소. failing을 켜면 모든 명령이 Redis 장애처럼 예외를 던진다. */
public class InMemoryCacheStore implements CacheStore {
    public final Map<String, String> values = new ConcurrentHashMap<>();
    public final Map<String, Duration> ttls = new ConcurrentHashMap<>();
    public volatile boolean failing;
    public volatile boolean failingWrites;
    public int calls;

    @Override
    public Optional<String> get(String key) {
        calls++;
        fail(failing);
        return Optional.ofNullable(values.get(key));
    }

    @Override
    public void set(String key, String value, Duration ttl) {
        calls++;
        fail(failing || failingWrites);
        values.put(key, value);
        ttls.put(key, ttl);
    }

    @Override
    public void delete(String key) {
        calls++;
        fail(failing || failingWrites);
        values.remove(key);
    }

    private static void fail(boolean when) {
        if (when) throw new IllegalStateException("redis down (test)");
    }
}
