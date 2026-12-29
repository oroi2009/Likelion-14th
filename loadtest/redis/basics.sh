#!/bin/sh
# 로컬 테스트 Redis(likelion-loadtest-redis)에서 캐시의 기본 동작을 직접 확인한다 (이슈 #27 학습용).
# 확인: 비밀번호, 설정, TTL 만료, 즉시 삭제, 접두사 삭제, 메모리 한도와 eviction, 재시작 시 데이터 소멸.
# 대상은 테스트 컨테이너뿐이다. 이 스크립트가 쓰는 키(basics:*, fill:*, redis-benchmark의 key:__rand_int__)만 지운다.
# 7번에서 컨테이너를 재시작하므로 캐시에 있던 다른 키도 사라진다(영속성 꺼짐).
#
#   docker compose -f compose.loadtest.yml up -d --no-deps redis
#   sh loadtest/redis/basics.sh
set -eu

C=likelion-loadtest-redis
docker inspect -f '{{index .Config.Labels "org.likelion.purpose"}}' "$C" | grep -qx isolated-loadtest \
  || { echo "$C 가 테스트 컨테이너가 아니다. 중단."; exit 1; }
# 비밀번호는 컨테이너 안 환경변수로만 쓴다 (화면에 출력하지 않음)
r() { docker exec -i "$C" sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli "$@"' _ "$@"; }
clean() { r EVAL "for _,p in ipairs(ARGV) do local c='0' repeat local res=redis.call('SCAN',c,'MATCH',p,'COUNT',1000) c=res[1] for _,k in ipairs(res[2]) do redis.call('DEL',k) end until c=='0' end return 1" 0 'basics:*' 'fill:*' >/dev/null; }
wait_ready() { for _ in $(seq 1 30); do r PING 2>/dev/null | grep -q PONG && return 0; sleep 1; done; echo "Redis가 준비되지 않았다"; exit 1; }

echo "== 0. 버전·설정"
r INFO server | grep -E '^redis_version'
for k in maxmemory maxmemory-policy save appendonly; do echo "$k = $(r CONFIG GET "$k" | tail -1)"; done
clean

echo; echo "== 1. 비밀번호 없이 접근"
docker exec "$C" redis-cli PING 2>&1 | head -1

echo; echo "== 2. TTL: 3초 뒤 사라지는가"
r SET basics:ttl hello EX 3 >/dev/null
echo "직후 GET = $(r GET basics:ttl), 남은 TTL = $(r TTL basics:ttl)초"
sleep 4
echo "4초 뒤 GET = '$(r GET basics:ttl)' (빈 값 = 만료), TTL = $(r TTL basics:ttl) (-2 = 키 없음)"
r SET basics:forever v >/dev/null
echo "TTL 없이 저장한 키의 TTL = $(r TTL basics:forever) (-1 = 만료 없음)"

echo; echo "== 3. 즉시 삭제(무효화)"
r SET basics:user:42 '{"memberId":12,"role":"OB"}' EX 60 >/dev/null
echo "삭제 전 = $(r GET basics:user:42)"
echo "DEL 결과 = $(r DEL basics:user:42) (지운 개수)"
echo "삭제 후 = '$(r GET basics:user:42)'"

echo; echo "== 4. 접두사로 여러 키 지우기 (KEYS 대신 SCAN)"
for i in 1 2 3 4 5 6; do r SET "basics:project:v1:detail:$i" "p$i" EX 600 >/dev/null; done
r SET basics:project:v1:list all EX 600 >/dev/null
echo "지우기 전 개수 = $(r --scan --pattern 'basics:project:v1:*' | wc -l | tr -d ' ')"
clean
echo "지운 뒤 개수 = $(r --scan --pattern 'basics:project:v1:*' | wc -l | tr -d ' ')"

# 100KB 값 1,000개(약 100MB)를 SET 명령으로 차례로 보낸다 (RESP 형식, redis-cli --pipe)
fill() { python3 -I -c '
import sys
v = "x" * 100000
out = sys.stdout
for i in range(1, 1001):
    k = "fill:%d" % i
    out.write("*3\r\n$3\r\nSET\r\n$%d\r\n%s\r\n$%d\r\n%s\r\n" % (len(k), k, len(v), v))
' | docker exec -i "$C" sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --pipe' 2>&1 | tail -1; }

echo; echo "== 5. 메모리 한도(64MB)를 넘기면: allkeys-lru (오래 안 쓴 키부터 버림)"
before=$(r INFO stats | awk -F: '/^evicted_keys/{print $2}' | tr -d '\r')
echo "보내기 결과: $(fill)"
after=$(r INFO stats | awk -F: '/^evicted_keys/{print $2}' | tr -d '\r')
echo "남은 fill 키 = $(r --scan --pattern 'fill:*' | wc -l | tr -d ' ')개, 버려진 키 = $((after - before))개, 사용 메모리 = $(r INFO memory | awk -F: '/^used_memory_human/{print $2}' | tr -d '\r')"
echo "먼저 쓴 fill:1~100 중 남은 수 = $(for i in $(seq 1 100); do echo "EXISTS fill:$i"; done | docker exec -i "$C" sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli' | awk '{s+=$1} END{print s}')"
echo "마지막 fill:901~1000 중 남은 수 = $(for i in $(seq 901 1000); do echo "EXISTS fill:$i"; done | docker exec -i "$C" sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli' | awk '{s+=$1} END{print s}')"
clean

echo; echo "== 6. 같은 상황에서 noeviction이면: 한도 이후 쓰기가 실패한다"
r CONFIG SET maxmemory-policy noeviction >/dev/null
echo "보내기 결과: $(fill)"
echo "남은 fill 키 = $(r --scan --pattern 'fill:*' | wc -l | tr -d ' ')개"
r CONFIG SET maxmemory-policy allkeys-lru >/dev/null
clean
echo "정책 복구 = $(r CONFIG GET maxmemory-policy | tail -1)"

echo; echo "== 7. 재시작하면: 영속성을 껐으므로 데이터가 사라진다"
r SET basics:restart survive >/dev/null
echo "재시작 전 = $(r GET basics:restart)"
docker restart "$C" >/dev/null
wait_ready
echo "재시작 후 = '$(r GET basics:restart)' (빈 값 = 사라짐), 키 개수 = $(r DBSIZE)"

echo; echo "== 8. 처리 속도 (컨테이너 안 루프백, 연결 1개·순차. 앱→Docker 왕복은 구현 후 앱에서 잰다)"
docker exec "$C" sh -c 'redis-benchmark -a "$REDIS_PASSWORD" -q -t set,get -n 20000 -c 1 -d 200 --csv 2>/dev/null' | grep -v '^"test"'
r DEL key:__rand_int__ >/dev/null   # redis-benchmark가 남긴 키
clean
