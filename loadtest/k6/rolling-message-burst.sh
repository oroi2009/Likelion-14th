#!/bin/sh
# 롤링페이퍼 requestId 동시 요청 시험 한 번: k6 실행 → 응답끼리 비교 → DB 확인.
# 테스트 앱(18080)과 테스트 DB에서만 동작한다. 실행 전에 reset-writes로 추가 메시지를 비운다.
#
#   MODE=same sh loadtest/k6/rolling-message-burst.sh      # same | conflict | foreign | hot
set -eu
MODE=${MODE:-same}

PID=$(lsof -tiTCP:18080 -sTCP:LISTEN || true)
[ -n "$PID" ] || { echo "테스트 앱이 18080에서 실행 중이 아니다."; exit 1; }
ps -o command= -p "$PID" | grep -q 'spring.config.location=file:.*\.local/loadtest/application.properties' \
  || { echo "18080 프로세스가 테스트 앱이 아니다. 중단."; exit 1; }

OUT=.local/loadtest/runs/rolling-$MODE-$(date +%Y%m%d-%H%M%S)
mkdir -p "$OUT"; chmod 700 "$OUT"

# 테스트 DB 전역 카운터. INSERT 시도 수 - 실제 저장 수 = 먼저 조회 확인을 통과하고 UNIQUE에 막힌 요청 수
mysqlstat() {
  docker exec likelion-loadtest-mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -B -e "SELECT name,count FROM information_schema.innodb_metrics WHERE name IN (\"lock_deadlocks\",\"lock_row_lock_waits\"); SHOW GLOBAL STATUS WHERE Variable_name IN (\"Com_insert\",\"Com_rollback\")"' | awk '{printf "%s=%s ", $1, $2}'
}
sh gradlew -q loadtestData --args=reset-writes > "$OUT/reset.txt"
BEFORE=$(mysqlstat)
set +e
MODE=$MODE k6 run --quiet --log-format=raw loadtest/k6/rolling-message-burst.js > "$OUT/k6.txt" 2>&1
echo "k6_exit=$?" >> "$OUT/k6.txt"
set -e
AFTER=$(mysqlstat)
printf 'before %s\nafter  %s\n' "$BEFORE" "$AFTER" > "$OUT/mysql.txt"
grep '^RESULT ' "$OUT/k6.txt" | sed 's/^RESULT //' > "$OUT/results.jsonl"
sh gradlew -q loadtestData --args=check-writes > "$OUT/check.txt"

echo "== $MODE ($OUT)"
# 그룹·상태별 개수, 그리고 201 응답이 가리키는 messageId·sentAt이 몇 종류인지
if [ "$MODE" = foreign ]; then
  sed -E 's/.*"status":([0-9]+).*/\1/' "$OUT/results.jsonl" | sort | uniq -c | awk '{printf "  status=%s count=%s (보낸 사람 모두 다름)\n", $2, $1}'
else
  sed -E 's/.*"group":"([^"]*)","status":([0-9]+).*/\1 \2/' "$OUT/results.jsonl" | sort | uniq -c | awk '{printf "  group=%s status=%s count=%s\n", $2, $3, $1}'
fi
echo "  201 응답의 messageId 종류: $(grep '"status":201' "$OUT/results.jsonl" | sed -E 's/.*"messageId":([0-9]+).*/\1/' | sort -u | wc -l | tr -d ' ')"
echo "  201 응답의 sentAt 종류:    $(grep '"status":201' "$OUT/results.jsonl" | sed -E 's/.*"sentAt":"([^"]*)".*/\1/' | sort -u | wc -l | tr -d ' ')"
echo "  409 응답에 messageId가 담긴 수: $(grep '"status":409' "$OUT/results.jsonl" | grep -vc '"messageId":null' || true)"
echo "  409 code: $(grep '"status":409' "$OUT/results.jsonl" | sed -E 's/.*"code":"([^"]*)".*/\1/' | sort | uniq -c | tr -s ' ' | tr '\n' ' ')"
grep -E 'k6_exit|http_req_duration\.' "$OUT/k6.txt" | tr -s ' ' | sed 's/^/  /'
sed 's/^/  DB /' "$OUT/check.txt" | grep -E 'messages|requestIds|self|open'
python3 -I - "$BEFORE" "$AFTER" "$(grep '^messages added' "$OUT/check.txt" | awk '{print $NF}')" <<'PY'
import sys
p = lambda s: {k: int(v) for k, v in (x.split('=') for x in s.split())}
b, a, saved = p(sys.argv[1]), p(sys.argv[2]), int(sys.argv[3])
d = {k: a[k] - b[k] for k in a}
print(f"  MySQL INSERT {d['Com_insert']} (저장 {saved}, UNIQUE에 막힘 {d['Com_insert'] - saved}) / ROLLBACK {d['Com_rollback']} / 행 잠금 대기 {d['lock_row_lock_waits']} / 교착 {d['lock_deadlocks']}")
PY
