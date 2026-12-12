// 롤링페이퍼 메시지 requestId 동시 요청 시험. 대상은 로컬 테스트 앱(18080)뿐이다.
// 직접 실행보다 rolling-message-burst.sh로 돌린다 (응답 비교와 DB 확인까지 한다).
//
//   MODE=same     30명이 같은 사람·같은 requestId·같은 내용으로 동시에 → 모두 201, 같은 messageId
//   MODE=conflict 같은 requestId, 내용 A/B 반씩 → 한쪽만 201(같은 id), 다른 쪽 409
//   MODE=foreign  서로 다른 사람이 같은 requestId로 → 처음 저장한 사람만 201, 나머지 409(남의 정보 노출 없음)
//   MODE=hot      33명이 회원 1에게 서로 다른 메시지 10개씩 동시에 → 330건 모두 201
//
// VU끼리는 메모리를 공유하지 않는다. 그래서 각 VU가 결과를 RESULT 한 줄로 남기고, 셸 스크립트가 모아서 비교한다.
import http from 'k6/http';
import { Counter } from 'k6/metrics';

const BASE_URL = 'http://127.0.0.1:18080/api';
const accounts = JSON.parse(open('../../.local/loadtest/accounts.json'));
const gen14 = accounts.slice(0, 34); // memberId 1~34
const MODE = __ENV.MODE || 'same';
const COPIES = Number(__ENV.COPIES || 30);
const VUS = { same: COPIES, conflict: COPIES, foreign: COPIES, hot: 33 * 10 }[MODE];
if (!VUS) throw new Error(`unknown MODE ${MODE}`);

const unexpected = new Counter('unexpected_response');

export const options = {
  scenarios: { burst: { executor: 'per-vu-iterations', vus: VUS, iterations: 1, maxDuration: '60s' } },
  summaryTrendStats: ['min', 'avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  thresholds: { unexpected_response: ['count==0'] },
};

function uuid() {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, (c) => {
    const r = (Math.random() * 16) | 0;
    return (c === 'x' ? r : (r & 0x3) | 0x8).toString(16);
  });
}

// setup은 전체에서 1번만 돈다. 여기서 만든 requestId를 모든 VU가 함께 쓴다.
// (파일 맨 위에서 만들면 VU마다 따로 실행되어 서로 다른 값이 된다)
export function setup() {
  return { requestId: uuid(), runTag: Date.now() };
}

// VU 번호로 이 요청의 보낸 사람·받는 사람·내용·기대 결과 그룹을 정한다.
function plan(vu, data) {
  switch (MODE) {
    case 'same':
      return { sender: gen14[1], recipient: 3, body: `동시 재시도 ${data.runTag}`, requestId: data.requestId, group: 'A' };
    case 'conflict': {
      const group = vu % 2 === 0 ? 'A' : 'B';
      return { sender: gen14[1], recipient: 3, body: `내용 ${group} ${data.runTag}`, requestId: data.requestId, group };
    }
    case 'foreign': {
      const sender = gen14[1 + ((vu - 1) % 30)]; // memberId 2~31, 각자 다른 사람
      return { sender, recipient: 33, body: `같은 requestId ${data.runTag}`, requestId: data.requestId, group: `m${sender.memberId}` };
    }
    case 'hot': {
      const sender = gen14[1 + ((vu - 1) % 33)]; // memberId 2~34 → 회원 1에게
      return { sender, recipient: 1, body: `몰림 ${data.runTag} vu${vu}`, requestId: uuid(), group: 'hot' };
    }
  }
}

export default function (data) {
  const p = plan(__VU, data);
  const res = http.post(`${BASE_URL}/rolling-papers/messages`,
    JSON.stringify({ requestId: p.requestId, recipientMemberId: p.recipient, body: p.body, anonymous: true }), {
      headers: { Authorization: `Bearer ${p.sender.token}`, 'Content-Type': 'application/json' },
      tags: { name: 'POST /rolling-papers/messages' },
    });

  let body = {};
  try { body = res.json(); } catch (e) { /* 본문 없음 */ }
  const d = body && body.data ? body.data : {};
  const result = {
    vu: __VU, group: p.group, status: res.status,
    messageId: d.messageId ?? null, sentAt: d.sentAt ?? null, recipient: d.recipientMemberId ?? null,
    code: body.code ?? null, ms: Math.round(res.timings.duration),
  };
  console.log(`RESULT ${JSON.stringify(result)}`);

  if (res.status !== 201 && res.status !== 409) unexpected.add(1);
  if (MODE === 'hot' && res.status !== 201) unexpected.add(1);
  if (MODE === 'same' && res.status !== 201) unexpected.add(1);
}
