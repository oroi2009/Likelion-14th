# 꼬리 지연 분석 보고서

- 실행 폴더: `20261212-171324`
- 서버 측 API 요청: 8874건 (접근 로그, Tomcat 처리 시간). 워밍업 18건 제외
- JFR: 없음 (NO_JFR 실행)

## 서버 측 처리 시간 (접근 로그, 정확한 백분위)

| API | 건수 | p50 | p95 | p99 | max |
| --- | ---: | ---: | ---: | ---: | ---: |
| (전체) | 8874 | 8.6 | 19.4 | 110.4 | 538.6 |
| GET /api/members/me | 1479 | 8.1 | 24.0 | 360.2 | 538.6 |
| GET /api/projects | 1479 | 9.5 | 19.6 | 33.8 | 234.7 |
| GET /api/projects/{id} | 1479 | 8.9 | 17.7 | 40.2 | 229.3 |
| GET /api/rolling-papers/messages/me | 1479 | 7.0 | 14.7 | 49.0 | 254.0 |
| GET /api/rolling-papers/recipients | 1479 | 9.8 | 22.9 | 230.5 | 412.2 |
| GET /api/rolling-papers/recipients?keyword | 1479 | 8.9 | 20.5 | 121.4 | 318.6 |

5xx: 0건. 단위 ms. 백분위는 가장 가까운 순위 방식.

