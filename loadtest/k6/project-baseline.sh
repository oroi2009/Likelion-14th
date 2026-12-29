#!/bin/sh
# 프로젝트 조회(목록·상세) 기준 측정 3종을 차례로 실행한다 (이슈 #27, Redis 캐시 전후 비교용).
#   ① 요청당 SQL 종류·DB 명령 수 (순차 호출)
#   ② 닫힌 모델: 5 VU, 3분, 평소 지연
#   ③ 열린 모델: 도착률 고정, 처리 한계 + 커넥션 풀·CPU 표본
# 대상은 로컬 테스트 앱(18080)과 전용 테스트 MySQL 컨테이너뿐이다. DB에 쓰지 않는다.
# (②의 SQL 통계를 비우려고 performance_schema 요약 테이블만 TRUNCATE한다. 데이터 테이블은 건드리지 않는다.)
#
#   sh gradlew loadtestData --args=run                 # 다른 터미널
#   sh loadtest/k6/project-baseline.sh
#   LABEL=redis RATES=800,1600,2400 sh loadtest/k6/project-baseline.sh
#   LABEL=calib STEPS=3 OPEN_SCRIPT=loadtest/k6/read-arrival.js RATES=800,1200 sh loadtest/k6/project-baseline.sh
#
# 결과: .local/loadtest/project-<LABEL>-<시각>.txt (요약) 와 실행 폴더 .local/loadtest/runs/<시각>/
set -eu

LABEL=${LABEL:-baseline}
VUS=${VUS:-5}
DURATION=${DURATION:-3m}
RATES=${RATES:-400,800,1200,1600,2000,2400}
RAMP=${RAMP:-10s}
HOLD=${HOLD:-50s}
STEPS=${STEPS:-123}                       # 일부만: STEPS=3
OPEN_SCRIPT=${OPEN_SCRIPT:-loadtest/k6/project-read.js}  # 맥 상태 비교용: loadtest/k6/read-arrival.js (실험 08)
DB=likelion-loadtest-mysql
API=http://127.0.0.1:18080/api
PROM=http://127.0.0.1:18081/actuator/prometheus
OUT=$(pwd)/.local/loadtest/project-$LABEL-$(date +%Y%m%d-%H%M%S).txt

PID=$(lsof -tiTCP:18080 -sTCP:LISTEN || true)
[ -n "$PID" ] || { echo "테스트 앱이 18080에서 실행 중이 아니다."; exit 1; }
ps -o command= -p "$PID" | grep -q 'spring.config.location=file:.*\.local/loadtest/application.properties' \
  || { echo "18080 프로세스가 테스트 앱이 아니다. 중단."; exit 1; }
docker inspect -f '{{index .Config.Labels "com.docker.compose.project"}}' "$DB" | grep -qx likelion-loadtest \
  || { echo "$DB 가 테스트 컨테이너가 아니다. 중단."; exit 1; }

sql() { docker exec -i "$DB" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -B'; }
OB=$(python3 -I -c "import json,sys;print(json.load(open(sys.argv[1]))[34]['token'])" .local/loadtest/accounts.json)
call() { curl -fsS -o /dev/null -H "Authorization: Bearer $OB" "$API$1"; }

{
  echo "label=$LABEL started=$(date '+%Y-%m-%dT%H:%M:%S%z') commit=$(git rev-parse --short HEAD) dirty_files=$(git status --short | wc -l | tr -d ' ')"
  echo "app_args=$(ps -o command= -p "$PID" | tr ' ' '\n' | grep -E '^--(spring\.(datasource|jpa)|app\.)' | tr '\n' ' ')"

  case $STEPS in *1*) ;; *) exit 0;; esac
  echo; echo "== ① SQL 종류 (API마다 순차 20회, 워밍업 3회 뒤)"
  for path in /projects /projects/1; do
    for _ in 1 2 3; do call "$path"; done
    echo "TRUNCATE performance_schema.events_statements_summary_by_digest;" | sql
    for _ in $(seq 1 20); do call "$path"; done
    echo "-- GET $path : 요청당 횟수, 문장"
    echo "SELECT ROUND(COUNT_STAR/20,1), LEFT(DIGEST_TEXT,150) FROM performance_schema.events_statements_summary_by_digest
          WHERE SCHEMA_NAME='likelion_loadtest' ORDER BY COUNT_STAR DESC, DIGEST_TEXT;" | sql
  done

  echo; echo "== ① DB 명령 수 (count-commands.sh, 20회)"
  N=20 sh loadtest/k6/count-commands.sh | grep -E '^\| (API|---|GET /api/projects)'
} 2>&1 | tee "$OUT"

if case $STEPS in *2*) true;; *) false;; esac; then
echo; echo "== ② 닫힌 모델 ($VUS VU, $DURATION)" | tee -a "$OUT"
RES=$(MODE=closed VUS="$VUS" DURATION="$DURATION" SCRIPT=loadtest/k6/project-read.js NO_JFR=1 sh loadtest/k6/run-traced.sh 2>&1 | tail -3)
RUN=$(echo "$RES" | sed -n 's/^결과: //p')
echo "run=$RUN" >> "$OUT"
grep -E 'http_req_duration\{name:GET|http_req_failed|http_reqs' "$RUN/k6-summary.txt" | sed 's/^ *//' >> "$OUT"
python3 -I - "$RUN/access.log" >> "$OUT" <<'EOF'
import re, sys
L = re.compile(r'^(\d+) (\S+) (\d{3}) (\d+) "(\S+) (\S+) [^"]*"$')
by = {}
rows = [m for m in (L.match(x.strip()) for x in open(sys.argv[1])) if m and m.group(6).startswith('/api/projects')]
rows = rows[93:]  # 워밍업(setup: 목록 1 + OB 46명 × 2) 제외
for m in rows:
    k = 'GET /projects' if m.group(6) == '/api/projects' else 'GET /projects/{id}'
    by.setdefault(k, []).append(int(m.group(4)) / 1000)
p = lambda xs, q: sorted(xs)[min(len(xs) - 1, int(q * len(xs)))]
print('서버 시간(접근 로그, ms) | API | 건수 | p50 | p95 | p99 | max')
for k, xs in sorted(by.items()):
    print(f'| {k} | {len(xs)} | {p(xs,.5):.1f} | {p(xs,.95):.1f} | {p(xs,.99):.1f} | {max(xs):.1f} |')
EOF
fi

case $STEPS in *3*) ;; *) echo; echo "요약: $OUT"; exit 0;; esac
echo; echo "== ③ 열린 모델 ($OPEN_SCRIPT, RATES=$RATES)" | tee -a "$OUT"
# 표본 수집: 2초마다 Hikari active·pending과 앱 CPU, MySQL CPU
SAMPLES=$(mktemp "$(pwd)/.local/loadtest/samples.XXXXXX")
( while :; do
    P=$(curl -fsS "$PROM" 2>/dev/null | awk '/^hikaricp_connections_active\{/{a=$2} /^hikaricp_connections_pending\{/{p=$2} END{print a" "p}')
    C=$(ps -o %cpu= -p "$PID" | tr -d ' ')
    M=$(cat "$SAMPLES.mysql" 2>/dev/null || echo -)
    echo "$(python3 -I -c 'import time;print(int(time.time()*1000))') $P $C $M" >> "$SAMPLES"
    sleep 2
  done ) &
SAMPLER=$!
( while :; do docker stats --no-stream --format '{{.CPUPerc}}' "$DB" | tr -d '%' > "$SAMPLES.mysql.tmp" && mv "$SAMPLES.mysql.tmp" "$SAMPLES.mysql"; done ) &
DSTATS=$!
trap 'kill $SAMPLER $DSTATS 2>/dev/null || true; rm -f "$SAMPLES" "$SAMPLES.mysql" "$SAMPLES.mysql.tmp"' EXIT

curl -fsS "$PROM" | grep -E '^(hikaricp_|auth_user_check_|project_cache_|cache_redis_)' > "$SAMPLES.before"
RES=$(MODE=open RATES="$RATES" RAMP="$RAMP" HOLD="$HOLD" SCRIPT="$OPEN_SCRIPT" NO_JFR=1 sh loadtest/k6/run-traced.sh 2>&1 | tail -3)
RUN=$(echo "$RES" | sed -n 's/^결과: //p')
curl -fsS "$PROM" | grep -E '^(hikaricp_|auth_user_check_|project_cache_|cache_redis_)' > "$RUN/hikari-after.txt"
mv "$SAMPLES.before" "$RUN/hikari-before.txt"
kill $SAMPLER $DSTATS 2>/dev/null || true
cp "$SAMPLES" "$RUN/samples.txt"
echo "run=$RUN" >> "$OUT"
RAMP_S=$(echo "$RAMP" | sed 's/s$//')
HOLD_S=$(echo "$HOLD" | sed 's/s$//')
python3 -I loadtest/k6/arrival-stages.py "$RUN" "$RATES" "$RAMP_S" "$HOLD_S" >> "$OUT"
python3 -I - "$RUN/hikari-before.txt" "$RUN/hikari-after.txt" >> "$OUT" <<'EOF'
import re, sys
def load(p):
    d = {}
    for l in open(p):
        m = re.match(r'^(auth_user_check_total|project_cache_total|cache_redis_failure_total)\{([^}]*)\} (\S+)', l)
        if m:
            tags = dict(re.findall(r'(\w+)="([^"]*)"', m[2]))
            k = (m[1], tags.get('store') or tags.get('kind') or tags.get('command') or '', tags.get('result', ''))
            d[k] = float(m[3])
    return d
b, a = load(sys.argv[1]), load(sys.argv[2])
for metric in ('auth_user_check_total', 'project_cache_total', 'cache_redis_failure_total'):
    parts = [f'{k[1]}:{k[2]}={int(a[k]-b.get(k,0))}' for k in sorted(a) if k[0] == metric and a[k]-b.get(k,0) > 0]
    if parts:
        print(f'{metric}: ' + ' '.join(parts))
EOF
grep -E 'http_req_failed|http_reqs|dropped_iterations|vus_max' "$RUN/k6-summary.txt" | sed 's/^ *//' >> "$OUT"

echo; echo "요약: $OUT"; cat "$OUT"
