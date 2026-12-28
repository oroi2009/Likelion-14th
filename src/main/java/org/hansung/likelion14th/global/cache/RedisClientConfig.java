package org.hansung.likelion14th.global.cache;

import io.lettuce.core.ClientOptions;
import org.springframework.boot.data.redis.autoconfigure.LettuceClientOptionsBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class RedisClientConfig {
    /**
     * 연결이 끊긴 동안 명령을 쌓아 두지 않고 바로 실패시킨다(Lettuce 기본은 쌓아 두고 재연결을 기다림).
     * 캐시는 없어도 되므로 기다리지 않고 DB로 간다. 명령·연결 timeout은 application.properties에 둔다.
     */
    @Bean
    LettuceClientOptionsBuilderCustomizer rejectCommandsWhileDisconnected() {
        return options -> options.disconnectedBehavior(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }
}
