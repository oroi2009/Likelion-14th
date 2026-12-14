# 꼬리 지연 분석 보고서

- 실행 폴더: `20261212-170647`
- 서버 측 API 요청: 1740건 (접근 로그, Tomcat 처리 시간). 워밍업 18건 제외
- JFR: 없음 (NO_JFR 실행)

## 서버 측 처리 시간 (접근 로그, 정확한 백분위)

| API | 건수 | p50 | p95 | p99 | max |
| --- | ---: | ---: | ---: | ---: | ---: |
| (전체) | 1740 | 16.1 | 30.4 | 39.9 | 154.8 |
| GET /api/members/me | 290 | 16.8 | 31.1 | 41.7 | 93.2 |
| GET /api/projects | 290 | 18.8 | 34.7 | 41.2 | 99.5 |
| GET /api/projects/{id} | 290 | 16.5 | 28.9 | 36.3 | 61.2 |
| GET /api/rolling-papers/messages/me | 290 | 11.5 | 20.9 | 38.9 | 57.3 |
| GET /api/rolling-papers/recipients | 290 | 19.1 | 35.4 | 55.4 | 60.5 |
| GET /api/rolling-papers/recipients?keyword | 290 | 15.7 | 26.4 | 42.1 | 154.8 |

5xx: 0건. 단위 ms. 백분위는 가장 가까운 순위 방식.

