#!/bin/sh
# API 하나를 N번 순서대로 호출하고, 그동안 MySQL이 받은 명령 수를 요청당 평균으로 계산한다.
# 대상은 로컬 테스트 앱(18080)과 테스트 DB 컨테이너뿐이다. 비밀번호는 컨테이너 안 환경변수로만 쓴다.
#
#   sh loadtest/k6/count-commands.sh            # 20회씩
#   N=50 sh loadtest/k6/count-commands.sh
#
# 주의: 전역 카운터라 같은 시간에 다른 요청이 있으면 섞인다. 부하 실행 중에는 돌리지 않는다.
set -eu

N=${N:-20}
DB=likelion-loadtest-mysql
API=http://127.0.0.1:18080/api
ACCOUNTS=.local/loadtest/accounts.json

PID=$(lsof -tiTCP:18080 -sTCP:LISTEN || true)
[ -n "$PID" ] || { echo "테스트 앱이 18080에서 실행 중이 아니다."; exit 1; }
ps -o command= -p "$PID" | grep -q 'spring.config.location=file:.*\.local/loadtest/application.properties' \
  || { echo "18080 프로세스가 테스트 앱이 아니다. 중단."; exit 1; }

token() { python3 -I -c "import json,sys;print(json.load(open(sys.argv[1]))[int(sys.argv[2])]['token'])" "$ACCOUNTS" "$1"; }
GEN14=$(token 0)
OB=$(token 34)

status() {
  docker exec "$DB" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -B -e "SHOW GLOBAL STATUS WHERE Variable_name IN (\"Questions\",\"Com_select\",\"Com_set_option\",\"Com_commit\",\"Com_rollback\")"' \
    | awk '{printf "%s=%s ", $1, $2}'
}

measure() { # $1 이름, $2 토큰, $3 경로
  for _ in 1 2 3; do curl -fsS -o /dev/null -H "Authorization: Bearer $2" "$API$3"; done # 워밍업
  before=$(status)
  i=0
  while [ "$i" -lt "$N" ]; do
    curl -fsS -o /dev/null -H "Authorization: Bearer $2" "$API$3"
    i=$((i + 1))
  done
  after=$(status)
  python3 -I - "$1" "$N" "$before" "$after" <<'EOF'
import sys
name, n, b, a = sys.argv[1], int(sys.argv[2]), sys.argv[3], sys.argv[4]
p = lambda s: {k: int(v) for k, v in (x.split('=') for x in s.split())}
b, a = p(b), p(a)
d = {k: (a[k] - b[k]) / n for k in a}
# Questions에는 SHOW STATUS 자신(1회)이 들어가므로 뺀다.
q = (a['Questions'] - b['Questions'] - 1) / n
print(f"| {name} | {q:.1f} | {d['Com_select']:.1f} | {d['Com_set_option']:.1f} | {d['Com_commit']:.1f} | {d['Com_rollback']:.1f} |")
EOF
}

echo "앱 설정: $(ps -o command= -p "$PID" | tr ' ' '\n' | grep -E '^--spring\.(datasource|jpa)' | tr '\n' ' ')"
echo "| API | 전체 | SELECT | SET | COMMIT | ROLLBACK |"
echo "| --- | ---: | ---: | ---: | ---: | ---: |"
measure "GET /api/members/me" "$GEN14" /members/me
measure "GET /api/rolling-papers/recipients" "$GEN14" /rolling-papers/recipients
measure "GET /api/rolling-papers/messages/me" "$GEN14" /rolling-papers/messages/me
measure "GET /api/projects" "$OB" /projects
measure "GET /api/projects/1" "$OB" /projects/1
