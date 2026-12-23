package com.mdggu.controller.dto;

import jakarta.validation.constraints.Size;

/**
 * 내 정보 수정. 바꿀 칸만 보낸다.
 *
 * @param username        새 닉네임. 비우면 그대로 둔다
 * @param email           이메일은 바꿀 수 없다. 보내면 지금 값과 같아야 한다
 * @param newPassword     새 비밀번호. 비우면 그대로 둔다
 * @param currentPassword newPassword 를 보낼 때 필수
 */
public record UpdateProfileRequest(
        @Size(max = 20) String username,
        @Size(max = 254) String email,
        @Size(max = 256) String newPassword,
        @Size(max = 256) String currentPassword) {
}
