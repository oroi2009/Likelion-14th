#!/bin/sh
# 테스트 앱(app.cache.auth.mode=redis)이 실제 Redis로 인증 정보를 캐시하고, Redis 장애 때 DB로 전환하는지 확인한다 (ADR-0012).
# 대상은 테스트 앱(127.0.0.1:18080)과 테스트 Redis 컨테이너뿐이다. 토큰·비밀번호는 출력하지 않는다.
# 4·5번에서 Redis를 잠시 멈춘다(pause, stop). 끝나면 되살리고 이 스크립트가 만든 인증 키를 지운다.
#
#   sh gradlew loadtestData --args="run --app.cache.auth.mode=redis"   # 다른 터미널
#   sh loadtest/redis/auth-cache-check.sh
set -eu

C=likelion-loadtest-redis
API=http://127.0.0.1:18080
METRICS=http://127.0.0.1:18081/actuator/prometheus
PREFIX=likelion14:loadtest:auth:v1:user
ACCOUNTS=.local/loadtest/accounts.json

docker inspect -f '{{index .Config.Labels "org.likelion.purpose"}}' "$C" | grep -qx isolated-loadtest \
  || { echo "$C 가 테스트 컨테이너가 아니다. 중단."; exit 1; }
curl -sf -o /dev/null "$METRICS" && grep -q 'Auth user cache mode=redis' .local/loadtest/app.log \
  || { echo "테스트 앱이 없거나 redis 모드가 아니다. 중단."; exit 1; }

r() { docker exec -i "$C" sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli "$@"' _ "$@"; }
# accounts.json의 n번째 계정(1부터) 토큰. 화면에 출력하지 않고 curl 헤더 파일로만 쓴다
HDR=$(mktemp); trap 'rm -f "$HDR"; docker unpause "$C" >/dev/null 2>&1 || true; docker start "$C" >/dev/null 2>&1 || true' EXIT
use() { python3 -I -c 'import json,sys; print("Authorization: Bearer "+json.load(open(sys.argv[1]))[int(sys.argv[2])-1]["token"])' "$ACCOUNTS" "$1" > "$HDR"; }
uid() { python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))[int(sys.argv[2])-1]["userId"])' "$ACCOUNTS" "$1"; }
role() { python3 -I -c 'import json,sys; print(json.load(open(sys.argv[1]))[int(sys.argv[2])-1]["role"])' "$ACCOUNTS" "$1"; }
call() { curl -s -o /dev/null -w '%{http_code} %{time_total}s' -H @"$HDR" "$API$1"; }
# 지표 요약: 결과별 누적 횟수(store="redis")와 차단기 상태
counts() { curl -sf "$METRICS" | python3 -I -c '
import re,sys
c={}; o="?"
for line in sys.stdin:
    m=re.match(r"auth_user_check_total\{.*result=\"(\w+)\",store=\"redis\"\} (\S+)", line)
    if m: c[m[1]]=int(float(m[2]))
    if line.startswith("cache_redis_circuit_open{"): o=int(float(line.split()[-1]))
print(" ".join("%s=%d" % (k, c.get(k,0)) for k in ("cache_hit","db","redis_error","skipped","decode_error")), "circuit_open=%s" % o)'; }

OB=35; NON_OB=1
r --scan --pattern "$PREFIX:*" | while read -r k; do r UNLINK "$k" >/dev/null; done

echo "== 1. 첫 요청은 DB에서 읽고 Redis에 저장한다 (계정 $OB, 역할 $(role $OB))"
use $OB
echo "GET /api/projects → $(call /api/projects)"
KEY="$PREFIX:$(uid $OB)"
echo "저장된 값 = $(r GET "$KEY"), 남은 TTL = $(r TTL "$KEY")초"
echo "지표: $(counts)"

echo; echo "== 2. 다음 요청은 Redis에서 읽는다(DB 확인 횟수가 늘지 않음)"
for _ in 1 2 3 4 5; do call /api/projects >/dev/null; done
echo "5번 더 요청한 뒤 지표: $(counts)"

echo; echo "== 3. OB가 아니면 캐시가 있어도 403 (계정 $NON_OB, 역할 $(role $NON_OB))"
use $NON_OB
call /api/projects >/dev/null
echo "GET /api/projects → $(call /api/projects) (두 번째 = 캐시 적중)"
echo "저장된 값 = $(r GET "$PREFIX:$(uid $NON_OB)")"

echo; echo "== 4. Redis 응답 없음(docker pause): timeout 뒤 DB로 확인, 실패가 이어지면 Redis를 건너뛴다"
use $OB
docker pause "$C" >/dev/null
for i in 1 2 3 4 5 6 7; do echo "요청 $i → $(call /api/projects)"; done
echo "지표: $(counts)"
docker unpause "$C" >/dev/null
echo "되살린 뒤 바로 → $(call /api/projects) (아직 건너뛰는 중)"
sleep 11
echo "11초 뒤 → $(call /api/projects) (시험 요청)"
echo "지표: $(counts)"

echo; echo "== 5. Redis 정지(docker stop): 연결 거부, DB로 확인"
docker stop "$C" >/dev/null
for i in 1 2 3; do echo "요청 $i → $(call /api/projects)"; done
docker start "$C" >/dev/null
for _ in $(seq 1 30); do r PING 2>/dev/null | grep -q PONG && break; sleep 1; done
sleep 11
call /api/projects >/dev/null
echo "재시작 + 11초 뒤 → $(call /api/projects), 다시 저장됨 = $(r EXISTS "$KEY")"
echo "지표: $(counts)"

r --scan --pattern "$PREFIX:*" | while read -r k; do r UNLINK "$k" >/dev/null; done
echo; echo "정리: 인증 키 삭제 완료"
