# 꼬리 지연 분석 보고서

- 실행 폴더: `20261212-171643`
- 서버 측 API 요청: 17832건 (접근 로그, Tomcat 처리 시간). 워밍업 18건 제외
- JFR: 없음 (NO_JFR 실행)

## 서버 측 처리 시간 (접근 로그, 정확한 백분위)

| API | 건수 | p50 | p95 | p99 | max |
| --- | ---: | ---: | ---: | ---: | ---: |
| (전체) | 17832 | 5.7 | 12.2 | 66.5 | 284.8 |
| GET /api/members/me | 2972 | 5.2 | 11.1 | 70.1 | 158.2 |
| GET /api/projects | 2972 | 6.0 | 14.2 | 50.8 | 263.7 |
| GET /api/projects/{id} | 2972 | 5.9 | 12.4 | 66.5 | 284.8 |
| GET /api/rolling-papers/messages/me | 2972 | 5.1 | 9.9 | 56.2 | 136.9 |
| GET /api/rolling-papers/recipients | 2972 | 6.4 | 13.0 | 79.1 | 180.3 |
| GET /api/rolling-papers/recipients?keyword | 2972 | 6.0 | 11.8 | 77.8 | 118.6 |

5xx: 0건. 단위 ms. 백분위는 가장 가까운 순위 방식.

