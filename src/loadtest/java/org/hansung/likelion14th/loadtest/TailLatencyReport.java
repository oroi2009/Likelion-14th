package org.hansung.likelion14th.loadtest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingFile;

/**
 * 꼬리 지연 분석: Tomcat 접근 로그의 요청 하나하나를 같은 스레드·같은 시간대의 JFR 이벤트와 맞춘다.
 *
 * <p>입력: run-traced.sh가 만든 폴더(access.log, app.jfr). 출력: 같은 폴더의 report.md.
 * 느린 요청(상위 N개)과 보통 요청(중앙값 주변)을 같은 항목으로 비교해, 차이가 어디서 생기는지 본다.
 */
public final class TailLatencyReport {
    private static final Pattern LINE = Pattern.compile("^(\\d+) (\\S+) (\\d{3}) (\\d+) \"(\\S+) (\\S+) [^\"]*\"$");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.of("Asia/Seoul"));
    private static final int TOP = 15;
    private static final int BASELINE = 50;
    /** read-smoke.js setup()의 워밍업 요청 수(API 6개 × 3회). 접근 로그에서 시간순 앞부분을 제외한다. */
    private static final int WARMUP_REQUESTS = Integer.getInteger("warmup", 18);

    record Req(long startMs, long endMs, String thread, int status, double ms, String endpoint) {}

    record Interval(long startMs, long endMs, String thread, String kind, String detail) {
        double overlapMs(long s, long e) {
            return Math.max(0, Math.min(endMs, e) - Math.max(startMs, s));
        }
    }

    /** 요청 하나에 대해 겹친 이벤트를 종류별로 합한 값. */
    static final class Breakdown {
        final Map<String, Double> ms = new TreeMap<>();
        final Map<String, Integer> count = new TreeMap<>();
        int javaSamples;
        int nativeSamples;
        double machineCpu = Double.NaN;
        double jvmCpu = Double.NaN;

        void add(String kind, double value) {
            ms.merge(kind, value, Double::sum);
            count.merge(kind, 1, Integer::sum);
        }

        double get(String kind) {
            return ms.getOrDefault(kind, 0.0);
        }
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("usage: loadtestTail --args=<run dir>");
        Path run = Path.of(args[0]).toAbsolutePath();
        List<Req> logged = readAccessLog(run.resolve("access.log"));
        logged.sort(Comparator.comparingLong(Req::startMs));
        List<Req> requests = new ArrayList<>(logged.subList(Math.min(WARMUP_REQUESTS, logged.size()), logged.size()));
        if (requests.isEmpty()) throw new IllegalStateException("No /api/ requests in access.log");

        Path jfr = run.resolve("app.jfr");
        List<Interval> intervals = new ArrayList<>();
        List<long[]> javaSamples = new ArrayList<>();
        List<long[]> nativeSamples = new ArrayList<>();
        Map<Long, double[]> cpuBySecond = new TreeMap<>();
        Map<String, Integer> threadIds = new LinkedHashMap<>();
        boolean hasJfr = Files.exists(jfr);
        if (hasJfr) readJfr(jfr, intervals, javaSamples, nativeSamples, cpuBySecond, threadIds);

        var sb = new StringBuilder();
        sb.append("# 꼬리 지연 분석 보고서\n\n");
        sb.append("- 실행 폴더: `").append(run.getFileName()).append("`\n");
        sb.append("- 서버 측 API 요청: ").append(requests.size()).append("건 (접근 로그, Tomcat 처리 시간). 워밍업 ")
                .append(logged.size() - requests.size()).append("건 제외\n");
        sb.append("- JFR: ").append(hasJfr ? "있음" : "없음 (NO_JFR 실행)").append("\n\n");

        endpointTable(sb, requests);
        if (!hasJfr) {
            write(run, sb);
            return;
        }

        var byDuration = new ArrayList<>(requests);
        byDuration.sort(Comparator.comparingDouble(Req::ms).reversed());
        List<Req> slow = byDuration.subList(0, Math.min(TOP, byDuration.size()));
        int mid = byDuration.size() / 2;
        List<Req> baseline = byDuration.subList(Math.max(0, mid - BASELINE / 2), Math.min(byDuration.size(), mid + BASELINE / 2));

        var all = new LinkedHashMap<Req, Breakdown>();
        for (Req r : requests) all.put(r, breakdown(r, intervals, javaSamples, nativeSamples, cpuBySecond, threadIds));

        sb.append("## 느린 요청 상위 ").append(slow.size()).append("개: 요청 시간 동안 겹친 일 (ms)\n\n");
        sb.append("| 시작 | API | 전체 | GC 정지 | 쿼리 왕복 | 트랜잭션 제어 왕복 | 커넥션 검증 | 커넥션 대기 | 기타 대기(park) | 락 대기 | 설명 안 된 시간 | Java 샘플 | 네이티브 샘플 | 맥 CPU | JVM CPU |\n");
        sb.append("| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |\n");
        for (Req r : slow) row(sb, r, all.get(r));

        sb.append("\n## 비교: 느린 요청 상위 ").append(slow.size()).append("개 vs 중앙값 주변 ").append(baseline.size()).append("개 (평균)\n\n");
        sb.append("| 항목 | 느린 요청 | 보통 요청 |\n| --- | ---: | ---: |\n");
        compare(sb, "전체 시간 (ms)", slow, baseline, all, (r, b) -> r.ms());
        for (String kind : List.of("gc", "db-query", "tx-control", "pool-validation", "pool-wait", "park-other", "monitor")) {
            compare(sb, label(kind) + " (ms)", slow, baseline, all, (r, b) -> b.get(kind));
        }
        compare(sb, "설명 안 된 시간 (ms)", slow, baseline, all, (r, b) -> unexplained(r, b));
        compare(sb, "Java 실행 샘플 수", slow, baseline, all, (r, b) -> b.javaSamples);
        compare(sb, "맥 전체 CPU (%)", slow, baseline, all, (r, b) -> b.machineCpu * 100);
        compare(sb, "JVM CPU (%)", slow, baseline, all, (r, b) -> b.jvmCpu * 100);

        validationSummary(sb, requests, all);
        roundTripSummary(sb, intervals);
        cpuSummary(sb, cpuBySecond);

        sb.append("\n## 읽는 법\n\n");
        sb.append("- 시간은 해당 요청을 처리한 스레드에서 요청 시작~끝과 겹친 이벤트 길이의 합이다. GC 정지는 모든 스레드를 멈추므로 스레드와 무관하게 겹친 시간을 센다.\n");
        sb.append("- DB 왕복은 스택의 가장 안쪽 HikariCP 호출로 나눈다: 쿼리(`execute*`), 트랜잭션 제어(`setAutoCommit`·`setReadOnly`·`commit`), 커넥션 검증(`isConnectionDead`). 1ms 이상만 기록된다. 커넥션 대기: HikariCP 안에서의 park.\n");
        sb.append("- 설명 안 된 시간 = 전체 − (GC 정지 + 소켓 읽기 + park + 락 대기). 크면서 Java 샘플도 적다면 스레드가 CPU를 받지 못했을 가능성(OS 스케줄링)이 있다. 1ms 미만 이벤트와 JFR이 기록하지 않는 구간도 여기에 들어간다.\n");
        sb.append("- Java 샘플은 profile 설정 기준 약 10ms마다, 네이티브 샘플은 약 20ms마다 실행 중인 스레드를 찍는다.\n");
        sb.append("- 맥·JVM CPU는 요청 시작 시각이 속한 1초 단위 jdk.CPULoad 값이다.\n");
        write(run, sb);
    }

    private static List<Req> readAccessLog(Path file) throws Exception {
        var list = new ArrayList<Req>();
        for (String line : Files.readAllLines(file)) {
            var m = LINE.matcher(line.trim());
            if (!m.matches() || !m.group(6).startsWith("/api/")) continue;
            long start = Long.parseLong(m.group(1));
            double ms = Long.parseLong(m.group(4)) / 1000.0;
            list.add(new Req(start, start + (long) Math.ceil(ms), m.group(2), Integer.parseInt(m.group(3)), ms,
                    m.group(5) + " " + normalize(m.group(6))));
        }
        return list;
    }

    static String normalize(String target) {
        String path = target.replaceAll("\\?.*$", "");
        path = path.replaceAll("/\\d+(?=/|$)", "/{id}");
        if (target.contains("?keyword=")) path += "?keyword";
        return path;
    }

    private static void readJfr(Path file, List<Interval> intervals, List<long[]> javaSamples, List<long[]> nativeSamples,
            Map<Long, double[]> cpuBySecond, Map<String, Integer> threadIds) throws Exception {
        try (var rf = new RecordingFile(file)) {
            while (rf.hasMoreEvents()) {
                RecordedEvent e = rf.readEvent();
                String type = e.getEventType().getName();
                long s = e.getStartTime().toEpochMilli();
                long en = e.getEndTime().toEpochMilli();
                switch (type) {
                    case "jdk.GCPhasePause" -> intervals.add(new Interval(s, Math.max(en, s), null, "gc", type));
                    case "jdk.SocketRead" -> intervals.add(new Interval(s, en, thread(e, "eventThread"), socketKind(e.getStackTrace()), top(e.getStackTrace())));
                    case "jdk.ThreadPark" -> intervals.add(new Interval(s, en, thread(e, "eventThread"), parkKind(e.getStackTrace()), top(e.getStackTrace())));
                    case "jdk.JavaMonitorEnter" -> intervals.add(new Interval(s, en, thread(e, "eventThread"), "monitor", top(e.getStackTrace())));
                    case "jdk.ExecutionSample" -> javaSamples.add(new long[] {s, id(threadIds, thread(e, "sampledThread"))});
                    case "jdk.NativeMethodSample" -> nativeSamples.add(new long[] {s, id(threadIds, thread(e, "sampledThread"))});
                    case "jdk.CPULoad" -> cpuBySecond.put(s / 1000, new double[] {e.getDouble("machineTotal"),
                            e.getDouble("jvmUser") + e.getDouble("jvmSystem")});
                    default -> { }
                }
            }
        }
    }

    private static int id(Map<String, Integer> ids, String name) {
        return ids.computeIfAbsent(String.valueOf(name), k -> ids.size());
    }

    private static String thread(RecordedEvent e, String field) {
        var t = e.getThread(field);
        return t == null ? null : t.getJavaName();
    }

    /**
     * JDBC 소켓 읽기를 "어떤 JDBC 호출이 만든 DB 왕복인가"로 나눈다.
     * 스택의 가장 안쪽 HikariCP 프레임이 그 호출이다. (HikariCP는 쿼리도 자기 프록시를 거치므로
     * 스택에 hikari가 있다는 사실만으로 커넥션 검증이라고 볼 수 없다.)
     */
    static String socketKind(RecordedStackTrace st) {
        if (st == null) return "socket-other";
        for (RecordedFrame f : st.getFrames()) {
            String type = f.getMethod().getType().getName();
            if (!type.startsWith("com.zaxxer.hikari")) continue;
            String method = f.getMethod().getName();
            if (method.equals("isConnectionDead")) return "pool-validation";
            if (method.equals("setAutoCommit") || method.equals("setReadOnly") || method.equals("commit")
                    || method.equals("rollback") || method.equals("setTransactionIsolation")) return "tx-control";
            if (method.startsWith("execute")) return "db-query";
            return "socket-other";
        }
        return "socket-other";
    }

    private static String parkKind(RecordedStackTrace st) {
        if (st == null) return "park-other";
        for (RecordedFrame f : st.getFrames()) {
            if (f.getMethod().getType().getName().startsWith("com.zaxxer.hikari")) return "pool-wait";
        }
        return "park-other";
    }

    private static String top(RecordedStackTrace st) {
        if (st == null) return "";
        for (RecordedFrame f : st.getFrames()) {
            String type = f.getMethod().getType().getName();
            if (!type.startsWith("java.") && !type.startsWith("jdk.") && !type.startsWith("sun.")) {
                return type.substring(type.lastIndexOf('.') + 1) + "." + f.getMethod().getName();
            }
        }
        return "";
    }

    private static Breakdown breakdown(Req r, List<Interval> intervals, List<long[]> javaSamples, List<long[]> nativeSamples,
            Map<Long, double[]> cpuBySecond, Map<String, Integer> threadIds) {
        var b = new Breakdown();
        for (Interval i : intervals) {
            if (i.endMs < r.startMs || i.startMs > r.endMs) continue;
            if (i.thread != null && !i.thread.equals(r.thread)) continue;
            double overlap = i.overlapMs(r.startMs, r.endMs);
            if (overlap > 0 || i.thread != null) b.add(i.kind, overlap);
        }
        Integer tid = threadIds.get(r.thread);
        if (tid != null) {
            for (long[] s : javaSamples) if (s[1] == tid && s[0] >= r.startMs && s[0] <= r.endMs) b.javaSamples++;
            for (long[] s : nativeSamples) if (s[1] == tid && s[0] >= r.startMs && s[0] <= r.endMs) b.nativeSamples++;
        }
        double[] cpu = cpuBySecond.get(r.startMs / 1000);
        if (cpu != null) {
            b.machineCpu = cpu[0];
            b.jvmCpu = cpu[1];
        }
        return b;
    }

    private static double unexplained(Req r, Breakdown b) {
        double explained = b.get("gc") + b.get("db-query") + b.get("tx-control") + b.get("pool-validation") + b.get("socket-other")
                + b.get("pool-wait") + b.get("park-other") + b.get("monitor");
        return Math.max(0, r.ms() - explained);
    }

    private static void row(StringBuilder sb, Req r, Breakdown b) {
        sb.append(String.format(Locale.ROOT, "| %s | %s | %.1f | %.1f | %.1f | %.1f | %.1f | %.1f | %.1f | %.1f | %.1f | %d | %d | %s | %s |%n",
                TIME.format(Instant.ofEpochMilli(r.startMs)), r.endpoint(), r.ms(), b.get("gc"), b.get("db-query"), b.get("tx-control"),
                b.get("pool-validation"), b.get("pool-wait"), b.get("park-other"), b.get("monitor"), unexplained(r, b),
                b.javaSamples, b.nativeSamples, pct(b.machineCpu), pct(b.jvmCpu)));
    }

    private static String pct(double v) {
        return Double.isNaN(v) ? "-" : String.format(Locale.ROOT, "%.0f%%", v * 100);
    }

    interface Metric {
        double of(Req r, Breakdown b);
    }

    private static void compare(StringBuilder sb, String name, List<Req> slow, List<Req> base, Map<Req, Breakdown> all, Metric m) {
        sb.append(String.format(Locale.ROOT, "| %s | %.1f | %.1f |%n", name, avg(slow, all, m), avg(base, all, m)));
    }

    private static double avg(List<Req> list, Map<Req, Breakdown> all, Metric m) {
        double sum = 0;
        int n = 0;
        for (Req r : list) {
            double v = m.of(r, all.get(r));
            if (!Double.isNaN(v)) { sum += v; n++; }
        }
        return n == 0 ? Double.NaN : sum / n;
    }

    private static String label(String kind) {
        return switch (kind) {
            case "gc" -> "GC 정지";
            case "db-query" -> "쿼리 왕복";
            case "tx-control" -> "트랜잭션 제어 왕복";
            case "pool-validation" -> "커넥션 검증";
            case "socket-other" -> "기타 소켓";
            case "pool-wait" -> "커넥션 대기";
            case "park-other" -> "기타 대기(park)";
            case "monitor" -> "락 대기";
            default -> kind;
        };
    }

    private static void endpointTable(StringBuilder sb, List<Req> requests) {
        var groups = new TreeMap<String, List<Double>>();
        for (Req r : requests) groups.computeIfAbsent(r.endpoint(), k -> new ArrayList<>()).add(r.ms());
        var everything = new ArrayList<Double>();
        requests.forEach(r -> everything.add(r.ms()));
        groups.put("(전체)", everything);
        sb.append("## 서버 측 처리 시간 (접근 로그, 정확한 백분위)\n\n");
        sb.append("| API | 건수 | p50 | p95 | p99 | max |\n| --- | ---: | ---: | ---: | ---: | ---: |\n");
        for (var e : groups.entrySet()) {
            var v = e.getValue();
            v.sort(null);
            sb.append(String.format(Locale.ROOT, "| %s | %d | %.1f | %.1f | %.1f | %.1f |%n",
                    e.getKey(), v.size(), q(v, 0.50), q(v, 0.95), q(v, 0.99), v.get(v.size() - 1)));
        }
        long errors = requests.stream().filter(r -> r.status() >= 500).count();
        sb.append("\n5xx: ").append(errors).append("건. 단위 ms. 백분위는 가장 가까운 순위 방식.\n\n");
    }

    private static double q(List<Double> sorted, double p) {
        int idx = (int) Math.ceil(p * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, idx)));
    }

    private static void validationSummary(StringBuilder sb, List<Req> requests, Map<Req, Breakdown> all) {
        int with = 0;
        var durations = new ArrayList<Double>();
        for (Req r : requests) {
            Breakdown b = all.get(r);
            if (b.count.getOrDefault("pool-validation", 0) > 0) {
                with++;
                durations.add(b.get("pool-validation"));
            }
        }
        sb.append("\n## 커넥션 검증(H2) 전체 집계\n\n");
        sb.append(String.format(Locale.ROOT, "- 1ms 이상 걸린 커넥션 검증 소켓 읽기가 있었던 요청: %d / %d건%n", with, requests.size()));
        if (!durations.isEmpty()) {
            durations.sort(null);
            sb.append(String.format(Locale.ROOT, "- 그 검증 시간: p50 %.1f, p95 %.1f, max %.1f ms%n",
                    q(durations, 0.5), q(durations, 0.95), durations.get(durations.size() - 1)));
        }
        sb.append("- 1ms 미만 검증은 JFR 임계값 아래라 집계되지 않는다.\n");
    }

    /** 기록 구간 전체의 1ms 이상 DB 왕복을 종류별로 집계한다. 어떤 종류의 왕복이 가끔 크게 지연되는지 본다. */
    private static void roundTripSummary(StringBuilder sb, List<Interval> intervals) {
        var byKind = new TreeMap<String, List<Double>>();
        for (Interval i : intervals) {
            if (i.thread == null || !List.of("db-query", "tx-control", "pool-validation", "socket-other").contains(i.kind)) continue;
            byKind.computeIfAbsent(i.kind, k -> new ArrayList<>()).add((double) (i.endMs - i.startMs));
        }
        sb.append("\n## DB 왕복 종류별 (1ms 이상, 기록 구간 전체)\n\n");
        sb.append("| 종류 | 건수 | p50 | p95 | p99 | max | 50ms 이상 |\n| --- | ---: | ---: | ---: | ---: | ---: | ---: |\n");
        for (var e : byKind.entrySet()) {
            var v = e.getValue();
            v.sort(null);
            long over50 = v.stream().filter(x -> x >= 50).count();
            sb.append(String.format(Locale.ROOT, "| %s | %d | %.0f | %.0f | %.0f | %.0f | %d |%n",
                    label(e.getKey()), v.size(), q(v, 0.5), q(v, 0.95), q(v, 0.99), v.get(v.size() - 1), over50));
        }
        sb.append("\nJFR 시각은 ms 단위로 잘라 계산하므로 1~2ms 오차가 있다.\n");
    }

    private static void cpuSummary(StringBuilder sb, Map<Long, double[]> cpu) {
        if (cpu.isEmpty()) return;
        var machine = new ArrayList<Double>();
        var jvm = new ArrayList<Double>();
        cpu.values().forEach(v -> { machine.add(v[0] * 100); jvm.add(v[1] * 100); });
        machine.sort(null);
        jvm.sort(null);
        sb.append("\n## CPU (jdk.CPULoad, 1초 단위, 기록 구간 전체)\n\n");
        sb.append(String.format(Locale.ROOT, "- 맥 전체: p50 %.0f%%, p95 %.0f%%, max %.0f%%%n", q(machine, 0.5), q(machine, 0.95), machine.get(machine.size() - 1)));
        sb.append(String.format(Locale.ROOT, "- JVM: p50 %.1f%%, p95 %.1f%%, max %.1f%%%n", q(jvm, 0.5), q(jvm, 0.95), jvm.get(jvm.size() - 1)));
    }

    private static void write(Path run, StringBuilder sb) throws Exception {
        Files.writeString(run.resolve("report.md"), sb.toString());
        System.out.println(sb);
        System.out.println("저장: " + run.resolve("report.md"));
    }

    private TailLatencyReport() { }
}
