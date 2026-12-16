// 조회 전용 사전 점검(smoke) 시나리오. DB에 쓰지 않으므로 몇 번이든 반복 실행할 수 있다.
//
// 실행 (프로젝트 루트에서, 테스트 앱이 18080에서 실행 중이어야 함):
//   k6 run loadtest/k6/read-smoke.js                 # 기본 1 VU, 30초
//   k6 run -e VUS=5 -e DURATION=1m loadtest/k6/read-smoke.js
//
// 대상은 로컬 테스트 앱만 허용한다. 운영 주소로 바꾸지 않는다.
import http from 'k6/http';
import { check, group, sleep } from 'k6';

const BASE_URL = 'http://127.0.0.1:18080/api';
const accounts = JSON.parse(open('../../.local/loadtest/accounts.json'));
// accounts.json 순서: 0~33 = 14기(멋사인 투표·롤링페이퍼), 34~79 = OB(프로젝트 조회)
const gen14 = accounts.slice(0, 34);
const ob = accounts.slice(34);

// API별 이름. 받은 메시지는 400건이 몰린 회원(heavy)과 나머지(light)를 나눠 본다.
const ENDPOINTS = [
  'GET /members/me',
  'GET /rolling-papers/recipients',
  'GET /rolling-papers/recipients?keyword',
  'GET /rolling-papers/messages/me (heavy 400)',
  'GET /rolling-papers/messages/me (light)',
  'GET /projects',
  'GET /projects/{id}',
];

// k6는 threshold에 적힌 세부 지표만 결과에 따로 출력한다.
// 그래서 API마다 threshold를 걸어 API별 응답 시간이 보이게 한다. (300ms는 임시 제안값)
const perEndpoint = {};
for (const name of ENDPOINTS) {
  perEndpoint[`http_req_duration{type:read,name:${name}}`] = ['p(95)<300'];
}

export const options = {
  vus: Number(__ENV.VUS || 1),
  duration: __ENV.DURATION || '30s',
  // p(99)까지 요약에 표시
  summaryTrendStats: ['avg', 'min', 'med', 'max', 'p(90)', 'p(95)', 'p(99)'],
  thresholds: {
    // 사전 점검이므로 "에러 없이 동작하는지"가 핵심. 성능 목표는 아직 확정하지 않은 제안값.
    http_req_failed: ['rate<0.01'],
    checks: ['rate>0.99'],
    'http_req_duration{type:read}': ['p(95)<300'],
    ...perEndpoint,
  },
};

function get(path, token, name, type = 'read') {
  return http.get(`${BASE_URL}${path}`, {
    headers: { Authorization: `Bearer ${token}` },
    // name 태그: /projects/1, /projects/2 … 를 하나의 지표로 묶는다.
    tags: { name: name || path, type },
  });
}

// 워밍업: 측정 전에 API를 한 번씩 호출한다. type:warmup 태그라서 측정 지표(type:read)에 섞이지 않는다.
// (앱 첫 요청은 DB 연결 준비·JIT 때문에 느리다. 이전 실행의 max 330ms가 그 예.)
export function setup() {
  const member = gen14[0];
  const obMember = ob[0];
  for (let i = 0; i < 3; i++) {
    get('/members/me', member.token, 'warmup', 'warmup');
    get('/rolling-papers/recipients', member.token, 'warmup', 'warmup');
    get('/rolling-papers/recipients?keyword=a', member.token, 'warmup', 'warmup');
    get('/rolling-papers/messages/me', member.token, 'warmup', 'warmup');
    get('/projects', obMember.token, 'warmup', 'warmup');
    get('/projects/1', obMember.token, 'warmup', 'warmup');
  }
}

function ok(res, label) {
  check(res, { [`${label} 200`]: (r) => r.status === 200 });
}

export default function () {
  // VU마다 다른 계정을 쓰도록 VU 번호로 계정을 고른다.
  const member = gen14[(__VU - 1) % gen14.length];
  const obMember = ob[(__VU - 1) % ob.length];

  group('14기: 롤링페이퍼 조회', () => {
    ok(get('/members/me', member.token, 'GET /members/me'), 'members/me');
    ok(get('/rolling-papers/recipients', member.token, 'GET /rolling-papers/recipients'), 'recipients');
    ok(get('/rolling-papers/recipients?keyword=%ED%85%8C%EC%8A%A4%ED%8A%B8', member.token,
      'GET /rolling-papers/recipients?keyword'), 'recipients search');
    // 회원 1(accounts[0])에게 메시지 400건이 몰려 있다. 나머지는 약 12건씩.
    const inbox = member.memberId === 1 ? 'heavy 400' : 'light';
    ok(get('/rolling-papers/messages/me', member.token, `GET /rolling-papers/messages/me (${inbox})`), 'messages/me');
  });

  sleep(1);

  group('OB: 프로젝트 조회', () => {
    const list = get('/projects', obMember.token, 'GET /projects');
    ok(list, 'projects');
    const projects = list.status === 200 ? list.json('data') : [];
    if (projects.length > 0) {
      const p = projects[Math.floor(Math.random() * projects.length)];
      ok(get(`/projects/${p.projectId}`, obMember.token, 'GET /projects/{id}'), 'project detail');
    }
  });

  sleep(1 + Math.random() * 2); // 사용자가 화면을 읽는 시간(think time)
}
