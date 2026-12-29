// 프로젝트 조회(목록·상세)만 보내는 기준 시나리오. Redis 캐시 전후 비교용 (이슈 #27).
// 대상은 로컬 테스트 앱(18080)뿐이다. DB에 쓰지 않는다.
//
// MODE=closed (기본): 고정 VU, 반복마다 1초 쉼. 평소 지연(p50·p95·p99)을 본다.
//   MODE=closed VUS=5 DURATION=3m k6 run loadtest/k6/project-read.js
// MODE=open: 도착률 고정(열린 모델). 처리 한계를 본다. 반복 1번 = 요청 1개.
//   MODE=open RATES=400,800,1200,1600,2000,2400 k6 run loadtest/k6/project-read.js
//
// 요청 비율은 목록:상세 = 1:1, 계정은 OB 46명 중 무작위, 상세 ID는 6개 중 무작위.
import http from 'k6/http';
import { check, sleep } from 'k6';

const BASE_URL = 'http://127.0.0.1:18080/api';
const accounts = JSON.parse(open('../../.local/loadtest/accounts.json'));
const ob = accounts.slice(34); // 34~79 = OB (프로젝트 조회 권한)

const MODE = __ENV.MODE || 'closed';
const RATES = (__ENV.RATES || '400,800,1200,1600,2000,2400').split(',').map(Number);
const RAMP = __ENV.RAMP || '10s';
const HOLD = __ENV.HOLD || '50s';

const scenario = MODE === 'open'
  ? (() => {
    // 워밍업 50/s 30초 → 각 목표까지 RAMP 동안 올리고 HOLD 동안 유지 (read-arrival.js와 같은 모양)
    const stages = [{ target: 50, duration: '30s' }];
    for (const r of RATES) stages.push({ target: r, duration: RAMP }, { target: r, duration: HOLD });
    return {
      executor: 'ramping-arrival-rate', startRate: 10, timeUnit: '1s',
      preAllocatedVUs: 100, maxVUs: 1500, stages,
    };
  })()
  : { executor: 'constant-vus', vus: Number(__ENV.VUS || 5), duration: __ENV.DURATION || '3m' };

export const options = {
  scenarios: { project: scenario },
  summaryTrendStats: ['avg', 'min', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    // API별 지표가 요약에 따로 나오게 하려고 거는 값(목표치 아님)
    'http_req_duration{type:read,name:GET /projects}': ['p(95)<300'],
    'http_req_duration{type:read,name:GET /projects/{id}}': ['p(95)<300'],
    // 맥 보호용 중단 조건
    http_req_failed: [{ threshold: 'rate<0.10', abortOnFail: true, delayAbortEval: '10s' }],
  },
};

export function setup() {
  const res = http.get(`${BASE_URL}/projects`, { headers: { Authorization: `Bearer ${ob[0].token}` }, tags: { type: 'warmup' } });
  const ids = res.json('data').map((p) => p.projectId);
  if (ids.length === 0) throw new Error('프로젝트가 없다');
  // 워밍업: 계정·프로젝트마다 한 번씩. type:warmup이라 측정 지표에 섞이지 않는다
  for (const a of ob) {
    for (const path of ['/projects', `/projects/${ids[Math.floor(Math.random() * ids.length)]}`]) {
      http.get(`${BASE_URL}${path}`, { headers: { Authorization: `Bearer ${a.token}` }, tags: { type: 'warmup' } });
    }
  }
  return { ids };
}

export default function (data) {
  const a = ob[Math.floor(Math.random() * ob.length)];
  const detail = Math.random() < 0.5;
  const path = detail ? `/projects/${data.ids[Math.floor(Math.random() * data.ids.length)]}` : '/projects';
  const res = http.get(`${BASE_URL}${path}`, {
    headers: { Authorization: `Bearer ${a.token}` },
    tags: { type: 'read', name: detail ? 'GET /projects/{id}' : 'GET /projects' },
    timeout: '10s',
  });
  check(res, { '200': (r) => r.status === 200 });
  if (MODE !== 'open') sleep(1);
}
