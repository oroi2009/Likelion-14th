#!/bin/sh
# 다른 회사 모델(Antigravity CLI `agy`, 기본 Gemini)에게 변경분을 읽기 전용으로 교차 검증받는다.
# 위험한 지점(권한·인증, 정합성, 장애 경로, 설계 결정)과 PR 직전 최종 검토에만 쓴다.
#
#   sh scripts/cross-review.sh                                    # main...HEAD 전체 diff
#   RANGE=HEAD~1 sh scripts/cross-review.sh                         # 마지막 커밋만
#   RANGE=7b95b1f~1..7b95b1f FOCUS="ADR 설계 검토" \
#     FILES="src/main/java/.../JwtAuthenticationFilter.java docs/adr/0011-cache-jwt-user-existence-check.md" \
#     sh scripts/cross-review.sh                                    # 특정 커밋 + 참고 파일
#   MODEL=gemini-4-neon-xhigh sh scripts/cross-review.sh             # 모델 바꾸기 (`agy models`)
#
# 원칙
# - 클로드의 결론·설명은 넘기지 않는다. 코드·문서·요구사항만 넘겨 독립적으로 보게 한다
# - 넘기는 내용은 Google 쪽 서비스로 전송된다. 비밀 파일은 넘기지 않고, 비밀처럼 보이는 문자열이 있으면 중단한다
# - 상대 모델은 코드를 바꾸지 않는다(plan 모드, 비어 있는 작업 폴더에서 실행)
# - 지적은 그대로 반영하지 않는다. 지적마다 코드·테스트로 확인해 반영 또는 반박 근거를 PR "교차 검증"에 남긴다
#
# 결과: .local/cross-review/<시각>/ (review-input.md = 보낸 내용, review.md = 응답). 커밋하지 않는다.
set -eu

AGY=${AGY:-$HOME/.local/bin/agy}
MODEL=${MODEL:-gemini-4-neon-high}
RANGE=${RANGE:-main...HEAD}
FOCUS=${FOCUS:-정확성 버그, 권한·인증 우회, 장애·예외 경로, 정합성}
FILES=${FILES:-}
case $MODEL in claude*) echo "교차 검증에는 다른 회사 모델을 쓴다 (MODEL=$MODEL). 중단."; exit 1;; esac
[ -x "$AGY" ] || { echo "agy가 없다: $AGY"; exit 1; }

ROOT=$(git rev-parse --show-toplevel)
cd "$ROOT"
OUT=$ROOT/.local/cross-review/$(date +%Y%m%d-%H%M%S)
WORK=$OUT/work
mkdir -p "$WORK"
chmod 700 "$ROOT/.local/cross-review" "$OUT"
IN=$WORK/review-input.md

# 넘기지 않는 경로: 로컬 비밀·설정(.local), 비밀 설정 파일, 환경 파일
case $RANGE in *..*) LOG_RANGE=$(echo "$RANGE" | sed 's/\.\.\./../');; *) LOG_RANGE="$RANGE..HEAD";; esac
for f in $FILES; do
  case $f in .local/*|*application-secret*|*.env) echo "넘기지 않는 파일이다: $f"; exit 1;; esac
  [ -f "$f" ] || { echo "파일이 없다: $f"; exit 1; }
done

{
  cat <<EOF
# 코드 리뷰 요청

당신은 이 저장소를 처음 보는 시니어 백엔드 리뷰어다. 아래 변경분과 참고 자료만 근거로 독립적으로 검토한다.
이 작업 폴더의 이 파일 외에는 아무것도 읽지 말고, 아무 파일도 만들거나 고치지 않는다.

## 프로젝트
- Spring Boot 4, Java 21, JPA(Hibernate), MySQL, JWT 인증. 행사용 서비스(사용자 약 80명)
- 집중해서 볼 것: $FOCUS

## 출력 형식 (한국어, Markdown)
1. 지적 사항: 심각한 순서. 각 항목에
   - 심각도: 높음(보안·데이터 오류·장애) / 중간(잘못된 동작 가능) / 낮음(개선)
   - 위치: 파일:줄 또는 문서 절
   - 무엇이 문제인가, 어떤 입력·상황에서 어떻게 잘못되는가(구체적 시나리오)
   - 제안
   - 확신도: 확실 / 가능성 있음 (코드만으로 확정할 수 없으면 "가능성 있음")
2. 설계에 대한 의견: 대안이나 빠진 고려사항 (있을 때만)
3. 확인하지 못한 것: 자료가 부족해 판단하지 못한 부분
지적할 것이 없으면 없다고 쓴다. 스타일·취향 지적은 빼고, 추측을 사실처럼 쓰지 않는다.

## 변경 커밋 ($RANGE)
\`\`\`
$(git log --format='%h %s' "$LOG_RANGE")
\`\`\`

## 변경분 (git diff $RANGE)
\`\`\`diff
EOF
  git diff --no-color "$RANGE" -- . ':(exclude).local' ':(exclude)**/application-secret*.properties' ':(exclude)**/*.env' ':(exclude)*.env'

  echo '```'
  for f in $FILES; do
    printf '\n## 참고 파일: %s\n```\n' "$f"
    cat "$f"
    echo '```'
  done
} > "$IN"

# 비밀처럼 보이는 문자열이 있으면 보내지 않는다 (JWT, Bearer 토큰, 비밀번호·키 값)
if grep -nE 'eyJ[A-Za-z0-9_-]{10,}\.|Bearer [A-Za-z0-9._-]{20,}|(PASSWORD|SECRET|_KEY)=[^$[:space:]{][^[:space:]]{7,}' "$IN" > "$OUT/secret-hits.txt"; then
  echo "비밀처럼 보이는 문자열이 있어 중단한다. 위치: $OUT/secret-hits.txt (내용 확인 후 RANGE·FILES 조정)"
  exit 1
fi
rm -f "$OUT/secret-hits.txt"
echo "보낼 내용: $IN ($(wc -c < "$IN" | tr -d ' ') bytes), 모델: $MODEL"

{
  echo "model=$MODEL range=$RANGE commit=$(git rev-parse --short HEAD) started=$(date '+%Y-%m-%dT%H:%M:%S%z')"
  echo "focus=$FOCUS"
  echo "files=$FILES"
} > "$OUT/meta.txt"

cd "$WORK"
"$AGY" -p "이 작업 폴더의 review-input.md를 읽고 그 지시대로 검토 결과만 출력하라. 다른 파일·폴더는 읽지 말고, 아무것도 수정하지 마라." \
  --model "$MODEL" --mode plan --sandbox --print-timeout "${TIMEOUT:-15m}" > "$OUT/review.md" 2> "$OUT/agy.err" || {
  echo "agy 실패 (로그: $OUT/agy.err)"; exit 1; }
echo "finished=$(date '+%Y-%m-%dT%H:%M:%S%z')" >> "$OUT/meta.txt"
echo "응답: $OUT/review.md"
cat "$OUT/review.md"
