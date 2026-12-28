package org.hansung.likelion14th.global.cache;

import java.time.Duration;
import java.util.Optional;

/** 문자열 키·값 저장소. 실패하면 예외를 던진다. 실패 처리는 {@link RedisCache}가 맡는다. */
public interface CacheStore {
    Optional<String> get(String key);

    void set(String key, String value, Duration ttl);

    void delete(String key);
}
