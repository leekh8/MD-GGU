package com.mdggu.controller.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 문서 생성, 수정 입력. id 와 username 은 받지 않는다. 전에는 엔티티를 그대로 받아서
 * 본문에 남의 문서 id 를 넣으면 그 문서를 덮어쓰고 소유자까지 바뀌었다.
 */
public record DocumentRequest(
        @NotBlank @Size(max = 255) String title,
        @Size(max = DocumentRequest.MAX_CONTENT_CHARS) String content) {

    public static final int MAX_CONTENT_CHARS = 500_000;

    public String contentOrEmpty() {
        return content == null ? "" : content;
    }
}
