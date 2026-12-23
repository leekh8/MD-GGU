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

/**
 * 계정(이메일) 단위 로그인 실패 제한.
 *
 * <p>같은 이메일로 {@code maxFailures} 번 틀리면 첫 실패부터 {@code lockDuration} 이
 * 지날 때까지 로그인을 받지 않는다(429). 성공하면 기록을 지운다.
 *
 * <p>IP 단위로 세지 않는 이유: Render 같은 프록시 뒤에서는 원격 주소가 프록시 주소라
 * 모든 사용자가 한 칸에 묶인다. X-Forwarded-For 는 클라이언트가 꾸밀 수 있다.
 *
 * <p>메모리에만 둔다. 인스턴스가 여러 대면 각자 센다. 다시 뜨면 기록이 사라진다.
 * 칸 수에 상한을 둬서 임의 이메일을 쏟아붓는 요청으로 메모리가 차지 않게 한다.
 */
@Component
public class LoginAttemptService {

    private static final Logger log = LoggerFactory.getLogger(LoginAttemptService.class);
    static final int MAX_TRACKED_KEYS = 10_000;

    private record Attempts(int failures, Instant windowStart) {}

    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();
    private final int maxFailures;
    private final Duration lockDuration;
    private final Clock clock;

    @Autowired
    public LoginAttemptService(@Value("${auth.login.max-failures:5}") int maxFailures,
                               @Value("${auth.login.lock-duration:15m}") Duration lockDuration) {
        this(maxFailures, lockDuration, Clock.systemUTC());
    }

    LoginAttemptService(int maxFailures, Duration lockDuration, Clock clock) {
        if (maxFailures < 1) {
            throw new IllegalStateException("auth.login.max-failures must be at least 1");
        }
        if (lockDuration.isNegative() || lockDuration.isZero()) {
            throw new IllegalStateException("auth.login.lock-duration must be positive");
        }
        this.maxFailures = maxFailures;
        this.lockDuration = lockDuration;
        this.clock = clock;
    }

    /** 막혀 있으면 남은 시간을 돌려준다 */
    public Optional<Duration> blockedFor(String email) {
        String key = key(email);
        Attempts a = attempts.get(key);
        if (a == null) {
            return Optional.empty();
        }
        Instant now = clock.instant();
        Instant until = a.windowStart().plus(lockDuration);
        if (!now.isBefore(until)) {
            attempts.remove(key, a);
            return Optional.empty();
        }
        if (a.failures() >= maxFailures) {
            return Optional.of(Duration.between(now, until));
        }
        return Optional.empty();
    }

    public void recordFailure(String email) {
        String key = key(email);
        Instant now = clock.instant();
        if (!attempts.containsKey(key) && attempts.size() >= MAX_TRACKED_KEYS) {
            purgeExpired(now);
            if (attempts.size() >= MAX_TRACKED_KEYS) {
                log.warn("Login attempt table is full; not tracking a new key");
                return;
            }
        }
        attempts.compute(key, (k, a) -> {
            if (a == null || !now.isBefore(a.windowStart().plus(lockDuration))) {
                return new Attempts(1, now);
            }
            return new Attempts(a.failures() + 1, a.windowStart());
        });
    }

    public void recordSuccess(String email) {
        attempts.remove(key(email));
    }

    int trackedKeys() {
        return attempts.size();
    }

    private void purgeExpired(Instant now) {
        attempts.entrySet().removeIf(e -> !now.isBefore(e.getValue().windowStart().plus(lockDuration)));
    }

    private static String key(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }
}
