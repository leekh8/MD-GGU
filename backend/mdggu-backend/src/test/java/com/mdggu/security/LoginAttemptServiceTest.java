package com.mdggu.security;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.*;

@DisplayName("LoginAttemptService 단위 테스트")
class LoginAttemptServiceTest {

    /** 테스트가 시간을 앞으로 돌릴 수 있는 시계 */
    static final class MutableClock extends Clock {
        Instant now = Instant.parse("2026-01-01T00:00:00Z");

        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
        void advance(Duration d) { now = now.plus(d); }
    }

    final MutableClock clock = new MutableClock();
    final LoginAttemptService service = new LoginAttemptService(3, Duration.ofMinutes(15), clock);

    @Test
    @DisplayName("정한 횟수만큼 틀리면 막고, 시간이 지나면 푼다")
    void blocksAfterMaxFailuresAndUnblocksLater() {
        service.recordFailure("a@example.com");
        service.recordFailure("a@example.com");
        assertThat(service.blockedFor("a@example.com")).isEmpty();

        service.recordFailure("a@example.com");
        assertThat(service.blockedFor("a@example.com")).contains(Duration.ofMinutes(15));

        clock.advance(Duration.ofMinutes(10));
        assertThat(service.blockedFor("a@example.com")).contains(Duration.ofMinutes(5));

        clock.advance(Duration.ofMinutes(5));
        assertThat(service.blockedFor("a@example.com")).isEmpty();
    }

    @Test
    @DisplayName("대소문자와 앞뒤 공백이 달라도 같은 계정으로 센다")
    void keyIsCaseInsensitive() {
        service.recordFailure("A@Example.com");
        service.recordFailure(" a@example.com ");
        service.recordFailure("a@EXAMPLE.COM");
        assertThat(service.blockedFor("a@example.com")).isPresent();
    }

    @Test
    @DisplayName("성공하면 기록을 지운다. 다른 계정에는 영향이 없다")
    void successResets() {
        service.recordFailure("a@example.com");
        service.recordFailure("a@example.com");
        service.recordSuccess("a@example.com");
        service.recordFailure("a@example.com");
        assertThat(service.blockedFor("a@example.com")).isEmpty();
        assertThat(service.blockedFor("b@example.com")).isEmpty();
    }

    @Test
    @DisplayName("기록 칸 수에 상한이 있다")
    void tableIsBounded() {
        for (int i = 0; i < LoginAttemptService.MAX_TRACKED_KEYS + 100; i++) {
            service.recordFailure("user" + i + "@example.com");
        }
        assertThat(service.trackedKeys()).isLessThanOrEqualTo(LoginAttemptService.MAX_TRACKED_KEYS);

        // 창이 지나면 빈 칸을 치우고 새 계정을 다시 센다
        clock.advance(Duration.ofMinutes(16));
        service.recordFailure("new@example.com");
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
