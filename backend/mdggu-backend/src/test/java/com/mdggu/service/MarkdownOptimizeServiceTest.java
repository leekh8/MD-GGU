package com.mdggu.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

@DisplayName("MarkdownOptimizeService 단위 테스트")
class MarkdownOptimizeServiceTest {

    final MarkdownOptimizeService service = new MarkdownOptimizeService();

    @Test
    @DisplayName("링크를 참고링크로 뽑는다")
    void extractsRefs() {
        List<String> refs = service.extractRefs("see [Spring](https://spring.io) and [Docs](https://example.com/a)");
        assertThat(refs).containsExactly("[1] Spring - https://spring.io", "[2] Docs - https://example.com/a");
    }

    @Test
    @DisplayName("키워드로 이모지를 고른다")
    void suggestsEmojis() {
        assertThat(service.suggestEmojis("배포 중 에러가 났다")).contains("🐛", "🚀");
        assertThat(service.suggestEmojis("zzz")).containsExactly("📝");
    }

    @Test
    @DisplayName("닫히지 않은 [ 가 수만 개여도 바로 끝난다 (전에는 입력 길이의 제곱으로 돌았다)")
    void pathologicalInputFinishesQuickly() {
        String brackets = "[".repeat(100_000);
        String unclosed = "[a](" .repeat(25_000);
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> {
            Map<String, Object> r1 = service.optimize(brackets);
            Map<String, Object> r2 = service.optimize(unclosed);
            assertThat(r1).containsKeys("summary", "emojis", "refs");
            assertThat(r2).containsKeys("summary", "emojis", "refs");
        });
    }
}
