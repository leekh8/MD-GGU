package com.mdggu.controller.dto;

import com.mdggu.model.User;
import com.mdggu.model.UserRole;

/**
 * 사용자 정보 응답. 엔티티를 그대로 내보내면 비밀번호 해시가 "password" 로 나간다.
 */
public record UserResponse(Long id, String username, String email, UserRole role) {
    public static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getUsername(), user.getEmail(),
                user.getRole() == null ? UserRole.USER : user.getRole());
    }
}
