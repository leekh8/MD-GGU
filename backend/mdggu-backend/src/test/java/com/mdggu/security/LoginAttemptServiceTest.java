package com.mdggu.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.*;

@DisplayName("LoginAttemptService 단위 테스트")
class LoginAttemptServiceTest {

    /** 테스트가 시간을 앞으로 돌릴 수 있는 시계 */
    static final class MutableClock extends Clock {
        volatile Instant now = Instant.parse("2026-01-01T00:00:00Z");

        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    final MutableClock clock = new MutableClock();
    final LoginAttemptService service = new LoginAttemptService(3, Duration.ofMinutes(15), clock);

    @Test
    @DisplayName("정한 횟수만큼 시도한 뒤에는 막고, 시간이 지나면 푼다")
    void blocksAfterMaxAttemptsAndUnblocksLater() {
        assertThat(service.tryAcquire("a@example.com")).isEmpty();
        assertThat(service.tryAcquire("a@example.com")).isEmpty();
        assertThat(service.tryAcquire("a@example.com")).isEmpty();
        assertThat(service.tryAcquire("a@example.com")).contains(Duration.ofMinutes(15));

        clock.advance(Duration.ofMinutes(10));
        assertThat(service.tryAcquire("a@example.com")).contains(Duration.ofMinutes(5));

        clock.advance(Duration.ofMinutes(5));
        assertThat(service.tryAcquire("a@example.com")).isEmpty();
    }

    @Test
    @DisplayName("대소문자와 앞뒤 공백이 달라도 같은 계정으로 센다")
    void keyIsCaseInsensitive() {
        service.tryAcquire("A@Example.com");
        service.tryAcquire(" a@example.com ");
        service.tryAcquire("a@EXAMPLE.COM");
        assertThat(service.tryAcquire("a@example.com")).isPresent();
    }

    @Test
    @DisplayName("성공하면 기록을 지운다. 다른 계정에는 영향이 없다")
    void successResets() {
        service.tryAcquire("a@example.com");
        service.tryAcquire("a@example.com");
        service.recordSuccess("a@example.com");
        service.tryAcquire("a@example.com");
        service.tryAcquire("a@example.com");
        assertThat(service.tryAcquire("a@example.com")).isEmpty();
        assertThat(service.tryAcquire("b@example.com")).isEmpty();
    }

    @Test
    @DisplayName("동시에 보낸 시도도 하나씩 센다 (확인 전에 세므로 한도 이상 통과하지 못한다)")
    void concurrentAttemptsAreCounted() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Optional<Duration>>> tasks = new ArrayList<>();
            for (int i = 0; i < 50; i++) {
                tasks.add(() -> service.tryAcquire("race@example.com"));
            }
            long allowed = 0;
            for (Future<Optional<Duration>> f : pool.invokeAll(tasks)) {
                if (f.get().isEmpty()) {
                    allowed++;
                }
            }
            assertThat(allowed).isEqualTo(3);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("기록 칸 수에 상한이 있고, 창이 지나면 치우고 다시 센다")
    void tableIsBounded() {
        for (int i = 0; i < LoginAttemptService.MAX_TRACKED_KEYS + 100; i++) {
            service.tryAcquire("user" + i + "@example.com");
        }
        assertThat(service.trackedKeys()).isLessThanOrEqualTo(LoginAttemptService.MAX_TRACKED_KEYS);

        clock.advance(Duration.ofMinutes(16));
        service.tryAcquire("new@example.com");
        assertThat(service.trackedKeys()).isEqualTo(1);
    }

    @Test
    @DisplayName("잘못된 설정은 기동에서 막는다")
    void rejectsInvalidSettings() {
        assertThatThrownBy(() -> new LoginAttemptService(0, Duration.ofMinutes(1), clock))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new LoginAttemptService(5, Duration.ZERO, clock))
                .isInstanceOf(IllegalStateException.class);
    }
}
