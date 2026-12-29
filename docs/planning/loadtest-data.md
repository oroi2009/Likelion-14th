# Java 기반 테스트 초기 데이터

실행 도구: `src/loadtest/java/org/hansung/likelion14th/loadtest/LoadTestDataTool.java`.
일반 애플리케이션 시작이나 배포 JAR에는 포함되지 않는 별도 Gradle source set이다.
Python 없이 Java 21·Gradle·Docker로 준비/검증한다. JDBC PreparedStatement로 가상 데이터를 한 트랜잭션에 저장하고, 기존 `JwtTokenProvider`로 테스트 JWT를 만든다.

## 연결 경계

| 용도 | 대상 | 수행 작업 |
| --- | --- | --- |
| 원본 조회 | `application-secret.properties`의 DB | `export`에서 SELECT/SHOW만 수행, 세션과 트랜잭션 읽기 전용, 마지막 rollback |
| 테스트 저장 | `127.0.0.1:13306/likelion_loadtest` | 지정 Docker 컨테이너에만 스키마 생성·가상 데이터 삽입 |
| 테스트 API | `http://127.0.0.1:18080` | 독립 JWT로 조회 검증 |

원본 회원 이름·카카오 ID·메시지 본문·투표 내용은 내보내지 않는다. 프로젝트/이미지 카탈로그, 테이블 구조, 테이블별 건수 및 역할별 건수만 조회한다.
`init`, `seed`, `verify`, `run`은 원본 접속 파일을 읽지 않는다. 테스트 Docker 컨테이너 이름·label·Compose 프로젝트·포트·DB 이름을 검사한다.
테스트 앱은 명시한 로컬 설정 파일 하나만 읽으며 `application-secret` import와 환경변수로 전달된 운영 Spring/DB 설정을 사용하지 않는다.

## 이번에 확인한 원본 상태

2026-12-04에 읽은 설정의 주소는 localhost였다. 배포 서버 DB와 동일한 대상인지는 확인하지 않았다.

- 사용자 1명, 프로필 1명(OB)
- 프로젝트 6개, 이미지 34개
- 시상 부문·후보, 투표·참석 응답·메시지 0건
- 현재 코드에는 없는 `event_id`와 옛 외래키가 일부 테이블에 남아 있었다.
- 원본 메시지 테이블에는 익명만 허용하는 옛 CHECK 제약이 남아 있었다.

따라서 원본 스키마 전체를 복원하지 않고 현재 엔티티로 테스트 스키마를 생성했다. 원본의 오래된 컬럼/제약은 수정하지 않았다.
프로젝트 설명은 원본이 `TEXT`인데 새 JPA 스키마는 `TINYTEXT`로 생성되어 긴 설명 삽입이 실패했다. `Project.description`에 `columnDefinition = "TEXT"`를 명시해 새 스키마의 타입을 맞췄다.

## 준비 데이터

| 데이터 | 건수 | 정책 |
| --- | ---: | --- |
| users / members | 각 80 | 실제 카카오 계정과 연결되지 않는 가상 식별자 |
| 14기 회원 | 34 | 대표 1·부대표 1·파트장 1·운영진 1·일반 30, 멋사인 투표/롤링페이퍼 가능 |
| OB 회원 | 46 | 총 80명을 맞춘 테스트 가정, 프로젝트 투표/참석 응답용 |
| projects / project_images | 6 / 34 | 읽어온 카탈로그를 보존. 이미지 파일 다운로드는 하지 않음 |
| award_categories / award_candidates | 7 / 34 | 가상 부문/후보. 실제 시상 명단을 복제하지 않음 |
| rolling_messages | 800 | 회원 1에게 400건, 나머지 33명에게 400건 분산 |
| 메시지 공개 범위 | 익명 400 / 기명 400 | 자기 자신에게 보내는 메시지 없음, requestId 800개 고유 |
| ballots / ballot_answers / project_votes / ob_responses | 모두 0 | 새 제출 시험을 위한 빈 상태 |

멋사인 정상 집중 제출은 **34계정 → ballot 34건·답변 238건**으로 검증할 예정이다. 이번 작업에서 투표를 제출하지 않았다.
50 VU 혼합 이용과 34명 투표 집중 제출은 별도 시나리오다. 실제 OB 인원은 아직 미정이다.

## 처음 준비하는 순서

프로젝트 루트에서 실행한다. Docker Desktop과 Java 21이 필요하다.

```bash
# 원본 DB 조회만 수행. 이 파일이 이미 있으면 다시 조회할 필요 없음.
sh gradlew loadtestData --args=export

# 테스트 전용 비밀번호/키/설정/계정별 JWT 생성. DB 쓰기 없음.
sh gradlew loadtestData --args=prepare

# 별도 MySQL 9.5.0, 전용 볼륨, 로컬 포트 13306
docker compose -f compose.loadtest.yml up -d --wait

# 빈 DB에 현재 JPA 스키마 생성 → 가상 데이터 삽입 → 조회 검증
sh gradlew loadtestData --args=init
```

`init`은 테이블이 이미 있으면 중단한다. 삭제/초기화 SQL을 실행하지 않는다.

쓰기 실험 전후에는 다음을 쓴다. 둘 다 전용 컨테이너(라벨·포트·DB 이름)를 확인한 뒤에만 연결한다.

```bash
# 투표·참석·프로젝트 투표와 시드 이후 메시지(id > 800)만 삭제. 회원·카탈로그·시드 메시지는 유지
sh gradlew loadtestData --args=reset-writes
# 투표 정합성: 건수, 투표지당 답변 7개, 고아 답변, OB 투표, 열린 트랜잭션
sh gradlew loadtestData --args=check-writes
# 롤백 검증용 장애 주입: memberId 5의 배수 회원의 7번째 답변 저장을 테스트 DB 트리거로 실패시킨다. 끝나면 반드시 off
sh gradlew loadtestData --args=fault-on
sh gradlew loadtestData --args=fault-off
```
스키마 생성은 끝났지만 삽입이 실패해 **모든 테이블이 빈 상태**라면 `--args=seed`로 재시도한다.
`seed`도 대상 테이블 중 하나라도 데이터가 있으면 중단한다. 기존 데이터를 덮어쓰거나 추가로 쌓지 않는다.
쓰기 테스트 후 초기화는 별도 후속 작업이다. 원본 DB를 향하는 범용 reset 명령은 제공하지 않는다.

## 이미 준비된 환경 사용

```bash
# JWT 유효 기간은 24시간. prepare는 DB 데이터에 손대지 않고 갱신한다.
sh gradlew loadtestData --args=prepare

# DB 건수·제약 관련 조건과 실제 인증된 GET API 확인 후 앱 종료
sh gradlew loadtestData --args=verify

# 수동 API 시험용 앱 실행. Ctrl-C로 앱 종료, DB 데이터는 유지
sh gradlew loadtestData --args=run

# DB만 일시 중지. 데이터 볼륨 유지
docker compose -f compose.loadtest.yml stop
```

`verify`는 초기 데이터의 정확한 건수를 검사하므로 쓰기 실험 후에는 실패할 수 있다. 운영 성능이나 동시성 검증을 대체하지 않는다.

## 로컬 파일

`.local/`은 기존 `.gitignore`와 `.dockerignore`로 제외되어 있다. 파일은 소유자만 읽고 쓸 수 있게 저장한다.

- `.local/loadtest/source.json`: 원본 스키마·카탈로그·집계 스냅샷
- `.local/loadtest/credentials.json`, `mysql.env`: 테스트 전용 접속값, 운영 접속값 아님
- `.local/loadtest/redis.env`: 테스트 Redis 비밀번호(`prepare`가 없을 때만 생성). Redis 사용법은 [Redis 학습 기록](../learning/redis-cache.md) 12절
  - 테스트 앱은 `127.0.0.1:16379`, 키 접두사 `likelion14:loadtest`로만 연결한다(`prepare`가 설정, `run`이 시작 전에 확인). 인증 캐시 방식은 `run --app.cache.auth.mode=db|local|redis`, 프로젝트 조회 캐시는 `run --app.cache.project.enabled=true|false`(TTL은 `--app.cache.project.ttl=`)로 고른다. Redis를 쓰는 설정이면 테스트 Redis 컨테이너인지 먼저 확인한다
- `.local/loadtest/application.properties`: 테스트 전용 앱 설정, 기본 DDL 모드는 validate
- `.local/loadtest/accounts.json`: userId/memberId/role/token. ID 1~34는 14기, 35~80은 OB
- `.local/loadtest/award-request.json`: 가상 후보를 사용한 7개 답변 예시
- `.local/loadtest/verification.json`: 건수와 API 확인 결과
- `.local/loadtest/app.log`: 테스트 앱 실행 로그

JWT issuer와 서명 키는 운영과 다르다. 실제 카카오 로그인을 거치지 않으며 테스트 계정으로 카카오 로그인은 할 수 없다.
이미지 base URL은 `example.invalid`로 설정했다. 이미지 메타데이터 조회만 검증하고 외부 이미지 트래픽은 발생시키지 않는다.
테스트 투표 마감은 2099년으로 설정하여 날짜 때문에 제출 실험이 막히지 않게 했다. 운영 투표 기간은 바꾸지 않는다.

## 다음 작업

검증 기록 (2026-12-04): Java 초기 데이터 저장, MySQL 스키마 validate, 인증된 GET 5개와 기대 조회 건수 확인을 통과했다. 프로젝트/도메인 관련 기존 테스트 78개도 통과했다. 원본을 다시 읽었을 때 테이블별 건수는 최초 조회와 같았다. 부하·동시 제출·장애 시험은 아직 실행하지 않았다.

- 테스트 앱용 Prometheus job과 대시보드 필터 연결
- 1~5 VU 사전 실행 후 34계정 투표 집중 제출과 DB 34/238건 확인
- requestId 재시도/충돌, 동일 계정 동시 투표와 실제 MySQL 정합성 검증
- 데이터 복원 절차를 갖춘 반복 부하 테스트
