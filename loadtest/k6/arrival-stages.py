"""열린 모델 실행(run-traced.sh 폴더)을 목표 도착률 단계별로 잘라 요약한다.

입력 폴더: access.log, k6.json.gz, samples.txt(선택), hikari-before.txt / hikari-after.txt(선택)
단계 시간은 k6 시나리오와 같은 규칙으로 계산한다: 워밍업 30초 → (RAMP 올림 + HOLD 유지) × 목표 수.
유지(HOLD) 구간만 집계한다. 시작 시각은 k6 결과에서 시나리오의 첫 요청 시각이다(setup·warmup 제외).

  python3 -I loadtest/k6/arrival-stages.py <run dir> 400,800,1200 [ramp초=10] [hold초=50]
"""
import gzip
import json
import re
import sys
from pathlib import Path

run = Path(sys.argv[1])
rates = [int(x) for x in sys.argv[2].split(',')]
ramp = int(sys.argv[3]) if len(sys.argv) > 3 else 10
hold = int(sys.argv[4]) if len(sys.argv) > 4 else 50

t0 = None
with gzip.open(run / 'k6.json.gz', 'rt') as f:
    for line in f:
        if '"http_reqs"' not in line or '"Point"' not in line:
            continue
        p = json.loads(line)
        tags = p['data']['tags']
        # 시나리오 반복의 첫 요청 (setup·워밍업 요청 제외)
        if tags.get('scenario') and tags.get('type') != 'warmup':
            t0 = p['data']['time']
            break
if t0 is None:
    sys.exit('k6 결과에 측정 요청이 없다')
# RFC3339 → epoch ms (k6는 로컬 오프셋을 붙여 쓴다)
from datetime import datetime
start_ms = int(datetime.fromisoformat(t0.replace('Z', '+00:00')).timestamp() * 1000)

LINE = re.compile(r'^(\d+) (\S+) (\d{3}) (\d+) "(\S+) (\S+) [^"]*"$')
reqs = []
for line in (run / 'access.log').read_text().splitlines():
    m = LINE.match(line.strip())
    if m and m.group(6).startswith('/api/'):
        reqs.append((int(m.group(1)), int(m.group(3)), int(m.group(4)) / 1000))

samples = []
sp = run / 'samples.txt'
if sp.exists():
    for line in sp.read_text().splitlines():
        parts = line.split()
        if len(parts) == 5 and parts[0].isdigit():
            samples.append((int(parts[0]), *[float(x) if x != '-' else None for x in parts[1:]]))


def pct(xs, q):
    if not xs:
        return float('nan')
    xs = sorted(xs)
    return xs[min(len(xs) - 1, int(q * len(xs)))]


def avg(xs):
    xs = [x for x in xs if x is not None]
    return sum(xs) / len(xs) if xs else float('nan')


print('target served/s   p50   p95   p99 non200 | app_cpu mysql_cpu  act  pend(max)')
t = start_ms + 30_000
for r in rates:
    a, b = t + ramp * 1000, t + (ramp + hold) * 1000
    t = b
    window = [x for x in reqs if a <= x[0] < b]
    ms = [x[2] for x in window]
    s = [x for x in samples if a <= x[0] < b]
    print(f'{r:6d} {len(window) / hold:8.0f} {pct(ms, .5):6.1f} {pct(ms, .95):5.0f} {pct(ms, .99):5.0f} '
          f'{sum(1 for x in window if x[1] != 200):6d} | {avg([x[3] for x in s]):6.0f}% {avg([x[4] for x in s]):8.0f}% '
          f'{avg([x[1] for x in s]):4.1f} {avg([x[2] for x in s]):5.0f}({max([x[2] for x in s if x[2] is not None], default=0):.0f})')


def hikari(name):
    p = run / name
    if not p.exists():
        return None
    v = {}
    for line in p.read_text().splitlines():
        m = re.match(r'^(hikaricp_connections_(?:usage|acquire)_seconds_(?:count|sum))\{[^}]*\} (\S+)', line)
        if m:
            v[m.group(1)] = float(m.group(2))
    return v


hb, ha = hikari('hikari-before.txt'), hikari('hikari-after.txt')
if hb and ha:
    d = {k: ha[k] - hb[k] for k in ha}
    n = len(reqs)
    u, q = 'hikaricp_connections_usage_seconds_', 'hikaricp_connections_acquire_seconds_'
    uc, qc = d[u + "count"], d[q + "count"]
    hold_s = f'{1000 * d[u + "sum"] / uc:.2f}ms' if uc > 0 else '0.00ms'
    acq_s = f'{1000 * d[q + "sum"] / qc:.2f}ms' if qc > 0 else '0.00ms'
    print(f'borrows={uc:.0f} per_req={uc / n:.4f} hold={hold_s} acquire={acq_s} (전체 {n}요청)')
