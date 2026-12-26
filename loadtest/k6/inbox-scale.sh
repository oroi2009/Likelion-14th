#!/bin/sh
# 받은 메시지 조회 데이터 증가 실험(이슈 #25)의 조건 4개를 차례로 실행한다.
# 조건마다: 대량 데이터 정리 → 목표치로 채움(통계 재계산 포함) → 앱 재시작 → heavy·light 각 3분 → 앱 종료.
# 대상은 전용 테스트 컨테이너와 로컬 테스트 앱(18080)뿐이다. 운영 DB·서버에 연결하지 않는다.
#
#   sh loadtest/k6/inbox-scale.sh            # 5 VU, 3분
#   VUS=5 DURATION=3m sh loadtest/k6/inbox-scale.sh
#
# 결과: .local/loadtest/runs/<시각>/ 와 .local/loadtest/inbox-scale-stages.txt (조건 ↔ 실행 폴더, 실행 계획)
set -eu

VUS=${VUS:-5}
DURATION=${DURATION:-3m}
STAGES=.local/loadtest/inbox-scale-stages.txt
GRADLE="sh gradlew -q"

# 이름 회원1목표 전체목표 (0 0 = 기본 800건 그대로)
CONDITIONS="c0-base:0:0 c1-heavy1k:1000:1400 c2-heavy10k:10000:10400 c3-total100k:10000:100000"

stop_app() {
  PID=$(lsof -tiTCP:18080 -sTCP:LISTEN || true)
  [ -z "$PID" ] && return 0
  kill "$PID"
  for _ in $(seq 1 30); do lsof -tiTCP:18080 -sTCP:LISTEN >/dev/null 2>&1 || return 0; sleep 1; done
  echo "앱이 종료되지 않았다"; exit 1
}

explain() {
  # 테스트 컨테이너 안에서 읽기 전용으로 실행 계획만 본다
  docker exec -i likelion-loadtest-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot likelion_loadtest -E' <<SQL 2>/dev/null | grep -E 'actual time' | head -2
EXPLAIN ANALYZE SELECT m.id, m.body, m.is_anonymous, CASE WHEN m.is_anonymous THEN NULL ELSE s.display_name END, m.created_at
FROM rolling_messages m JOIN members s ON s.id = m.sender_member_id
WHERE m.recipient_member_id = $1 ORDER BY m.created_at DESC, m.id DESC;
SQL
}

lsof -tiTCP:18080 -sTCP:LISTEN >/dev/null 2>&1 && { echo "18080이 이미 사용 중이다. 테스트 앱을 먼저 종료한다."; exit 1; }
echo "started=$(date '+%Y-%m-%dT%H:%M:%S%z') vus=$VUS duration=$DURATION commit=$(git rev-parse --short HEAD)" > "$STAGES"

for c in $CONDITIONS; do
  NAME=${c%%:*}; REST=${c#*:}; M1=${REST%%:*}; TOTAL=${REST#*:}
  echo "== $NAME (member1=$M1 total=$TOTAL)"
  $GRADLE loadtestData --args=scale-clear > /dev/null
  [ "$M1" != 0 ] && $GRADLE loadtestData --args="scale-seed $M1 $TOTAL" > /dev/null
  $GRADLE loadtestData --args=scale-status | sed "s/^/$NAME status: /" >> "$STAGES"
  echo "$NAME explain member1: $(explain 1 | tr -s ' ' | tr '\n' ' ')" >> "$STAGES"
  echo "$NAME explain member2: $(explain 2 | tr -s ' ' | tr '\n' ' ')" >> "$STAGES"

  $GRADLE loadtestData --args=run > .local/loadtest/inbox-scale-app.out 2>&1 &
  for _ in $(seq 1 120); do lsof -tiTCP:18080 -sTCP:LISTEN >/dev/null 2>&1 && break; sleep 1; done
  sleep 3
  for TARGET in heavy light; do
    export TARGET
    OUT=$(VUS="$VUS" DURATION="$DURATION" SCRIPT=loadtest/k6/inbox-scale.js NO_JFR=1 sh loadtest/k6/run-traced.sh 2>&1 | tail -3)
    RUN=$(echo "$OUT" | sed -n 's/^결과: //p')
    echo "$NAME $TARGET run=$RUN" >> "$STAGES"
  done
  stop_app
  wait 2>/dev/null || true
done

$GRADLE loadtestData --args=scale-clear > /dev/null
echo "finished=$(date '+%Y-%m-%dT%H:%M:%S%z') (scale data cleared)" >> "$STAGES"
echo "완료: $STAGES"
