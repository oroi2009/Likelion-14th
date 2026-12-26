// 받은 메시지 조회(GET /rolling-papers/messages/me) 데이터 증가 실험 (이슈 #25). DB에 쓰지 않는다.
//
// 데이터 조건은 먼저 LoadTestDataTool scale-seed로 맞춘다. 이 스크립트는 조회만 한다.
//   TARGET=heavy : 모든 VU가 회원 1(메시지가 몰린 사람)로 조회
//   TARGET=light : VU마다 회원 2~34 중 한 명으로 조회
//
// 실행 (프로젝트 루트, 테스트 앱이 18080에서 실행 중):
//   k6 run -e TARGET=heavy -e VUS=5 -e DURATION=3m loadtest/k6/inbox-scale.js
//   SCRIPT=loadtest/k6/inbox-scale.js NO_JFR=1 sh loadtest/k6/run-traced.sh   # 접근 로그 구간도 함께 저장
//
// 대상은 로컬 테스트 앱만 허용한다. 운영 주소로 바꾸지 않는다.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend } from 'k6/metrics';

const BASE_URL = 'http://127.0.0.1:18080/api';
const TARGET = __ENV.TARGET || 'heavy';
if (!['heavy', 'light'].includes(TARGET)) throw new Error('TARGET must be heavy or light');

const accounts = JSON.parse(open('../../.local/loadtest/accounts.json'));
// accounts.json 순서: 0 = 회원 1, 1~33 = 회원 2~34 (14기)
const pool = TARGET === 'heavy' ? [accounts[0]] : accounts.slice(1, 34);

// 응답 본문 크기(바이트)와 받은 메시지 수. 데이터가 늘 때 무엇이 함께 늘어나는지 본다.
const bodyBytes = new Trend('inbox_body_bytes');
const messageCount = new Trend('inbox_message_count');

const NAME = `GET /rolling-papers/messages/me (${TARGET})`;

export const options = {
  vus: Number(__ENV.VUS || 5),
  duration: __ENV.DURATION || '3m',
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  thresholds: {
    // 성공 여부만 기준으로 건다. 응답 시간 threshold는 지표를 따로 보이게 하려는 용도다(합격선 아님).
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
    [`http_req_duration{type:read,name:${NAME}}`]: ['p(95)<300'],
    [`http_req_waiting{type:read,name:${NAME}}`]: ['p(95)<300'],
    [`http_req_receiving{type:read,name:${NAME}}`]: ['p(95)<300'],
  },
};

function inbox(token, type) {
  return http.get(`${BASE_URL}/rolling-papers/messages/me`, {
    headers: { Authorization: `Bearer ${token}` },
    tags: { name: type === 'read' ? NAME : 'warmup', type },
    responseType: 'binary', // 바이트 단위로 크기를 재기 위해
  });
}

// 워밍업: 측정에 섞이지 않도록 type:warmup 태그를 단다.
export function setup() {
  for (let i = 0; i < 10; i++) for (const a of pool.slice(0, 3)) inbox(a.token, 'warmup');
}

export default function () {
  const account = pool[(__VU - 1) % pool.length];
  const res = inbox(account.token, 'read');
  const ok = check(res, { 'messages/me 200': (r) => r.status === 200 });
  if (ok) {
    bodyBytes.add(res.body.byteLength);
    // 건수는 VU마다 첫 조회에서만 본다. 수 MB JSON을 매번 파싱하면 k6 쪽 CPU가 측정을 흔든다.
    if (__ITER === 0) {
      const head = String.fromCharCode.apply(null, new Uint8Array(res.body.slice(0, 300)));
      const m = head.match(/"count"\s*:\s*(\d+)/);
      messageCount.add(m ? Number(m[1]) : -1);
    }
  }
  sleep(1); // 실험 01과 비슷한 간격. 데이터 크기 효과만 보도록 부하는 낮게 고정한다.
}
