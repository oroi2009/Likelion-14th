package org.hansung.likelion14th.loadtest;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.jsonwebtoken.security.Keys;
import org.hansung.likelion14th.global.jwt.JwtTokenProvider;

import java.net.ServerSocket;
import java.net.InetAddress;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.sql.*;
import java.time.Clock;
import java.time.Duration;
import java.util.*;
import java.util.regex.Pattern;

/** Local tooling only. Source connection is read-only; writes use a fixed Docker target. */
public final class LoadTestDataTool {
    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path LOCAL = ROOT.resolve(".local/loadtest");
    private static final ObjectMapper JSON = new ObjectMapper();
    /** run에만 붙는 실험용 설정. 커넥션 풀·Hibernate 동작만 허용하고 DB 주소·계정·포트는 바꿀 수 없다. */
    private static final List<String> EXPERIMENT_ARGS = new ArrayList<>();
    private static final List<String> EXPERIMENT_PREFIXES = List.of(
            "--spring.datasource.hikari.", "--spring.jpa.properties.hibernate.connection.", "--spring.jpa.open-in-view=");
    // 연결 대상과 무관한 앱 설정은 키 전체가 일치할 때만 허용한다 (FORBIDDEN_KEYS 검사 대상 아님).
    private static final List<String> EXPERIMENT_APP_KEYS = List.of("--app.auth.user-check-cache-ttl=", "--app.cache.auth.mode=",
            "--app.cache.redis.breaker.failure-threshold=", "--app.cache.redis.breaker.open-duration=",
            "--app.cache.project.enabled=", "--app.cache.project.ttl=");
    private static final List<String> FORBIDDEN_KEYS = List.of("url", "user", "password", "jdbc", "host", "port", "data-source-class", "driver");
    private static final String CONTAINER = "likelion-loadtest-mysql";
    private static final String REDIS_CONTAINER = "likelion-loadtest-redis";
    private static final String REDIS_PORT = "16379";
    private static final String URL = "jdbc:mysql://127.0.0.1:13306/likelion_loadtest?allowPublicKeyRetrieval=true&useSSL=false&serverTimezone=Asia/Seoul";
    private static final String STAMP = "2026-12-01 12:00:00";
    private static final List<String> TABLES = List.of("users", "members", "projects", "project_images", "award_categories",
            "award_candidates", "ob_responses", "project_votes", "ballots", "ballot_answers", "rolling_messages");
    private static final List<String> CATALOGS = List.of("projects", "project_images", "award_categories", "award_candidates");

    public static void main(String[] args) throws Exception {
        if (args.length < 1) throw new IllegalArgumentException("Choose: export, prepare, init, seed, verify, run, reset-writes, check-writes, fault-on, fault-off, scale-seed, scale-status, scale-clear");
        if ("scale-seed".equals(args[0])) {
            require(args.length == 3, "Usage: scale-seed <member1 total> <overall total>, e.g. scale-seed 10000 100000");
        } else if (args.length > 1) {
            require("run".equals(args[0]), "Experiment overrides are only allowed with run");
            for (int i = 1; i < args.length; i++) EXPERIMENT_ARGS.add(experimentArg(args[i]));
        }
        Files.createDirectories(LOCAL);
        Files.setPosixFilePermissions(LOCAL, PosixFilePermissions.fromString("rwx------"));
        switch (args[0]) {
            case "export" -> exportSource();
            case "prepare" -> prepare();
            case "init" -> {
                try (var db = target()) {
                    require(count(db, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema=DATABASE()") == 0,
                            "init requires an empty schema; nothing deleted. Use seed for an existing empty schema.");
                }
                var app = startApp("create-only");
                stopApp(app);
                seed();
                verify();
            }
            case "seed" -> { seed(); verify(); }
            case "verify" -> verify();
            case "reset-writes" -> resetWrites();
            case "check-writes" -> checkWrites();
            case "fault-on" -> faultOn();
            case "fault-off" -> faultOff();
            case "scale-seed" -> scaleSeed(Integer.parseInt(args[1]), Integer.parseInt(args[2]));
            case "scale-status" -> scaleStatus();
            case "scale-clear" -> scaleClear();
            case "run" -> {
                var app = startApp("validate");
                Runtime.getRuntime().addShutdownHook(new Thread(() -> stopApp(app)));
                System.out.println("Test app: http://127.0.0.1:18080 (metrics: 127.0.0.1:18081/actuator/prometheus) — Ctrl-C to stop");
                if (!EXPERIMENT_ARGS.isEmpty()) System.out.println("Experiment overrides: " + EXPERIMENT_ARGS);
                app.waitFor();
            }
            default -> throw new IllegalArgumentException("Unknown action");
        }
    }

    /** Source DB: SELECT/SHOW only, explicitly read-only before the transaction. */
    private static void exportSource() throws Exception {
        var settings = properties(ROOT.resolve("src/main/resources/application-secret.properties"));
        var snapshot = new LinkedHashMap<String, Object>();
        try (var db = DriverManager.getConnection(settings.getProperty("DATABASE_URL"),
                settings.getProperty("DATABASE_USERNAME"), settings.getProperty("DATABASE_PASSWORD"))) {
            try (var s = db.createStatement()) { s.execute("SET SESSION TRANSACTION READ ONLY"); }
            db.setReadOnly(true);
            db.setAutoCommit(false);
            try {
                snapshot.put("SELECT VERSION() AS mysql_version, DATABASE() AS database_name",
                        rows(db, "SELECT VERSION() AS mysql_version, DATABASE() AS database_name"));
                for (String table : TABLES) {
                    snapshot.put("SHOW CREATE TABLE `" + table + "`", rows(db, "SHOW CREATE TABLE `" + table + "`"));
                    String query = "SELECT COUNT(*) AS row_count FROM `" + table + "`";
                    snapshot.put(query, rows(db, query));
                }
                for (String table : CATALOGS) {
                    String query = "SELECT * FROM `" + table + "` ORDER BY id";
                    snapshot.put(query, rows(db, query));
                }
                String roles = "SELECT role, COUNT(*) AS row_count FROM members GROUP BY role ORDER BY role";
                snapshot.put(roles, rows(db, roles));
            } finally { db.rollback(); }
        }
        writeJson("source.json", snapshot);
        System.out.println("Read-only schema/catalog/count snapshot saved. No member data, votes or message bodies exported.");
    }

    /** Generates independent local credentials, synthetic identities and short-lived JWTs. */
    private static void prepare() throws Exception {
        require(Files.exists(LOCAL.resolve("source.json")), "Run export first");
        Map<String, String> credentials;
        if (Files.exists(LOCAL.resolve("credentials.json"))) credentials = credentials();
        else {
            var random = new SecureRandom();
            byte[] password = new byte[24], key = new byte[32];
            random.nextBytes(password); random.nextBytes(key);
            credentials = Map.of("password", HexFormat.of().formatHex(password), "jwt", Base64.getEncoder().encodeToString(key));
            writeJson("credentials.json", credentials);
        }
        write("mysql.env", "MYSQL_DATABASE=likelion_loadtest\nMYSQL_ROOT_HOST=%\nMYSQL_ROOT_PASSWORD=" + credentials.get("password") + "\n");
        // 테스트 Redis(compose.loadtest.yml) 비밀번호. 없을 때만 만들어 기존 컨테이너와 어긋나지 않게 한다
        if (!Files.exists(LOCAL.resolve("redis.env"))) {
            byte[] redis = new byte[24];
            new SecureRandom().nextBytes(redis);
            write("redis.env", "REDIS_PASSWORD=" + HexFormat.of().formatHex(redis) + "\n");
        }
        var overrides = new HashMap<String, String>();
        overrides.put("DATABASE_URL", URL);
        overrides.put("DATABASE_USERNAME", "root");
        overrides.put("DATABASE_PASSWORD", credentials.get("password"));
        overrides.put("JWT_SECRET", credentials.get("jwt"));
        overrides.put("JWT_ISSUER", "likelion-loadtest");
        overrides.put("JWT_ACCESS_EXPIRATION", "86400000");
        overrides.put("KAKAO_CLIENT_ID", "loadtest-disabled");
        overrides.put("KAKAO_CLIENT_SECRET", "loadtest-disabled");
        overrides.put("PROJECT_IMAGE_BASE_URL", "https://example.invalid/loadtest");
        overrides.put("AWARD_VOTING_ENDS_AT", "2099-12-31T23:59:59");
        overrides.put("PROJECT_VOTING_STARTS_AT", "2020-01-01T00:00:00");
        overrides.put("PROJECT_VOTING_ENDS_AT", "2099-12-31T23:59:59");
        overrides.put("SESSION_COOKIE_SECURE", "false");
        // 테스트 Redis만 가리킨다. 키 접두사도 운영과 다르게 둔다
        overrides.put("REDIS_HOST", "127.0.0.1");
        overrides.put("REDIS_PORT", REDIS_PORT);
        overrides.put("REDIS_PASSWORD", properties(LOCAL.resolve("redis.env")).getProperty("REDIS_PASSWORD"));
        overrides.put("CACHE_KEY_PREFIX", "likelion14:loadtest");
        var config = Files.readString(ROOT.resolve("src/main/resources/application.properties"))
                .replaceAll("(?m)^spring.config.import=.*$", "spring.config.import=")
                .replaceAll("(?m)^spring.jpa.hibernate.ddl-auto=.*$", "spring.jpa.hibernate.ddl-auto=validate")
                .replaceAll("(?m)^spring.jpa.show-sql=.*$", "spring.jpa.show-sql=false");
        config = Pattern.compile("\\$\\{([^}]+)}").matcher(config).replaceAll(match -> {
            String[] parts = match.group(1).split(":", 2);
            String value = overrides.get(parts[0]);
            if (value == null && parts.length == 2) value = parts[1];
            require(value != null, "Missing local property: " + parts[0]);
            return java.util.regex.Matcher.quoteReplacement(value);
        });
        config += "\nserver.address=127.0.0.1\nserver.port=18080\n"
                // 운영(monitoring-prod)과 같은 구조: 지표는 별도 관리 포트에서만, 루프백에만 공개한다.
                // Mac Docker Desktop의 Prometheus는 host.docker.internal:18081로 수집한다.
                + "spring.profiles.active=monitoring-loadtest\n"
                + "management.server.port=18081\n"
                + "management.server.address=127.0.0.1\n"
                + "management.endpoints.web.exposure.include=health,prometheus\n"
                + "management.endpoint.health.show-details=never\n"
                + "management.metrics.tags.application=likelion\n"
                + "management.metrics.tags.environment=loadtest\n"
                + "management.metrics.distribution.percentiles-histogram.http.server.requests=true\n"
                + "management.metrics.distribution.minimum-expected-value.http.server.requests=1ms\n"
                + "management.metrics.distribution.maximum-expected-value.http.server.requests=10s\n"
                // 요청 단위 추적: 시작 시각(epoch ms), 처리 스레드, 상태, 처리 시간(µs), 요청 줄.
                // JFR 이벤트와 같은 스레드·같은 시각으로 맞춰 보기 위한 테스트 전용 로그.
                + "server.tomcat.basedir=" + LOCAL.resolve("tomcat").toAbsolutePath() + "\n"
                + "server.tomcat.accesslog.enabled=true\n"
                + "server.tomcat.accesslog.directory=" + LOCAL.resolve("access").toAbsolutePath() + "\n"
                + "server.tomcat.accesslog.prefix=access\n"
                + "server.tomcat.accesslog.suffix=.log\n"
                + "server.tomcat.accesslog.rotate=false\n"
                + "server.tomcat.accesslog.buffered=false\n"
                + "server.tomcat.accesslog.pattern=%{begin:msec}t %I %s %{us}T \"%r\"\n";
        write("application.properties", config);
        var tokens = new JwtTokenProvider(Keys.hmacShaKeyFor(Base64.getDecoder().decode(credentials.get("jwt"))),
                Clock.systemUTC(), "likelion-loadtest", 86_400_000);
        var accounts = new ArrayList<Map<String, Object>>();
        for (int i = 1; i <= 80; i++) {
            accounts.add(Map.of("userId", i, "memberId", i, "role", role(i), "token", tokens.createAccessToken((long) i)));
        }
        writeJson("accounts.json", accounts);
        var answers = new ArrayList<Map<String, Object>>();
        for (int i = 1; i <= 7; i++) answers.add(Map.of("categoryId", i, "name", name(1)));
        writeJson("award-request.json", Map.of("answers", answers));
        System.out.println("Local configuration and 80 test JWTs prepared; 24-hour expiry. No DB writes.");
    }

    /** Empty dedicated tables only. All fixture INSERTs commit or roll back together. */
    private static void seed() throws Exception {
        var snapshot = JSON.readTree(LOCAL.resolve("source.json").toFile());
        require(snapshot.path("SELECT * FROM `projects` ORDER BY id").size() == 6, "Expected 6 source projects");
        require(snapshot.path("SELECT * FROM `project_images` ORDER BY id").size() == 34, "Expected 34 source images");
        try (var db = target()) {
            for (String table : TABLES) require(count(db, "SELECT COUNT(*) FROM `" + table + "`") == 0,
                    "Refusing seed: " + table + " is not empty; nothing deleted");
            db.setAutoCommit(false);
            try {
                for (int i = 1; i <= 80; i++) {
                    insert(db, "users", stamped("id", i, "kakao_subject", "loadtest-synthetic-%03d".formatted(i)));
                    insert(db, "members", stamped("id", i, "user_id", i, "display_name", name(i), "cohort", i <= 34 ? 14 : 13,
                            "role", role(i), "part", i <= 34 ? part(i) : null));
                }
                for (String table : List.of("projects", "project_images")) {
                    for (var row : snapshot.path("SELECT * FROM `" + table + "` ORDER BY id")) {
                        insert(db, table, JSON.convertValue(row, new TypeReference<LinkedHashMap<String, Object>>() {}));
                    }
                }
                for (int i = 1; i <= 7; i++) insert(db, "award_categories", stamped("id", i, "title", "테스트 시상 부문 " + i,
                        "description", "부하 테스트용 가상 부문 " + i, "sort_order", i - 1));
                for (int i = 1; i <= 34; i++) insert(db, "award_candidates", stamped("id", i, "name", name(i),
                        "part", i <= 2 ? role(i) : part(i)));
                for (int i = 1; i <= 800; i++) {
                    int recipient = i <= 400 ? 1 : 2 + (i - 401) % 33;
                    insert(db, "rolling_messages", stamped("id", i, "sender_member_id", recipient % 34 + 1,
                            "recipient_member_id", recipient, "body", "부하 테스트용 가상 메시지 %04d. 실제 사용자 내용이 아닙니다.".formatted(i),
                            "is_anonymous", i % 2 == 1,
                            "request_id", UUID.nameUUIDFromBytes(("likelion-loadtest-message-" + i).getBytes(StandardCharsets.UTF_8)).toString()));
                }
                db.commit();
            } catch (Exception e) { db.rollback(); throw e; }
        }
        System.out.println("Fixture transaction committed to isolated test DB only.");
    }

    /** 쓰기 실험 결과만 지운다. 시드 데이터(회원·카탈로그·메시지 1~800)는 그대로 두고, 전용 테스트 DB에서만 실행된다. */
    private static void resetWrites() throws Exception {
        try (var db = target()) {
            db.setAutoCommit(false);
            var deleted = new LinkedHashMap<String, Integer>();
            try (var s = db.createStatement()) {
                deleted.put("ballot_answers", s.executeUpdate("DELETE FROM ballot_answers"));
                deleted.put("ballots", s.executeUpdate("DELETE FROM ballots"));
                deleted.put("project_votes", s.executeUpdate("DELETE FROM project_votes"));
                deleted.put("ob_responses", s.executeUpdate("DELETE FROM ob_responses"));
                deleted.put("rolling_messages (id > 800, scale 제외)", s.executeUpdate("DELETE FROM rolling_messages WHERE id > 800 AND " + NOT_SCALE));
                db.commit();
            } catch (Exception e) { db.rollback(); throw e; }
            System.out.println("Deleted from isolated test DB: " + deleted);
            for (var table : List.of("users", "members", "award_categories", "award_candidates", "rolling_messages", "ballots", "ballot_answers"))
                System.out.println("  " + table + " = " + count(db, "SELECT COUNT(*) FROM `" + table + "`"));
            require(count(db, "SELECT COUNT(*) FROM rolling_messages WHERE " + NOT_SCALE) == 800, "Seed messages changed; reseed needed");
        }
    }

    /*
     * 데이터 증가 실험용 대량 메시지 (이슈 #25).
     * 앱이 쓰는 메시지도 id가 자동 증가하므로 id 범위로는 구분할 수 없다. 본문 앞의 표식으로 구분한다.
     * 기본 시드 800건과 쓰기 실험 결과는 건드리지 않는다.
     */
    private static final String SCALE_MARK = "SCALE-";
    private static final String IS_SCALE = "body LIKE 'SCALE-%'";
    private static final String NOT_SCALE = "body NOT LIKE 'SCALE-%'";
    private static final int SCALE_BODY_LENGTH = 300; // RollingMessage.body 최대 길이. 가장 무거운 응답을 잰다
    private static final int SCALE_BATCH = 500;

    /** 회원 1이 받은 수와 전체 메시지 수를 목표치로 맞춘다. 늘어난 만큼만 SCALE 메시지로 넣는다. 한 트랜잭션. */
    private static void scaleSeed(int member1Target, int overallTarget) throws Exception {
        try (var db = target()) {
            require(count(db, "SELECT COUNT(*) FROM rolling_messages WHERE " + IS_SCALE) == 0,
                    "Scale messages already exist; run scale-clear first. Nothing inserted.");
            long base = count(db, "SELECT COUNT(*) FROM rolling_messages");
            long baseMember1 = count(db, "SELECT COUNT(*) FROM rolling_messages WHERE recipient_member_id = 1");
            int toMember1 = Math.toIntExact(member1Target - baseMember1);
            int total = Math.toIntExact(overallTarget - base);
            require(toMember1 >= 0, "member1 target is below current " + baseMember1);
            require(total >= toMember1, "overall target too small: current " + base + " + member1 extra " + toMember1);
            String sql = "INSERT INTO rolling_messages (sender_member_id, recipient_member_id, body, is_anonymous, request_id, created_at, updated_at) VALUES ";
            var start = java.time.LocalDateTime.parse("2026-11-01T00:00:00");
            db.setAutoCommit(false);
            try {
                for (int from = 0; from < total; from += SCALE_BATCH) {
                    int size = Math.min(SCALE_BATCH, total - from);
                    try (var st = db.prepareStatement(sql + String.join(",", Collections.nCopies(size, "(?,?,?,?,?,?,?)")))) {
                        int index = 1;
                        for (int i = from; i < from + size; i++) {
                            // 회원 1에게 먼저 채우고, 나머지는 14기 회원 2~34에게 고르게 나눈다
                            int recipient = i < toMember1 ? 1 : 2 + (i - toMember1) % 33;
                            int sender = recipient == 1 ? 2 + i % 33 : recipient % 34 + 1;
                            var stamp = java.sql.Timestamp.valueOf(start.plusSeconds(i));
                            st.setInt(index++, sender);
                            st.setInt(index++, recipient);
                            st.setString(index++, scaleBody(i));
                            st.setBoolean(index++, i % 2 == 0);
                            st.setString(index++, UUID.nameUUIDFromBytes(("likelion-loadtest-scale-" + i).getBytes(StandardCharsets.UTF_8)).toString());
                            st.setTimestamp(index++, stamp);
                            st.setTimestamp(index++, stamp);
                        }
                        st.executeUpdate();
                    }
                }
                db.commit();
            } catch (Exception e) { db.rollback(); throw e; }
            analyzeMessages(db);
            System.out.println("Inserted " + total + " scale messages (" + toMember1 + " to member 1) into isolated test DB only.");
        }
        scaleStatus();
    }

    static String scaleBody(int i) {
        var body = new StringBuilder(SCALE_MARK + "%06d 부하 테스트용 대량 가상 메시지. 실제 사용자 내용이 아닙니다. ".formatted(i));
        while (body.length() < SCALE_BODY_LENGTH) body.append("가나다라마바사아자차카타파하 ");
        return body.substring(0, SCALE_BODY_LENGTH);
    }

    private static void scaleStatus() throws Exception {
        var checks = new LinkedHashMap<String, String>();
        checks.put("messages total", "SELECT COUNT(*) FROM rolling_messages");
        checks.put("scale messages", "SELECT COUNT(*) FROM rolling_messages WHERE " + IS_SCALE);
        checks.put("received by member 1", "SELECT COUNT(*) FROM rolling_messages WHERE recipient_member_id = 1");
        checks.put("max received by others", "SELECT COALESCE(MAX(c), 0) FROM (SELECT COUNT(*) c FROM rolling_messages WHERE recipient_member_id <> 1 GROUP BY recipient_member_id) x");
        checks.put("self messages", "SELECT COUNT(*) FROM rolling_messages WHERE sender_member_id = recipient_member_id");
        checks.put("duplicate requestIds", "SELECT COUNT(*) - COUNT(DISTINCT request_id) FROM rolling_messages");
        checks.put("scale bodies not 300 chars", "SELECT COUNT(*) FROM rolling_messages WHERE " + IS_SCALE + " AND CHAR_LENGTH(body) <> " + SCALE_BODY_LENGTH);
        try (var db = target()) {
            db.setReadOnly(true);
            for (var c : checks.entrySet()) System.out.println(c.getKey() + " = " + count(db, c.getValue()));
        }
    }

    private static void scaleClear() throws Exception {
        try (var db = target(); var s = db.createStatement()) {
            int deleted = s.executeUpdate("DELETE FROM rolling_messages WHERE " + IS_SCALE);
            analyzeMessages(db);
            System.out.println("Deleted " + deleted + " scale messages from isolated test DB. Seed and write-test messages kept.");
        }
        scaleStatus();
    }

    /**
     * 대량 삽입·삭제 직후에는 인덱스 통계가 낡아 옵티마이저가 받는 사람 인덱스 대신 보낸 사람 인덱스로 전체를 훑었다(10만 건, 227ms).
     * 조건마다 같은 출발점에서 재기 위해 통계를 바로 다시 계산한다. 테스트 DB에서만 실행된다.
     */
    private static void analyzeMessages(Connection db) throws Exception {
        db.setAutoCommit(true);
        try (var s = db.createStatement(); var rs = s.executeQuery("ANALYZE TABLE rolling_messages, members")) {
            while (rs.next()) require(!"error".equalsIgnoreCase(rs.getString("Msg_type")), "ANALYZE failed: " + rs.getString("Msg_text"));
        }
    }

    private static final String FAULT_TRIGGER = "loadtest_fault_answer";
    /** 장애 주입 대상: memberId가 5의 배수인 14기 회원(5·10·15·20·25·30). 이들의 7번째 답변 저장을 DB가 거절한다. */
    static final List<Integer> FAULT_MEMBERS = List.of(5, 10, 15, 20, 25, 30);

    /**
     * 롤백 검증용 장애 주입. 테스트 DB에만 트리거를 만든다.
     * 투표지와 답변 6개는 저장된 뒤 7번째 답변에서 실패하므로, 트랜잭션이 전부 되돌아가는지 볼 수 있다.
     */
    private static void faultOn() throws Exception {
        try (var db = target(); var s = db.createStatement()) {
            s.execute("DROP TRIGGER IF EXISTS " + FAULT_TRIGGER);
            s.execute("CREATE TRIGGER " + FAULT_TRIGGER + " BEFORE INSERT ON ballot_answers FOR EACH ROW "
                    + "BEGIN IF NEW.category_id = 7 AND (SELECT voter_member_id FROM ballots WHERE id = NEW.ballot_id) % 5 = 0 THEN "
                    + "SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'loadtest injected failure'; END IF; END");
        }
        System.out.println("Fault trigger ON in isolated test DB: 7th answer fails for members " + FAULT_MEMBERS);
    }

    private static void faultOff() throws Exception {
        try (var db = target(); var s = db.createStatement()) {
            s.execute("DROP TRIGGER IF EXISTS " + FAULT_TRIGGER);
            require(count(db, "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE()") == 0,
                    "Unexpected trigger remains in test DB");
        }
        System.out.println("Fault trigger OFF. No triggers remain in test DB.");
    }

    /** 쓰기 정합성: 투표(제출·답변·중복·고아·자격)와 시드 이후 추가된 롤링페이퍼 메시지. */
    private static void checkWrites() throws Exception {
        var checks = new LinkedHashMap<String, String>();
        checks.put("ballots", "SELECT COUNT(*) FROM ballots");
        checks.put("ballot_answers", "SELECT COUNT(*) FROM ballot_answers");
        checks.put("distinct voters", "SELECT COUNT(DISTINCT voter_member_id) FROM ballots");
        checks.put("ballots without exactly 7 answers",
                "SELECT COUNT(*) FROM ballots b WHERE (SELECT COUNT(*) FROM ballot_answers a WHERE a.ballot_id=b.id) <> 7");
        checks.put("answers without ballot", "SELECT COUNT(*) FROM ballot_answers a LEFT JOIN ballots b ON a.ballot_id=b.id WHERE b.id IS NULL");
        checks.put("ballots with duplicate category",
                "SELECT COUNT(*) FROM (SELECT ballot_id FROM ballot_answers GROUP BY ballot_id HAVING COUNT(DISTINCT category_id) <> COUNT(*)) x");
        checks.put("ballots by ineligible (OB) members",
                "SELECT COUNT(*) FROM ballots b JOIN members m ON m.id=b.voter_member_id WHERE m.role='OB'");
        // 롤링페이퍼: 시드(id 1~800) 이후에 추가된 메시지만 본다. scale-seed 대량 데이터는 제외한다
        checks.put("messages added", "SELECT COUNT(*) FROM rolling_messages WHERE id > 800 AND " + NOT_SCALE);
        checks.put("distinct requestIds added", "SELECT COUNT(DISTINCT request_id) FROM rolling_messages WHERE id > 800 AND " + NOT_SCALE);
        checks.put("added self messages", "SELECT COUNT(*) FROM rolling_messages WHERE id > 800 AND " + NOT_SCALE + " AND sender_member_id = recipient_member_id");
        checks.put("added messages to member 1", "SELECT COUNT(*) FROM rolling_messages WHERE id > 800 AND " + NOT_SCALE + " AND recipient_member_id = 1");
        checks.put("open transactions", "SELECT COUNT(*) FROM information_schema.innodb_trx");
        checks.put("injected fault triggers", "SELECT COUNT(*) FROM information_schema.triggers WHERE trigger_schema=DATABASE() AND trigger_name='" + FAULT_TRIGGER + "'");
        try (var db = target()) {
            db.setReadOnly(true);
            for (var c : checks.entrySet()) System.out.println(c.getKey() + " = " + count(db, c.getValue()));
        }
    }

    private static void verify() throws Exception {
        var expected = Map.ofEntries(Map.entry("users", 80), Map.entry("members", 80), Map.entry("projects", 6),
                Map.entry("project_images", 34), Map.entry("award_categories", 7), Map.entry("award_candidates", 34),
                Map.entry("rolling_messages", 800), Map.entry("ballots", 0), Map.entry("ballot_answers", 0),
                Map.entry("project_votes", 0), Map.entry("ob_responses", 0));
        try (var db = target()) {
            db.setReadOnly(true);
            for (var entry : expected.entrySet()) require(count(db, "SELECT COUNT(*) FROM `" + entry.getKey() + "`") == entry.getValue(), "Wrong count: " + entry.getKey());
            require(count(db, "SELECT COUNT(*) FROM members WHERE role <> 'OB'") == 34, "Expected 34 eligible voters");
            require(count(db, "SELECT COUNT(*) FROM users WHERE kakao_subject LIKE 'loadtest-synthetic-%'") == 80, "Non-synthetic identity found");
            require(count(db, "SELECT COUNT(*) FROM rolling_messages WHERE sender_member_id=recipient_member_id") == 0, "Self message found");
            require(count(db, "SELECT COUNT(DISTINCT request_id) FROM rolling_messages") == 800, "Duplicate requestId");
            require(count(db, "SELECT COUNT(*) FROM rolling_messages WHERE is_anonymous=0") == 400, "Expected 400 named messages");
            require(count(db, "SELECT COUNT(*) FROM information_schema.columns WHERE table_schema=DATABASE() AND column_name='event_id'") == 0, "Legacy event_id found");
        }
        var app = startApp("validate");
        var results = new ArrayList<Map<String, Object>>();
        try {
            var accounts = JSON.readTree(LOCAL.resolve("accounts.json").toFile());
            String[] paths = {"/api/members/me", "/api/members/me", "/api/projects", "/api/rolling-papers/recipients", "/api/rolling-papers/messages/me"};
            int[] indices = {0, 34, 34, 0, 0};
            var http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            for (int i = 0; i < paths.length; i++) {
                var response = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:18080" + paths[i]))
                        .timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + accounts.get(indices[i]).path("token").asText())
                        .GET().build(), HttpResponse.BodyHandlers.ofString());
                require(response.statusCode() == 200, "Read API failed: " + paths[i] + " HTTP " + response.statusCode());
                var data = JSON.readTree(response.body()).path("data");
                if (paths[i].equals("/api/projects")) require(data.size() == 6, "Project API count mismatch");
                if (paths[i].endsWith("/recipients")) require(data.size() == 33, "Recipient API count mismatch");
                if (paths[i].endsWith("/messages/me")) require(data.path("count").asInt() == 400 && data.path("messages").size() == 400, "Message API count mismatch");
                results.add(Map.of("path", paths[i], "status", 200, "role", accounts.get(indices[i]).path("role").asText()));
            }
            // 관리 포트: 지표는 인증 없이 열리고, API는 막혀야 한다.
            var metrics = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:18081/actuator/prometheus"))
                    .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.ofString());
            require(metrics.statusCode() == 200 && metrics.body().contains("hikaricp_connections")
                    && metrics.body().contains("environment=\"loadtest\""), "Metrics endpoint check failed");
            var blocked = http.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:18081/api/projects"))
                    .timeout(Duration.ofSeconds(10)).GET().build(), HttpResponse.BodyHandlers.discarding());
            require(blocked.statusCode() == 403 || blocked.statusCode() == 404, "Management port must not serve API");
            results.add(Map.of("path", "18081 /actuator/prometheus", "status", 200, "role", "none"));
        } finally { stopApp(app); }
        writeJson("verification.json", Map.of("counts", expected, "apiChecks", results,
                "note", "Schema validation and authenticated GET smoke checks only; no load test or vote submissions."));
        System.out.println("Verified: 80 members / 34 award voters / 7 categories / 34 candidates / 800 messages; 5 authenticated GETs passed.");
    }

    private static Connection target() throws Exception {
        checkContainer();
        return DriverManager.getConnection(URL, "root", credentials().get("password"));
    }

    private static void checkContainer() throws Exception {
        var command = new ProcessBuilder("docker", "inspect", CONTAINER).start();
        String output = new String(command.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        require(command.waitFor() == 0, "Dedicated Docker container not available");
        var info = JSON.readTree(output).get(0);
        var labels = info.path("Config").path("Labels");
        require(labels.path("org.likelion.purpose").asText().equals("isolated-loadtest"), "Wrong container label");
        require(labels.path("com.docker.compose.project").asText().equals("likelion-loadtest"), "Wrong Compose project");
        var ports = info.path("NetworkSettings").path("Ports").path("3306/tcp");
        require(ports.size() == 1 && ports.get(0).path("HostIp").asText().equals("127.0.0.1")
                && ports.get(0).path("HostPort").asText().equals("13306"), "Wrong test port binding");
        boolean databaseMatched = false;
        for (var env : info.path("Config").path("Env")) if (env.asText().equals("MYSQL_DATABASE=likelion_loadtest")) databaseMatched = true;
        require(databaseMatched, "Wrong database name");
    }

    /** Redis를 쓰는 실험은 테스트 컨테이너(루프백 16379)일 때만 시작한다. 장애 실험을 위해 멈춘 상태는 허용한다. */
    private static void checkRedisContainer() throws Exception {
        var command = new ProcessBuilder("docker", "inspect", REDIS_CONTAINER).start();
        String output = new String(command.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        require(command.waitFor() == 0, "Test Redis container not available: docker compose -f compose.loadtest.yml up -d --no-deps redis");
        var info = JSON.readTree(output).get(0);
        var labels = info.path("Config").path("Labels");
        require(labels.path("org.likelion.purpose").asText().equals("isolated-loadtest"), "Wrong Redis container label");
        require(labels.path("com.docker.compose.project").asText().equals("likelion-loadtest"), "Wrong Redis Compose project");
        var ports = info.path("HostConfig").path("PortBindings").path("6379/tcp");
        require(ports.size() == 1 && ports.get(0).path("HostIp").asText().equals("127.0.0.1")
                && ports.get(0).path("HostPort").asText().equals(REDIS_PORT), "Wrong Redis port binding");
    }

    private static String experimentArg(String arg) {
        if (EXPERIMENT_APP_KEYS.stream().anyMatch(arg::startsWith)) return arg;
        require(arg.contains("=") && EXPERIMENT_PREFIXES.stream().anyMatch(arg::startsWith),
                "Only --spring.datasource.hikari.*, --spring.jpa.properties.hibernate.connection.*, --spring.jpa.open-in-view, " + EXPERIMENT_APP_KEYS + " are allowed: " + arg);
        String key = arg.substring(0, arg.indexOf('=')).toLowerCase();
        require(FORBIDDEN_KEYS.stream().noneMatch(key::contains), "Connection target/credentials cannot be overridden: " + arg);
        return arg;
    }

    private static Process startApp(String ddl) throws Exception {
        checkContainer();
        Path config = LOCAL.resolve("application.properties");
        var props = properties(config);
        require(URL.equals(props.getProperty("spring.datasource.url")), "Unexpected datasource URL");
        require("".equals(props.getProperty("spring.config.import")), "Imports must be disabled");
        require("127.0.0.1".equals(props.getProperty("server.address")) && "18080".equals(props.getProperty("server.port")), "Unexpected HTTP bind");
        require("127.0.0.1".equals(props.getProperty("management.server.address")) && "18081".equals(props.getProperty("management.server.port")),
                "Unexpected management bind; rerun prepare");
        require("127.0.0.1".equals(props.getProperty("spring.data.redis.host")) && REDIS_PORT.equals(props.getProperty("spring.data.redis.port"))
                && "likelion14:loadtest".equals(props.getProperty("app.cache.redis.key-prefix")), "Unexpected Redis target; rerun prepare");
        if (EXPERIMENT_ARGS.stream().anyMatch(arg -> arg.equals("--app.cache.auth.mode=redis") || arg.equals("--app.cache.project.enabled=true")))
            checkRedisContainer();
        try (var probe = new ServerSocket(18080, 1, InetAddress.getByName("127.0.0.1"))) { /* reject occupied port */ }
        try (var probe = new ServerSocket(18081, 1, InetAddress.getByName("127.0.0.1"))) { /* reject occupied port */ }
        List<Path> jars;
        try (var files = Files.list(ROOT.resolve("build/libs"))) {
            jars = files.filter(p -> p.toString().endsWith(".jar") && !p.toString().endsWith("-plain.jar")).toList();
        }
        require(jars.size() == 1, "Build exactly one bootJar");
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin/java").toString(), "-jar", jars.get(0).toString(),
                "--spring.config.location=" + config.toUri(), "--spring.jpa.hibernate.ddl-auto=" + ddl);
        builder.command().addAll(EXPERIMENT_ARGS);
        builder.environment().keySet().removeIf(key -> !Set.of("PATH", "HOME", "JAVA_HOME", "LANG", "TMPDIR").contains(key));
        write("app.log", "");
        var process = builder.redirectErrorStream(true).redirectOutput(LOCAL.resolve("app.log").toFile()).start();
        try {
            for (int i = 0; i < 120; i++) {
                require(process.isAlive(), "App exited; inspect .local/loadtest/app.log");
                String log = Files.readString(LOCAL.resolve("app.log"));
                if (log.contains("Started Likelion14thApplication")) {
                    require(!log.contains("Error executing DDL") && !log.contains("GenerationTarget encountered exception"), "DDL error; see private app.log");
                    return process;
                }
                Thread.sleep(500);
            }
            throw new IllegalStateException("App startup timeout");
        } catch (Exception e) { stopApp(process); throw e; }
    }

    private static void stopApp(Process app) {
        app.destroy();
        try { if (!app.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) app.destroyForcibly(); }
        catch (InterruptedException e) { app.destroyForcibly(); Thread.currentThread().interrupt(); }
    }

    private static Properties properties(Path path) throws Exception {
        var props = new Properties();
        try (var reader = Files.newBufferedReader(path)) { props.load(reader); }
        return props;
    }

    private static Map<String, String> credentials() throws Exception {
        return JSON.readValue(LOCAL.resolve("credentials.json").toFile(), new TypeReference<>() {});
    }

    private static List<Map<String, String>> rows(Connection db, String query) throws Exception {
        var rows = new ArrayList<Map<String, String>>();
        try (var s = db.createStatement(); var rs = s.executeQuery(query)) {
            while (rs.next()) {
                var row = new LinkedHashMap<String, String>();
                for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) row.put(rs.getMetaData().getColumnLabel(i), rs.getString(i));
                rows.add(row);
            }
        }
        return rows;
    }

    private static long count(Connection db, String query) throws Exception {
        try (var s = db.createStatement(); var rs = s.executeQuery(query)) { rs.next(); return rs.getLong(1); }
    }

    private static void insert(Connection db, String table, Map<String, Object> values) throws Exception {
        require(TABLES.contains(table), "Unknown table");
        for (String column : values.keySet()) require(column.matches("[a-z_]+"), "Invalid column");
        String columns = String.join(",", values.keySet().stream().map(c -> "`" + c + "`").toList());
        String placeholders = String.join(",", Collections.nCopies(values.size(), "?"));
        try (var statement = db.prepareStatement("INSERT INTO `" + table + "` (" + columns + ") VALUES (" + placeholders + ")")) {
            int index = 1;
            for (var value : values.values()) statement.setObject(index++, value);
            statement.executeUpdate();
        }
    }

    private static Map<String, Object> stamped(Object... pairs) {
        var row = new LinkedHashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) row.put((String) pairs[i], pairs[i + 1]);
        row.put("created_at", STAMP); row.put("updated_at", STAMP);
        return row;
    }

    private static String role(int id) {
        if (id > 34) return "OB";
        return switch (id) { case 1 -> "REP"; case 2 -> "VICE_REP"; case 3 -> "LEAD"; case 4 -> "STAFF"; default -> "MEMBER"; };
    }
    private static String part(int id) { return List.of("BACKEND", "FRONTEND", "PLAN", "DESIGN").get((id - 1) % 4); }
    private static String name(int id) { return "테스트회원%03d".formatted(id); }
    private static void require(boolean ok, String message) { if (!ok) throw new IllegalStateException(message); }
    private static void writeJson(String name, Object data) throws Exception { write(name, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(data) + "\n"); }
    private static void write(String name, String content) throws Exception {
        Path path = LOCAL.resolve(name);
        if (!Files.exists(path)) Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        Files.writeString(path, content);
    }
}
