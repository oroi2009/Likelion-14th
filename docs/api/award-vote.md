# 멋사인 최종 투표 제출

`POST /api/awards/votes/me`

Authorization: Bearer {accessToken}, Content-Type: application/json. JSESSIONID 불필요.

## 요청

부문 ID와 후보 이름만 전달한다. 후보 ID·파트·역할·투표자 ID는 전달하지 않는다. 이름 앞뒤 공백만 제거하고 서버의 등록 이름과 정확히 비교한다. 같은 후보를 여러 부문에 선택할 수 있고 본인 선택도 허용한다.

| categoryId | 부문 |
| --- | --- |
| 1 | 친절이 기본값이상 |
| 2 | 폼 미쳤상 |
| 3 | 웃음이 끊이질 않상 |
| 4 | 열정이 넘쳤상 |
| 5 | 멋사 없인 못 살겠상 |
| 6 | 에러가 날 피해갔상 |
| 7 | 너 없었음 큰일 날 뻔했상 |

아래는 요청 구조 예시다. 이름은 실제 등록된 후보명으로 바꿔야 한다.

```json
{"answers":[
  {"categoryId":1,"name":"등록된 후보명"},
  {"categoryId":2,"name":"등록된 후보명"},
  {"categoryId":3,"name":"등록된 후보명"},
  {"categoryId":4,"name":"등록된 후보명"},
  {"categoryId":5,"name":"등록된 후보명"},
  {"categoryId":6,"name":"등록된 후보명"},
  {"categoryId":7,"name":"등록된 후보명"}
]}
```

성공은 201 / GLOBAL_201. 공통 응답 data는 `{ "ballotId": 1, "submitted": true, "submittedAt": "2026-12-18T18:00:00" }` 형태다. ID·시각은 예시다.

## 검증·오류

- MEMBER·STAFF·LEAD·VICE_REP·REP만 허용. OB·프로필 미생성: 403 GLOBAL_403.
- 미인증·만료·잘못된 JWT: 기존 GLOBAL_401_*.
- 답변 7개, 각 categoryId 양수·name 필수/최대 50자: 400 GLOBAL_400_2.
- 중복·잘못된 부문: 400 AWARD_400_1.
- 등록되지 않은 이름: 400 AWARD_400_2.
- 투표 시작 전 또는 마감 이후: 403 AWARD_403_1.
- 재제출·동시 중복: 409 AWARD_409_1. 이미 제출한 회원은 기간 검사보다 중복 검사를 먼저 한다.
- 부문 7개·후보 34명이 준비되지 않음: 503 AWARD_503_1.
- 그 외 서버 오류: 500 GLOBAL_500.

## 운영 준비

1. 로컬 `.local/seed-awards.sql`에 사용자 제공 명단 34명과 확정된 부문 7개를 준비했다. Git에는 포함하지 않는다. 다른 환경에는 같은 명단과 부문 ID를 별도로 전달해야 한다.
2. 기존 후보 테이블의 part가 필수 또는 MySQL ENUM이면 `.local/migrate-award-candidate.sql`을 검토해 적용한다. 이 작업에서 실제 DB에 실행하지는 않았다.
3. 비어 있는 명단 테이블에 seed SQL을 수동 실행한다. 기존 데이터가 있으면 중단하며 덮어쓰지 않는다. 실패 후 재실행할 경우 남아 있는 seed 프로시저를 확인한다.
4. 투표 시작은 한국 시간 `2026-11-22T00:00:00`, 기본 마감은 `2026-12-18T18:00:00`이다. 마감을 변경하려면 `AWARD_VOTING_ENDS_AT`을 설정하고 서버를 재시작한다. 시작 시각은 고정 설정이며 `AWARD_VOTING_STARTS_AT` 환경변수는 사용하지 않는다.
5. 별도 환경변수 없이도 기본 일정이 적용된다. 시작 시각은 포함하고 마감 시각은 제외하므로 12월 18일 18:00:00부터 신규 제출을 거절한다. 마감에 시작 이하의 시각이나 잘못된 형식을 설정하면 기동을 거절한다.

제출 서비스에서 시각을 확인한 순간이 시작 이상·마감 미만이어야 한다. 마감 직전 허용된 요청이 마감 후 커밋되는 것까지 제한하지는 않는다.

후보의 REP·VICE_REP는 후보 분류용이며 회원 프로필 Part에는 추가하지 않았다. 후보 파트는 null도 허용한다. 목록 조회는 제공하지 않는다. 제출 여부 조회는 아래 별도 API로 제공한다.

## 내 투표 제출 여부 조회

`GET /api/awards/votes/me`

Authorization: Bearer {accessToken}. Query·Path Variable·Body·JSESSIONID 없음.

HTTP 200 / GLOBAL_200. 공통 응답 data는 다음과 같다.

```json
{"submitted": false}
```

제출 완료면 true, 미제출이면 false. 미제출은 404가 아니다. 선택 내용·후보·투표지 ID는 반환하지 않는다.

JWT 계정의 memberId로 확인하므로 회원 이름이 같아도 혼동하지 않는다. 14기 역할만 허용하며 OB·프로필 미생성은 403 GLOBAL_403, 미인증·만료·유효하지 않은 JWT는 기존 GLOBAL_401_* 응답이다. 예상하지 못한 오류는 500 GLOBAL_500이다.

투표 시작 전·마감 이후에도 조회할 수 있다. submitted=false이면 입력 화면으로, true이면 제출 완료 화면으로 분기한다. false가 현재 제출 가능한 시간이라는 의미는 아니며, 제출 시 서버의 기간 검증이 별도로 적용된다.
