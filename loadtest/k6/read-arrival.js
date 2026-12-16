// 열린 모델(도착률 기반) 조회 한계 시험. 대상은 로컬 테스트 앱(18080)뿐이다.
// read-smoke.js(VU 기반, 닫힌 모델)와 달리, 응답이 늦어도 정해진 초당 요청 수를 계속 보낸다.
// 서버가 따라오지 못하면 지연이 쌓이고, k6가 VU를 다 써 버리면 보내지 못한 요청이 dropped_iterations로 남는다.
//
//   k6 run loadtest/k6/read-arrival.js
//   RATES=100,200,400 HOLD=50s k6 run loadtest/k6/read-arrival.js
import http from 'k6/http';
import { check } from 'k6';

const BASE_URL = 'http://127.0.0.1:18080/api';
const accounts = JSON.parse(open('../../.local/loadtest/accounts.json'));
const gen14 = accounts.slice(0, 34);
const ob = accounts.slice(34);

const RATES = (__ENV.RATES || '100,200,400,800,1200,1600').split(',').map(Number);
const RAMP = __ENV.RAMP || '10s';
const HOLD = __ENV.HOLD || '50s';

// 단계: 워밍업 50/s 30초 → 각 목표까지 RAMP 동안 올리고 HOLD 동안 유지
const stages = [{ target: 50, duration: '30s' }];
for (const r of RATES) stages.push({ target: r, duration: RAMP }, { target: r, duration: HOLD });

export const options = {
  scenarios: {
    open: {
      executor: 'ramping-arrival-rate',
      startRate: 10,
      timeUnit: '1s',      // target = 초당 시작할 반복 수 = 초당 요청 수 (반복 1번에 요청 1개)
      preAllocatedVUs: 100,
      maxVUs: 1500,        // 응답이 늦으면 동시에 기다리는 VU가 늘어난다. 이 한도를 넘으면 dropped
      stages,
    },
  },
  summaryTrendStats: ['min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    // 맥 보호용 중단 조건: 실패율이 10%를 넘으면 즉시 멈춘다
    http_req_failed: [{ threshold: 'rate<0.10', abortOnFail: true, delayAbortEval: '10s' }],
  },
};

export function setup() {
  const res = http.get(`${BASE_URL}/projects`, { headers: { Authorization: `Bearer ${ob[0].token}` } });
  return { projectIds: res.json('data').map((p) => p.projectId) };
}

// 반복 한 번 = 조회 API 하나. 실험 01~07과 같은 6종을 같은 비율로 섞는다.
export default function (data) {
  const n = Math.floor(Math.random() * 6);
  const m = gen14[Math.floor(Math.random() * gen14.length)];
  const o = ob[Math.floor(Math.random() * ob.length)];
  const req = [
    ['/members/me', m, 'GET /members/me'],
    ['/rolling-papers/recipients', m, 'GET /rolling-papers/recipients'],
    ['/rolling-papers/recipients?keyword=%ED%85%8C%EC%8A%A4%ED%8A%B8', m, 'GET /rolling-papers/recipients?keyword'],
    ['/rolling-papers/messages/me', m, 'GET /rolling-papers/messages/me'],
    ['/projects', o, 'GET /projects'],
    [`/projects/${data.projectIds[Math.floor(Math.random() * data.projectIds.length)]}`, o, 'GET /projects/{id}'],
  ][n];
  const res = http.get(`${BASE_URL}${req[0]}`, {
    headers: { Authorization: `Bearer ${req[1].token}` },
    tags: { name: req[2] },
    timeout: '10s',
  });
  check(res, { '200': (r) => r.status === 200 });
}
