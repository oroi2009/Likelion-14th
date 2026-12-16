// 멋사인 투표 집중 제출 시험. 대상은 로컬 테스트 앱(18080)뿐이다.
// 실행 전후로 sh gradlew loadtestData --args=reset-writes / check-writes 를 쓴다.
//
//   MODE=distinct  k6 run loadtest/k6/award-vote-burst.js   # 14기 34계정이 한 번씩 동시에 제출
//   MODE=duplicate k6 run loadtest/k6/award-vote-burst.js   # 한 계정이 100번 동시에 제출 (COPIES로 조절)
//   MODE=storm     k6 run loadtest/k6/award-vote-burst.js   # 34계정 × COPIES(기본 5)번 동시에 제출
//   MODE=distinct MEMBERS=5,10 k6 run ...                    # 지정한 회원만 동시에 제출
//
// 기대: distinct → 201×34 / duplicate → 201×1, 409×나머지 / storm → 201×34, 409×나머지. 5xx·기타 0.
import http from 'k6/http';
import { Counter } from 'k6/metrics';

const BASE_URL = 'http://127.0.0.1:18080/api';
const accounts = JSON.parse(open('../../.local/loadtest/accounts.json'));
const gen14 = accounts.slice(0, 34);
const MODE = __ENV.MODE || 'distinct';
const COPIES = Number(__ENV.COPIES || (MODE === 'duplicate' ? 100 : 5));
// distinct에서 일부 회원만 보낼 때: MEMBERS=5,10,15 (롤백 검증 후 재제출 등)
const ONLY = __ENV.MEMBERS ? __ENV.MEMBERS.split(',').map(Number) : null;

const VUS = { distinct: ONLY ? ONLY.length : 34, duplicate: COPIES, storm: 34 * COPIES }[MODE];
if (!VUS) throw new Error(`unknown MODE ${MODE}`);

const created = new Counter('vote_201');
const conflict = new Counter('vote_409');
const unexpected = new Counter('vote_unexpected');

export const options = {
  // 모든 VU가 1번씩만 요청한다. VU가 거의 동시에 시작하므로 짧은 순간에 요청이 몰린다.
  scenarios: { burst: { executor: 'per-vu-iterations', vus: VUS, iterations: 1, maxDuration: '60s' } },
  summaryTrendStats: ['min', 'avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  thresholds: {
    vote_unexpected: ['count==0'],
    'http_req_duration{name:POST /awards/votes/me}': ['p(95)<500'], // 제출 목표 제안값
  },
};

// 어떤 VU가 어떤 계정으로 보낼지: duplicate는 모두 첫 계정, 나머지는 34계정에 고르게.
function accountFor(vu) {
  if (MODE === 'duplicate') return gen14[0];
  if (ONLY) return gen14[ONLY[vu - 1] - 1]; // memberId n → accounts[n-1]
  return gen14[(vu - 1) % gen14.length];
}

// 계정마다 다른 후보를 고른다. 7개 부문을 중복 없이 모두 채운다.
function ballot(memberId) {
  const answers = [];
  for (let c = 1; c <= 7; c++) {
    const candidate = ((memberId + c) % 34) + 1;
    answers.push({ categoryId: c, name: `테스트회원${String(candidate).padStart(3, '0')}` });
  }
  return JSON.stringify({ answers });
}

export default function () {
  const account = accountFor(__VU);
  const res = http.post(`${BASE_URL}/awards/votes/me`, ballot(account.memberId), {
    headers: { Authorization: `Bearer ${account.token}`, 'Content-Type': 'application/json' },
    tags: { name: 'POST /awards/votes/me' },
  });
  if (res.status === 201) created.add(1);
  else if (res.status === 409) conflict.add(1);
  else {
    unexpected.add(1);
    console.error(`unexpected ${res.status} vu=${__VU} body=${String(res.body).slice(0, 200)}`);
  }
}
