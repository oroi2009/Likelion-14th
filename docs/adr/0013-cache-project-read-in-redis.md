# ADR-0013: 프로젝트 목록·상세 데이터를 Redis에 cache-aside로 캐시

- 상태: 채택
- 기록일: 2026-12-28 (2026-12-29 구현 및 [실험 13](../loadtest/13-redis-cache-comparison.md) 측정 결과를 반영해 채택)
- 관련: 이슈 #27, [ADR-0012](0012-cache-auth-principal-in-redis.md), [실험 12](../loadtest/12-project-read-baseline.md), [실험 13](../loadtest/13-redis-cache-comparison.md), [프로젝트 조회 계획 메모](../planning/project-data-and-cache.md)

## 배경

- 프로젝트 목록(`GET /projects`)과 상세(`GET /projects/{id}`)는 모든 OB에게 같은 내용을 보여 준다. 사용자마다 다른 것은 권한 확인(`requireOb`)뿐이다
- 데이터는 프로젝트 6개, 이미지 34장이다. 수정 API가 없다. 바뀌는 경로는 seed 재실행과 운영자의 DB 직접 수정뿐이다
- 요청당 프로젝트 쪽 SELECT는 목록 1개(프로젝트 + 대표 이미지 조인), 상세 2개(프로젝트, 이미지 목록)다(실험 12)
- `ProjectService`는 클래스 전체가 `@Transactional(readOnly = true)`라서, 메서드에 들어가는 순간 커넥션을 빌린다(ADR-0012 배경)
- 이미지 URL은 응답 때마다 `ProjectImageUrlResolver`가 설정값(`baseUrl`)과 DB의 `objectKey`를 합쳐 만든다
- 솔직한 전제: 이 규모에서 캐시는 필수가 아니다. #27의 목적은 Redis 캐시의 동작(TTL, 무효화, 장애 전환)을 직접 다루고 효과를 재는 것이다

## 검토한 대안

| 대안 | 장점 | 한계 |
| --- | --- | --- |
| A. 캐시 없음 | 단순하다. 항상 최신이다 | 학습 목표를 이루지 못한다. 요청마다 SELECT 1~2개 |
| B. 앱 메모리 캐시 | 가장 빠르다. 인프라가 없다 | 서버마다 따로 있다. 즉시 지우려면 재시작해야 한다 |
| **C. Redis cache-aside** (읽을 때 없으면 DB 조회 후 저장) | 공유된다. `DEL`로 즉시 무효화된다. 배포 후에도 유지된다 | Redis 의존과 장애 처리, 직렬화가 필요하다 |
| D. 응답 HTTP 캐시 (`Cache-Control`) | 서버까지 오지 않는다 | 권한 확인을 건너뛸 수 있어 위험하다. 무효화를 통제할 수 없다 |

## 결정과 이유

**C를 채택한다.** 공용 데이터이고 거의 바뀌지 않아서 공유 캐시가 잘 맞는다. 즉시 무효화도 된다. 운영 서버에 아직 Redis가 없으므로 기본값은 `PROJECT_CACHE_ENABLED=false`로 두고, 운영에 Redis를 띄운 뒤 환경변수로 켠다.

### 세부 결정 (구현 전 확정 필요)

| 항목 | 제안 | 이유 |
| --- | --- | --- |
| 순서 | **권한 확인 먼저, 그다음 캐시 조회** | 캐시가 있어도 OB가 아니면 403이어야 한다 |
| 트랜잭션 경계 | 캐시 조회는 **트랜잭션 밖**에서 한다. 미적중일 때만 DB를 읽는 별도 빈(읽기 전용 트랜잭션)을 부른다. 서비스 클래스 전체에 걸린 `@Transactional`은 이 경로에서 뺀다 | 트랜잭션 안에서 캐시를 보면 적중해도 커넥션을 빌린다. Redis를 기다리는 동안 커넥션을 쥐고 있게 되어 Redis가 느릴 때 풀이 먼저 고갈된다. 같은 클래스 안 메서드 호출은 트랜잭션 프록시를 거치지 않으므로 별도 빈으로 나눈다 |
| 캐시할 값 | DB에서 읽은 데이터(`objectKey` 포함). **완성된 이미지 URL은 캐시하지 않고** 응답 때 만든다 | `baseUrl` 설정이 바뀌어도 옛 URL이 남지 않는다. URL 조립은 문자열 연산이라 싸다 |
| 키 | `likelion14:{환경}:project:v1:list`, `likelion14:{환경}:project:v1:detail:{id}` | 환경을 섞지 않는다. 값 형식이 바뀌면 `v2`로 올린다 |
| 직렬화 | JSON (Jackson). 캐시 전용 record를 둔다 | 사람이 `redis-cli`로 읽을 수 있다. 엔티티를 직접 넣지 않는다(지연 로딩 프록시 문제) |
| TTL | 10분 | 수정 API가 없어 TTL은 직접 수정을 놓쳤을 때의 보험이다. 무효화는 아래 절차가 본체다 |
| 없는 ID | 캐시하지 않는다(매번 DB 조회 후 404) | 6개라 404가 드물다. 없는 ID를 대량으로 보내는 경우는 측정 후 판단한다 |
| 무효화 절차 | seed 재실행·DB 직접 수정 뒤 `DEL` 목록 키와 해당 상세 키. 전부 비우려면 `SCAN`으로 `likelion14:{환경}:project:*`를 찾아 `UNLINK`. 운영 문서: [project-cache.md](../deployment/project-cache.md) | 직접 수정은 캐시가 모른다. 키 버전을 올리는 방식은 재배포가 필요해 운영 절차로는 맞지 않는다(버전은 값 형식이 바뀔 때만 올린다) |
| 동시 만료(stampede) | 대응하지 않는다. 측정으로 확인한다 | 키가 7개뿐이다. TTL을 짧게 줄인 실행으로 만료 순간 몰리는 DB 조회 수를 재서, 문제면 그때 잠금이나 TTL 흩뿌리기를 넣는다 |
| Redis 장애 | [ADR-0012의 장애 처리](0012-cache-auth-principal-in-redis.md#redis-장애-처리)와 같다. 차단기도 공유한다 | 캐시는 성능 장치일 뿐이다. 없어도 기능은 같아야 한다 |
| 끄기 | `app.cache.project.enabled=true\|false`(환경변수 `PROJECT_CACHE_ENABLED`, **기본 `false`**). TTL은 `app.cache.project.ttl`(`PROJECT_CACHE_TTL`, 기본 `10m`). 인증 캐시 설정(`app.cache.auth.mode`)과 따로 둔다 | 장애 시 재시작만으로 되돌린다. 인증과 프로젝트 캐시의 효과를 나눠서 잰다. 운영에 아직 Redis가 없어 기본은 끈다(켜 두면 10초마다 연결 시험 요청 하나가 connect-timeout을 기다린다) |
| 이미지 원본 | 캐시하지 않는다 | 파일 전송은 브라우저 캐시·CDN의 영역이다 |

### 운영 Redis 설정

로컬 테스트 Redis(`compose.loadtest.yml`)와 같은 원칙으로 둔다. 근거는 [Redis 학습 기록](../learning/redis-cache.md).

- 메모리 한도(`maxmemory`)를 정하고 `allkeys-lru`로 둔다. 한도에 닿으면 오래 안 쓴 키를 버린다. `noeviction`이면 쓰기가 실패한다
- 영속성(RDB·AOF)은 끈다. 재시작하면 비지만 원본은 DB에 있다
- 비밀번호를 걸고 외부 포트를 열지 않는다
- 사용 메모리, 버려진 키 수(`evicted_keys`), 적중률을 본다

### 구현 (2026-12-29)

| 클래스 | 하는 일 |
| --- | --- |
| `ProjectService` | 트랜잭션 없음. 권한 확인 → `ProjectCache` → 이미지 URL 조립 |
| `ProjectCache` | cache-aside. 적중이면 Redis 값만, 미적중이면 `ProjectReader`로 읽고 저장. Redis 장애·차단기 열림이면 DB만 읽고 저장하지 않는다 |
| `ProjectReader` | `@Transactional(readOnly = true)`. 미적중일 때만 불린다(목록 SQL 1개, 상세 SQL 2개) |
| `ProjectData` | 캐시에 넣는 record(`Cards`·`Card`·`Detail`·`Image`). 이미지는 `objectKey`만 |

- 지표: `project_cache_total{kind=list|detail, result=cache_hit|miss|db|redis_error|skipped|decode_error}`. 차단기 지표(`cache_redis_*`)는 인증 캐시와 같다
- 읽을 수 없는 값은 DB 값으로 덮어쓴다. 덮어쓸 값이 없으면(없는 ID) 지운다

## 결과와 트레이드오프

- 이점(실측, [실험 13](../loadtest/13-redis-cache-comparison.md))
  - 적중 시 프로젝트 쪽 SELECT·트랜잭션·커넥션 빌림이 **0**이 된다(통합 테스트 Hibernate 통계 및 `performance_schema`로 확인)
  - 평소 부하(5 VU)에서 p50이 19~20ms → **11~12ms**로 약 40% 줄었다
  - 열린 모델에서 `local-off`가 1,300~1,540/s(커넥션 풀 10/10 포화, p50 120~158ms)에서 막힌 반면, 캐시 정상 구간(`r1-local-redis`)은 **3,184/s까지 p50 0.4ms, p95 3ms, MySQL CPU 1~2%, 커넥션 active 0.0**으로 처리했다
  - 10초 TTL 동시 만료 실험(800/s)에서도 목록 키 만료당 DB 조회 약 7.8건, p99 6ms, 커넥션 풀 대기 0으로 별도 잠금·jitter가 불필요함을 확인했다
  - Redis 메모리는 1.0~1.2MB(한도 64MB), `evicted_keys` 0이었다
- 비용
  - DB를 직접 고친 뒤 `DEL`을 잊으면 **최대 10분** 옛 데이터를 보여 준다
  - 캐시 전용 record(`ProjectData`)와 변환 코드, 트랜잭션을 나누기 위한 빈(`ProjectReader`)이 늘어난다
  - 고부하 일시 정지 시 차단기(timeout 100ms, 연속 5회)가 열려 10초간 DB로 전환되는 현상을 확인했다(실험 13 5.2절). 실패는 0건이었지만 운영 전파 시 차단기 임계치 재검토 여지가 있다

## 검증 및 재검토 조건

- 구현 후 확인할 것
  - 테스트
    - OB가 아니면 캐시가 있어도 403
    - 캐시 적중·미적중의 응답이 같음
    - 적중 경로에서 트랜잭션이 열리지 않음(커넥션을 빌리지 않음)
    - `baseUrl`을 바꾸면 적중 응답의 URL도 바뀜
    - 없는 ID는 404이고 보관하지 않음
  - `DEL` 후 다음 요청이 DB에서 다시 채우는지, TTL 만료가 동작하는지 `redis-cli`로 확인
  - Redis 정지와 응답 없음(`docker pause`) 상태에서 조회가 성공하는지, 복구 후 다시 채워지는지
  - 같은 날 교대 측정(ADR-0012의 세 조건): cold(빈 캐시)와 warm(찬 캐시)을 구분하고 적중률, DB 명령, p50·p95·p99, 처리 한계, Redis 메모리를 비교
  - 10분 TTL은 6분짜리 측정 안에 만료되지 않는다. 동시 만료는 TTL을 짧게(예: 10초) 둔 실행을 따로 해서 확인한다
- 재검토 조건
  - 프로젝트 수정 API가 생기면, 수정 시 `DEL`을 코드에 넣고 TTL을 다시 정한다
  - 효과가 작거나 느려지면 그대로 기록하고 운영에서는 끈다
