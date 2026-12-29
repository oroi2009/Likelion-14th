#!/bin/sh
# 테스트 앱(app.cache.project.enabled=true)이 프로젝트 목록·상세를 실제 Redis에 cache-aside로 보관하는지 확인한다 (ADR-0013).
# 대상은 테스트 앱(127.0.0.1:18080)과 테스트 Redis 컨테이너뿐이다. 토큰·비밀번호는 출력하지 않는다.
# 5번에서 Redis를 잠시 멈춘다(pause). 끝나면 되살리고 이 스크립트가 만든 프로젝트 키를 지운다.
#
#   sh gradlew loadtestData --args="run --app.cache.project.enabled=true"   # 다른 터미널
#   sh loadtest/redis/project-cache-check.sh
set -eu

C=likelion-loadtest-redis
API=http://127.0.0.1:18080
METRICS=http://127.0.0.1:18081/actuator/prometheus
PREFIX=likelion14:loadtest:project:v1
ACCOUNTS=.local/loadtest/accounts.json

docker inspect -f '{{index .Config.Labels "org.likelion.purpose"}}' "$C" | grep -qx isolated-loadtest \
  || { echo "$C 가 테스트 컨테이너가 아니다. 중단."; exit 1; }
curl -sf -o /dev/null "$METRICS" && grep -q 'Project cache enabled=true' .local/loadtest/app.log \
  || { echo "테스트 앱이 없거나 프로젝트 캐시가 꺼져 있다. 중단."; exit 1; }

r() { docker exec -i "$C" sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli "$@"' _ "$@"; }
HDR=$(mktemp); trap 'rm -f "$HDR"; docker unpause "$C" >/dev/null 2>&1 || true' EXIT
use() { python3 -I -c 'import json,sys; print("Authorization: Bearer "+json.load(open(sys.argv[1]))[int(sys.argv[2])-1]["token"])' "$ACCOUNTS" "$1" > "$HDR"; }
call() { curl -s -o /dev/null -w '%{http_code} %{time_total}s' -H @"$HDR" "$API$1"; }
body() { curl -s -H @"$HDR" "$API$1"; }
# 지표 요약: kind별 결과 누적 횟수
counts() { curl -sf "$METRICS" | python3 -I -c '
import re,sys
c={}
for line in sys.stdin:
    m=re.match(r"project_cache_total\{.*kind=\"(\w+)\",result=\"(\w+)\"\} (\S+)", line)
    if m: c[(m[1],m[2])]=int(float(m[3]))
print(" | ".join(k+": "+" ".join("%s=%d" % (x, c.get((k,x),0)) for x in ("cache_hit","miss","db","redis_error","skipped")) for k in ("list","detail")))'; }

OB=35; NON_OB=1
clear() { r --scan --pattern "$PREFIX:*" | while read -r k; do r UNLINK "$k" >/dev/null; done; }
clear
use $OB
ID=$(body /api/projects | python3 -I -c 'import json,sys; print(json.load(sys.stdin)["data"][0]["projectId"])')
clear

echo "== 1. 첫 요청은 DB에서 읽어 저장한다(10분 TTL)"
echo "목록 → $(call /api/projects), 상세 $ID → $(call /api/projects/$ID)"
echo "키: $(r --scan --pattern "$PREFIX:*" | sort | tr '\n' ' ')"
echo "목록 TTL = $(r TTL "$PREFIX:list")초, 크기 = $(r STRLEN "$PREFIX:list")바이트, 상세 크기 = $(r STRLEN "$PREFIX:detail:$ID")바이트"
echo "저장 값에 URL이 없다(objectKey만): $(r GET "$PREFIX:list" | grep -c 'https\?://' || true)건"
echo "지표: $(counts)"

echo; echo "== 2. 다음 요청은 Redis에서 읽는다(db가 늘지 않음), 응답도 같다"
A=$(body /api/projects); for _ in 1 2 3 4 5; do call /api/projects >/dev/null; call /api/projects/$ID >/dev/null; done; B=$(body /api/projects)
[ "$A" = "$B" ] && echo "적중 응답 = 첫 응답: 같음" || echo "적중 응답 = 첫 응답: 다름!"
echo "지표: $(counts)"

echo; echo "== 3. OB가 아니면 캐시가 있어도 403 (계정 $NON_OB)"
use $NON_OB
echo "목록 → $(call /api/projects), 상세 → $(call /api/projects/$ID)"
use $OB

echo; echo "== 4. DEL 하면 다음 요청이 DB에서 다시 채운다(운영 무효화 절차)"
r DEL "$PREFIX:list" "$PREFIX:detail:$ID" >/dev/null
echo "DEL 뒤 키 수 = $(r --scan --pattern "$PREFIX:*" | wc -l | tr -d ' ')"
call /api/projects >/dev/null
echo "요청 뒤 목록 키 있음 = $(r EXISTS "$PREFIX:list"), TTL = $(r TTL "$PREFIX:list")초"
echo "지표: $(counts)"

echo; echo "== 5. Redis 응답 없음(docker pause): DB로 읽어 계속 200"
docker pause "$C" >/dev/null
for i in 1 2 3 4 5 6 7; do echo "요청 $i → $(call /api/projects)"; done
echo "지표: $(counts)"
docker unpause "$C" >/dev/null
sleep 11
call /api/projects >/dev/null
echo "되살리고 11초 뒤 → $(call /api/projects)"
echo "지표: $(counts)"

clear
echo; echo "정리: 프로젝트 키 삭제 완료"
