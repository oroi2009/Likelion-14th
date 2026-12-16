#!/bin/sh
# k6 부하와 JFR 기록을 같은 구간으로 묶어 실행하고, 결과를 한 폴더에 모은다.
# 대상은 LoadTestDataTool run으로 띄운 로컬 테스트 앱(18080)뿐이다.
#
#   sh loadtest/k6/run-traced.sh                       # 5 VU, 3분
#   VUS=5 DURATION=3m sh loadtest/k6/run-traced.sh
#   NO_JFR=1 sh loadtest/k6/run-traced.sh              # JFR 없이 (관찰자 효과 비교용)
#
# 결과: .local/loadtest/runs/<시각>/ (k6 요약·원시 결과, JFR, 접근 로그 구간)
# 분석: sh gradlew loadtestTail --args=.local/loadtest/runs/<시각>
set -eu

VUS=${VUS:-5}
DURATION=${DURATION:-3m}
SCRIPT=${SCRIPT:-loadtest/k6/read-smoke.js}
ACCESS=.local/loadtest/access/access.log

PID=$(lsof -tiTCP:18080 -sTCP:LISTEN || true)
[ -n "$PID" ] || { echo "테스트 앱이 18080에서 실행 중이 아니다. sh gradlew loadtestData --args=run 먼저."; exit 1; }
ps -o command= -p "$PID" | grep -q 'spring.config.location=file:.*\.local/loadtest/application.properties' \
  || { echo "18080 프로세스가 테스트 앱이 아니다. 중단."; exit 1; }
[ -f "$ACCESS" ] || { echo "접근 로그가 없다. prepare 후 앱을 다시 시작해야 한다."; exit 1; }

RUN=$(pwd)/.local/loadtest/runs/$(date +%Y%m%d-%H%M%S)
mkdir -p "$RUN"
chmod 700 "$RUN"
START_LINE=$(($(wc -l < "$ACCESS") + 1))
JAVA_HOME_BIN=$(dirname "$(ps -o comm= -p "$PID")")

{
  echo "vus=$VUS duration=$DURATION script=$SCRIPT jfr=$([ -n "${NO_JFR:-}" ] && echo off || echo on)"
  echo "started=$(date '+%Y-%m-%dT%H:%M:%S%z')"
  echo "commit=$(git rev-parse --short HEAD) dirty_files=$(git status --short | wc -l | tr -d ' ')"
  echo "app_pid=$PID"
  # 실험용 덮어쓰기(커넥션 풀·Hibernate 설정)가 있으면 같이 남긴다. 설정 파일 경로는 빼고 기록한다.
  echo "app_args=$(ps -o command= -p "$PID" | tr ' ' '\n' | grep -E '^--(spring\.(datasource|jpa)|app\.auth)' | tr '\n' ' ')"
} > "$RUN/meta.txt"

if [ -z "${NO_JFR:-}" ]; then
  # profile 설정 + 짧은 이벤트까지 남기도록 임계값을 1ms로 낮춘다. (오버헤드가 늘어난다는 점을 결과에 기록)
  "$JAVA_HOME_BIN/jcmd" "$PID" JFR.start name=loadtest settings=profile filename="$RUN/app.jfr" \
    jdk.SocketRead#threshold=1ms jdk.SocketWrite#threshold=1ms \
    jdk.ThreadPark#threshold=1ms jdk.JavaMonitorEnter#threshold=1ms jdk.JavaMonitorWait#threshold=1ms \
    > /dev/null
fi

set +e
{ k6 run --out json="$RUN/k6.json.gz" -e VUS="$VUS" -e DURATION="$DURATION" "$SCRIPT"; echo $? > "$RUN/.k6-exit"; } 2>&1 | tee "$RUN/k6-summary.txt"
K6_STATUS=$(cat "$RUN/.k6-exit")
set -e

if [ -z "${NO_JFR:-}" ]; then
  "$JAVA_HOME_BIN/jcmd" "$PID" JFR.stop name=loadtest > /dev/null
fi
tail -n +"$START_LINE" "$ACCESS" > "$RUN/access.log"
echo "finished=$(date '+%Y-%m-%dT%H:%M:%S%z') k6_exit=$K6_STATUS requests_logged=$(wc -l < "$RUN/access.log" | tr -d ' ')" >> "$RUN/meta.txt"

echo
echo "결과: $RUN"
echo "분석: sh gradlew loadtestTail --args=$RUN"
