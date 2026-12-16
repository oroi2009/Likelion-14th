# 꼬리 지연 분석 보고서

- 실행 폴더: `20261212-171005`
- 서버 측 API 요청: 3474건 (접근 로그, Tomcat 처리 시간). 워밍업 18건 제외
- JFR: 없음 (NO_JFR 실행)

## 서버 측 처리 시간 (접근 로그, 정확한 백분위)

| API | 건수 | p50 | p95 | p99 | max |
| --- | ---: | ---: | ---: | ---: | ---: |
| (전체) | 3474 | 13.2 | 29.3 | 81.7 | 367.4 |
| GET /api/members/me | 579 | 13.6 | 29.2 | 81.7 | 154.3 |
| GET /api/projects | 579 | 15.8 | 41.1 | 160.2 | 367.4 |
| GET /api/projects/{id} | 579 | 14.2 | 39.8 | 63.3 | 179.8 |
| GET /api/rolling-papers/messages/me | 579 | 9.8 | 21.3 | 72.2 | 118.8 |
| GET /api/rolling-papers/recipients | 579 | 14.7 | 29.0 | 86.5 | 257.5 |
| GET /api/rolling-papers/recipients?keyword | 579 | 12.8 | 26.1 | 86.0 | 278.9 |

5xx: 0건. 단위 ms. 백분위는 가장 가까운 순위 방식.

