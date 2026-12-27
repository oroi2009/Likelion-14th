package org.hansung.likelion14th.loadtest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import jdk.jfr.consumer.RecordedEvent;
import jdk.jfr.consumer.RecordedFrame;
import jdk.jfr.consumer.RecordedStackTrace;
import jdk.jfr.consumer.RecordingFile;

/**
 * 요청 처리 시간이 어느 단계에서 쓰이는지 나눈다 (실험 10의 "SQL 바깥 90%" 분해).
 *
 * <p>입력: run-traced.sh가 만든 폴더(access.log, app.jfr). 출력: 같은 폴더의 phases.md.
 * 접근 로그의 요청 구간(같은 스레드)에 들어간 JFR 표본만 센다. 요청 밖에서 쉬는 스레드는 빠진다.
 *
 * <ul>
 *   <li>CPU 표본(jdk.ExecutionSample): Java 코드를 실행 중인 순간. profile 설정 10ms 간격</li>
 *   <li>네이티브 표본(jdk.NativeMethodSample): 소켓 읽기·쓰기처럼 네이티브에서 기다리는 순간. 20ms 간격, 한 번에 한 스레드만 찍혀 적게 잡힌다</li>
 *   <li>할당 표본(jdk.ObjectAllocationSample): weight가 그 표본이 대표하는 바이트 수</li>
 * </ul>
 * 표본 수 × 간격은 시간의 추정치다. 실제 서버 시간 합과 비교해 얼마나 설명되는지 함께 적는다.
 */
public final class PhaseProfileReport {
    private static final Pattern LINE = Pattern.compile("^(\\d+) (\\S+) (\\d{3}) (\\d+) \"(\\S+) (\\S+) [^\"]*\"$");
    private static final int WARMUP_REQUESTS = Integer.getInteger("warmup", 10);
    private static final double JAVA_PERIOD_MS = 10, NATIVE_PERIOD_MS = 20;
    private static final List<String> PHASES = List.of(
            "db-wait", "mysql-driver", "hibernate", "json", "response-write", "other");
    private static final Map<String, String> LABEL = Map.of(
            "db-wait", "DB 결과 수신 대기 (MySQL 소켓 읽기)",
            "mysql-driver", "MySQL 드라이버 (결과 패킷 해석)",
            "hibernate", "Hibernate·JPA (행 → DTO 생성)",
            "json", "JSON 변환 (Jackson)",
            "response-write", "응답 소켓 쓰기",
            "other", "기타 (인증 필터·Spring MVC·Tomcat 등)");

    record Req(long startMs, long endMs, double ms) {}

    public static void main(String[] args) throws Exception {
        if (args.length != 1) throw new IllegalArgumentException("usage: loadtestPhases --args=<run dir>");
        Path run = Path.of(args[0]).toAbsolutePath();
        Map<String, List<Req>> byThread = new HashMap<>();
        int requests = 0;
        double serverMs = 0;
        var lines = Files.readAllLines(run.resolve("access.log"));
        lines.sort((a, b) -> Long.compare(Long.parseLong(a.split(" ", 2)[0]), Long.parseLong(b.split(" ", 2)[0])));
        int seen = 0;
        for (String line : lines) {
            var m = LINE.matcher(line.trim());
            if (!m.matches() || !m.group(6).startsWith("/api/")) continue;
            if (seen++ < WARMUP_REQUESTS) continue;
            long start = Long.parseLong(m.group(1));
            double ms = Long.parseLong(m.group(4)) / 1000.0;
            byThread.computeIfAbsent(m.group(2), k -> new ArrayList<>()).add(new Req(start, start + (long) Math.ceil(ms), ms));
            requests++;
            serverMs += ms;
        }
        require(requests > 0, "No /api/ requests in access.log");

        Map<String, double[]> phase = new LinkedHashMap<>(); // [cpuSamples, nativeSamples, allocBytes]
        for (String p : PHASES) phase.put(p, new double[3]);
        double gcPauseMs = 0;
        int gcCount = 0;
        long first = Long.MAX_VALUE, last = Long.MIN_VALUE;
        for (var list : byThread.values()) for (var r : list) { first = Math.min(first, r.startMs()); last = Math.max(last, r.endMs()); }

        try (var rf = new RecordingFile(run.resolve("app.jfr"))) {
            while (rf.hasMoreEvents()) {
                RecordedEvent e = rf.readEvent();
                String type = e.getEventType().getName();
                long t = e.getStartTime().toEpochMilli();
                switch (type) {
                    case "jdk.ExecutionSample", "jdk.NativeMethodSample" -> {
                        if (!inRequest(byThread, e.getThread("sampledThread"), t)) continue;
                        phase.get(classify(e.getStackTrace()))[type.equals("jdk.ExecutionSample") ? 0 : 1]++;
                    }
                    case "jdk.ObjectAllocationSample" -> {
                        if (!inRequest(byThread, e.getThread("eventThread"), t)) continue;
                        phase.get(classify(e.getStackTrace()))[2] += e.getLong("weight");
                    }
                    case "jdk.GarbageCollection" -> {
                        if (t < first || t > last) continue;
                        gcCount++;
                        gcPauseMs += e.getDuration("sumOfPauses").toNanos() / 1e6;
                    }
                    default -> { }
                }
            }
        }

        double estimatedMs = 0, allocTotal = 0;
        for (var v : phase.values()) { estimatedMs += v[0] * JAVA_PERIOD_MS + v[1] * NATIVE_PERIOD_MS; allocTotal += v[2]; }
        var sb = new StringBuilder();
        sb.append("# 단계별 시간·메모리 분해\n\n");
        sb.append(String.format(Locale.ROOT, "- 요청 %d건 (워밍업 %d건 제외), 서버 시간 평균 %.1fms, 합 %.0fms%n", requests, WARMUP_REQUESTS, serverMs / requests, serverMs));
        sb.append(String.format(Locale.ROOT, "- 표본으로 추정한 시간 합 %.0fms → 서버 시간의 %.0f%%를 설명%n", estimatedMs, 100 * estimatedMs / serverMs));
        sb.append(String.format(Locale.ROOT, "- 요청 구간 할당 합 %.1f MB, 요청당 %.2f MB%n", allocTotal / 1e6, allocTotal / 1e6 / requests));
        sb.append(String.format(Locale.ROOT, "- 측정 구간 GC %d회, 멈춤 합 %.1fms (요청당 %.2fms)%n%n", gcCount, gcPauseMs, gcPauseMs / requests));
        sb.append("| 단계 | CPU 표본 | 네이티브 표본 | 추정 시간 비중 | 요청당 추정 ms | 할당 비중 | 요청당 할당 MB |\n");
        sb.append("| --- | ---: | ---: | ---: | ---: | ---: | ---: |\n");
        for (var en : phase.entrySet()) {
            var v = en.getValue();
            double ms = v[0] * JAVA_PERIOD_MS + v[1] * NATIVE_PERIOD_MS;
            sb.append(String.format(Locale.ROOT, "| %s | %.0f | %.0f | %.1f%% | %.1f | %.1f%% | %.2f |%n", LABEL.get(en.getKey()),
                    v[0], v[1], estimatedMs == 0 ? 0 : 100 * ms / estimatedMs, ms / requests,
                    allocTotal == 0 ? 0 : 100 * v[2] / allocTotal, v[2] / 1e6 / requests));
        }
        sb.append("\n표본 수 × 간격(CPU 10ms, 네이티브 20ms)은 추정치다. 네이티브 표본은 한 번에 한 스레드만 찍혀 동시에 기다리는 요청이 많으면 적게 잡힌다.\n");
        Files.writeString(run.resolve("phases.md"), sb.toString());
        System.out.print(sb);
    }

    private static boolean inRequest(Map<String, List<Req>> byThread, jdk.jfr.consumer.RecordedThread thread, long t) {
        if (thread == null) return false;
        var list = byThread.get(thread.getJavaName());
        if (list == null) return false;
        for (var r : list) if (t >= r.startMs() && t <= r.endMs()) return true;
        return false;
    }

    /**
     * 스택 전체를 보고 단계를 정한다. 바깥 단계가 안쪽 호출을 포함하므로 우선순위가 있다.
     * JSON 변환 중 버퍼가 차서 소켓에 쓰는 순간은 "응답 소켓 쓰기", 쿼리 중 소켓에서 기다리는 순간은 "DB 결과 수신 대기"로 따로 센다.
     */
    static String classify(RecordedStackTrace st) {
        if (st == null) return "other";
        boolean jackson = false, mysql = false, hibernate = false, socketRead = false, socketWrite = false;
        List<RecordedFrame> frames = st.getFrames();
        for (int i = 0; i < frames.size(); i++) {
            String type = frames.get(i).getMethod().getType().getName();
            String method = frames.get(i).getMethod().getName();
            if (type.startsWith("com.fasterxml.jackson") || type.startsWith("tools.jackson")) jackson = true;
            else if (type.startsWith("com.mysql.cj")) mysql = true;
            else if (type.startsWith("org.hibernate")) hibernate = true;
            // 안쪽 몇 프레임만 소켓 입출력으로 본다 (스택 깊은 곳의 무관한 소켓 클래스 제외)
            if (i < 12 && (type.startsWith("sun.nio.ch") || type.startsWith("java.net") || type.startsWith("org.apache.tomcat.util.net"))) {
                if (method.toLowerCase(Locale.ROOT).contains("read")) socketRead = true;
                if (method.toLowerCase(Locale.ROOT).contains("write")) socketWrite = true;
            }
        }
        if (jackson) return socketWrite ? "response-write" : "json";
        if (mysql) return socketRead ? "db-wait" : "mysql-driver";
        if (hibernate) return "hibernate";
        if (socketWrite) return "response-write";
        return "other";
    }

    private static void require(boolean ok, String message) { if (!ok) throw new IllegalStateException(message); }
}
