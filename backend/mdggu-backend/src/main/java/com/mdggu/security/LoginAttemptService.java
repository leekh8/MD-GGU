package com.mdggu.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 계정(이메일) 단위 비밀번호 시도 제한. 로그인과, 로그인한 뒤의 "지금 비밀번호 확인"
 * (비밀번호 변경, 탈퇴)이 같은 칸을 쓴다.
 *
 * <p>시도는 비밀번호를 확인하기 <b>전에</b> 센다({@link #tryAcquire}). 확인 뒤에 세면
 * 동시에 보낸 요청이 모두 검사를 통과한다. 성공하면 {@link #recordSuccess} 로 지운다.
 * {@code maxAttempts} 번 시도가 실패로 남으면 첫 시도부터 {@code lockDuration} 이 지날
 * 때까지 429 로 막는다.
 *
 * <p>IP 단위로 세지 않는 이유: Render 같은 프록시 뒤에서는 원격 주소가 프록시 주소라
 * 모든 사용자가 한 칸에 묶인다. X-Forwarded-For 는 클라이언트가 꾸밀 수 있다.
 * 그 대가로 남이 내 이메일로 일부러 틀리면 나도 잠시 막힌다(기본 15분).
 *
 * <p>메모리에만 둔다. 인스턴스가 여러 대면 각자 센다. 다시 뜨면 기록이 사라진다.
 */
@Component
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);
    /** 칸 하나가 수백 바이트라 10만 칸이면 수십 MB 다. 넘으면 만료된 칸을 치운다 */
    static final int MAX_TRACKED_KEYS = 100_000;
    static final Duration PURGE_INTERVAL = Duration.ofSeconds(10);

    private record Attempts(int count, Instant windowStart) {}

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final int maxAttempts;
    private final Duration lockDuration;
    private final Clock clock;
    private volatile Instant lastPurge = Instant.EPOCH;

    @Autowired
    public LoginAttemptService(@Value("${auth.login.max-failures:5}") int maxAttempts,
                               @Value("${auth.login.lock-duration:15m}") Duration lockDuration) {
        this(maxAttempts, lockDuration, Clock.systemUTC());
    }

    LoginAttemptService(int maxAttempts, Duration lockDuration, Clock clock) {
        if (maxAttempts < 1) {
            throw new IllegalStateException("auth.login.max-failures must be at least 1");
        }
        if (lockDuration.isNegative() || lockDuration.isZero()) {
            throw new IllegalStateException("auth.login.lock-duration must be positive");
        }
        this.maxAttempts = maxAttempts;
        this.lockDuration = lockDuration;
        this.clock = clock;
    }

    /**
     * 시도 하나를 센다. 이미 막혀 있으면 세지 않고 남은 시간을 돌려준다.
     * 빈 값이면 비밀번호를 확인해도 된다.
     */
    public Optional<Duration> tryAcquire(String email) {
        String key = key(email);
        Instant now = clock.instant();
        if (!attempts.containsKey(key) && attempts.size() >= MAX_TRACKED_KEYS) {
            purgeExpired(now);
            if (attempts.size() >= MAX_TRACKED_KEYS) {
                // 🛑 메모리를 지키려고 새 이메일은 세지 않는다(fail-open). 이미 세던 계정은
                //    계속 센다. 15분 안에 서로 다른 이메일 10만 개를 쏟아야 이 자리에 온다.
                return Optional.empty();
            }
        }
        AtomicReference<Duration> blocked = new AtomicReference<>();
        attempts.compute(key, (k, a) -> {
            if (a == null || isExpired(a, now)) {
                return new Attempts(1, now);
            }
            if (a.count() >= maxAttempts) {
                blocked.set(Duration.between(now, a.windowStart().plus(lockDuration)));
                return a;
            }
            return new Attempts(a.count() + 1, a.windowStart());
        });
        return Optional.ofNullable(blocked.get());
    }

    /** 맞혔다. 그 계정의 기록을 지운다 */
    public void recordSuccess(String email) {
        attempts.remove(key(email));
    }

    int trackedKeys() {
        return attempts.size();
    }

    private boolean isExpired(Attempts a, Instant now) {
        return !now.isBefore(a.windowStart().plus(lockDuration));
    }

    private void purgeExpired(Instant now) {
        // 가득 찬 동안 새 이메일마다 전체를 훑지 않게 간격을 둔다
        if (now.isBefore(lastPurge.plus(PURGE_INTERVAL))) {
            return;
        }
        lastPurge = now;
        attempts.entrySet().removeIf(e -> isExpired(e.getValue(), now));
        if (attempts.size() >= MAX_TRACKED_KEYS) {
            log.warn("Login attempt table still has {} keys after purge", attempts.size());
        }
    }

    private static String key(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
