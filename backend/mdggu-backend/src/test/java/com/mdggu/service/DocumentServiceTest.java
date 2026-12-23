package com.mdggu.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

@DisplayName("DocumentService 칸 맞춤")
class DocumentServiceTest {

    @Test
    @DisplayName("긴 참고링크는 글자 쪽을 줄이고 주소는 그대로 둔다. 주소만으로 넘치면 뺀다")
    void fitRefsKeepsUrlsIntact() {
        String url = "https://example.com/" + "a".repeat(100);
        String longText = "[1] " + "t".repeat(300) + " - " + url;
        String tooLongUrl = "[2] x - https://example.com/" + "b".repeat(300);

        List<String> out = DocumentService.fitRefs(List.of("[0] short - https://a.b", longText, tooLongUrl));

        assertThat(out).hasSize(2);
        assertThat(out.get(0)).isEqualTo("[0] short - https://a.b");
        assertThat(out.get(1)).hasSizeLessThanOrEqualTo(DocumentService.MAX_ELEMENT_CHARS).endsWith(" - " + url);
    }

    @Test
    @DisplayName("자를 때 서로게이트 쌍(이모지)을 반으로 가르지 않는다")
    void cutKeepsSurrogatePairs() {
        String s = "ab\uD83D\uDE00cd"; // ab😀cd
        assertThat(DocumentService.cut(s, 3)).isEqualTo("ab");
        assertThat(DocumentService.cut(s, 4)).isEqualTo("ab\uD83D\uDE00");
        assertThat(DocumentService.cut(s, 10)).isEqualTo(s);
    }

    @Test
    @DisplayName("이모지 칸은 길이와 개수 상한에 맞춘다")
    void fitColumnBoundsSizeAndCount() {
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            many.add("x".repeat(300));
        }
        List<String> out = DocumentService.fitColumn(many);
        assertThat(out).hasSize(DocumentService.MAX_ELEMENTS);
        assertThat(out).allSatisfy(v -> assertThat(v).hasSizeLessThanOrEqualTo(DocumentService.MAX_ELEMENT_CHARS));
    }
}
