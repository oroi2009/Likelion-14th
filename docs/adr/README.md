# 아키텍처 결정 기록 (ADR)

코드만으로 알기 어려운 선택 이유와 대안, 감수한 비용을 기록합니다. PR에는 변경 내용·검증 결과와 관련 ADR 링크만 요약합니다.
성능 측정 자체는 [부하·성능 실험 기록](../loadtest/README.md)에 두고, 결정의 근거로 쓸 때 링크합니다.

## 결정 목록

| 번호 | 결정 | 상태 |
| --- | --- | --- |
| [0001](0001-single-event-configuration.md) | 단일 행사 안내를 설정으로 관리 | 대체됨 → 0006 |
| [0002](0002-attendance-submission-consistency.md) | 참석 응답 중복을 DB UNIQUE로 방지 | 채택 |
| [0003](0003-attendance-profile-separation.md) | 참석 응답의 이름·기수를 프로필과 분리 | 채택 |
| [0004](0004-domain-error-codes.md) | 오류 코드를 도메인별로 분리 | 채택 |
| [0005](0005-attendance-status-query.md) | 참석 응답 미제출을 정상 조회 상태로 반환 | 채택 |
| [0006](0006-event-information-in-frontend.md) | 고정 행사 안내를 프론트에서 관리 | 채택 |
| [0007](0007-award-vote-by-name.md) | 고정 후보 이름을 받아 후보 ID로 투표 저장 | 채택 |
| [0008](0008-login-code-without-session.md) | 일회용 로그인 코드를 세션 대신 서버 메모리에 보관 | 채택 |
| [0009](0009-monitoring-over-ssh.md) | 운영 지표를 SSH 터널로 연결한 로컬 모니터링 도구에서 수집 | 채택 |
| [0010](0010-keep-default-autocommit.md) | DB 커넥션 auto-commit 기본값 유지 (트랜잭션 제어 왕복 최적화 미적용) | 채택 |
| [0011](0011-cache-jwt-user-existence-check.md) | 인증 필터의 사용자 존재 확인을 60초 동안 앱 메모리에 기억 (요청당 커넥션 빌림 2→1) | 대체됨 → 0012 |
| [0012](0012-cache-auth-principal-in-redis.md) | 인증 정보(사용자 존재·회원 역할)를 Redis에 60초 동안 기억 (운영 Redis 미도입 동안 기본 `local`) | 채택 |
| [0013](0013-cache-project-read-in-redis.md) | 프로젝트 목록·상세 데이터를 Redis에 cache-aside로 캐시 (운영 Redis 미도입 동안 기본 `false`) | 채택 |

## 작성 규칙

- 의미 있는 결정 하나당 문서 하나를 작성합니다. 단순 구현 설명은 PR에 남깁니다.
- [템플릿](template.md)을 복사해 `0008-결정-이름.md`처럼 순서대로 추가합니다.
- 당시의 요구사항과 검토한 대안을 기록합니다. 측정하지 않은 성능 효과를 사실처럼 쓰지 않습니다.
- 날짜는 결정 기록일입니다. 상태는 `제안`, `채택`, `대체됨` 중 하나로 표시합니다.
- 결정을 바꾸면 새 ADR을 작성하고 기존 문서에 대체한 ADR 링크를 남깁니다.
- PR의 “왜 이렇게 구현했나요?”에 결정 요약 한 문장과 ADR 링크를 추가합니다. ADR이 필요 없는 작은 변경에는 링크를 생략합니다.
