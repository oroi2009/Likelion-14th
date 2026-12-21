# 멋사 14기 행사 서비스 · Backend

한성대학교 멋쟁이사자처럼 14기 행사 **"멋사의 밤"** 을 위한 웹 서비스의 백엔드입니다.
행사 참석 응답부터 시상 투표, 롤링페이퍼까지 행사에서 필요한 일을 한 곳에서 처리합니다.

## 왜 만들었나요?

행사에는 참석 확인, 시상 투표, 프로젝트 투표, 서로에게 남기는 메시지처럼 참여할 일이 여러 가지 있습니다.
이것들을 **카카오 로그인 한 번으로 한 서비스에서** 하도록 만들었습니다.

- 참여한 사람이 누구인지 계정으로 확인하고, 투표와 응답은 **계정당 한 번만** 저장되도록 서버와 DB에서 보장합니다.
- 결과가 한 DB에 모여 있어 집계를 따로 할 필요가 없습니다.
- 한 해 동안 함께한 사람들에게 롤링페이퍼로 마음을 전할 수 있습니다.

## 어떤 서비스를 제공하나요?

| 기능 | 설명 |
| --- | --- |
| **카카오 로그인 · 프로필** | 카카오 계정으로 로그인하고 이름·파트·역할(14기, 운영진, OB)을 등록합니다 |
| **OB 참석 응답** | 선배(OB)가 행사 참석 여부를 한 번 응답하고 다시 확인할 수 있습니다 |
| **멋사인 어워즈 투표** | "친절이 기본값이상", "멋사 없인 못 살겠상" 등 7개 부문에서 수상자를 뽑습니다 |
| **프로젝트 투표** | 14기가 만든 프로젝트를 이미지·소개와 함께 보고 가장 좋았던 프로젝트에 투표합니다 |
| **롤링페이퍼** | 받는 사람을 검색해 메시지를 남기고, 내가 받은 메시지를 모아 봅니다 |

<details>
<summary>API 목록</summary>

| 도메인 | 엔드포인트 |
| --- | --- |
| 인증 | `POST /auth/exchange` 일회용 로그인 코드를 JWT로 교환 |
| 회원 | `POST /members/me` 프로필 등록, `GET /members/me` 내 프로필 |
| 참석 | `POST /attendance/me` 참석 응답, `GET /attendance/me` 내 응답 |
| 어워즈 | `POST /awards/votes/me` 투표 제출, `GET /awards/votes/me` 투표 여부 |
| 프로젝트 | `GET /projects`, `GET /projects/{projectId}`, `POST /projects/votes/me`, `GET /projects/votes/me` |
| 롤링페이퍼 | `GET /rolling-papers/recipients` 받는 사람 검색, `POST /rolling-papers/messages` 보내기, `GET /rolling-papers/messages/me` 받은 메시지 |

</details>

## 아키텍처

![멋사 14기 행사 서비스 아키텍처](docs/architecture/architecture.png)

| 구분 | 사용 기술 |
| --- | --- |
| Backend | Java 21, Spring Boot 4, Spring Security, JWT, Spring Data JPA |
| Database | Amazon RDS (MySQL) |
| Infra | AWS EC2, Docker, Nginx, Amazon S3 (프로젝트 이미지) |
| Frontend | Vercel 배포 (별도 저장소) |
| CI/CD | GitHub Actions → Docker Hub → EC2 (SSH로 pull · 재시작) |
| Monitoring | Spring Actuator, Prometheus, Grafana |
| Load Test | k6, 운영과 분리된 로컬 MySQL 컨테이너 |

구조도 원본(Figma에서 편집 가능한 SVG): [docs/architecture/architecture.svg](docs/architecture/architecture.svg)

## 주요 고민

### 동시에 몰려도 투표는 한 번만

행사 중 같은 시간에 투표가 몰립니다. "이미 투표했는지 먼저 조회"만으로는 동시 요청 두 개가 함께 통과할 수 있습니다.
최종 보장은 **DB UNIQUE 제약**에 맡기고, 충돌은 409로 돌려줍니다.

- 34명 동시 투표를 10회 반복 → 매번 투표지 34장·답변 238개 정확히 저장, 중복 0
- 롤링페이퍼는 `requestId`로 멱등 처리 → 같은 요청 30건이 동시에 와도 1건만 저장

### 측정하고 나서 고치기

운영 DB와 서버에는 부하를 주지 않고, 분리된 로컬 환경에서 k6로 실험 9개를 진행했습니다.

- 처리 한계를 찾는 시험에서 첫 병목은 **DB 커넥션 풀**이었습니다
- 인증 필터의 사용자 존재 확인을 60초 동안 메모리에 기억해 요청당 커넥션 빌림을 2회에서 1회로 줄였습니다
- 로컬 처리 한계 약 1,200/s → 1,640~1,970/s (1.4~1.8배)
- 반대로 효과는 작고 위험이 큰 최적화(auto-commit 끄기)는 측정 후 적용하지 않았습니다

자세한 내용: [부하 테스트 결과 요약](docs/loadtest/issue-23-summary.md)

### 결정은 이유와 함께 기록

코드만 봐서는 알 수 없는 선택의 이유, 검토한 대안, 감수한 비용을 ADR로 남겼습니다.
→ [ADR 목록](docs/adr/README.md)

## 문서

| 문서 | 내용 |
| --- | --- |
| [docs/adr](docs/adr/README.md) | 아키텍처 결정 기록 (0001~0011) |
| [docs/loadtest](docs/loadtest/README.md) | 부하·성능 실험 기록 (01~09) |
| [docs/api](docs/api/) | API 계약 |
| [docs/deployment](docs/deployment/) | 배포·운영 데이터 준비 |

## 실행

```bash
# 테스트
./gradlew test

# 로컬 실행 (DB·JWT·카카오 설정이 필요합니다)
./gradlew bootRun
```

설정값은 `src/main/resources/application-secret.properties`(Git 제외)나 환경변수로 넣습니다.
