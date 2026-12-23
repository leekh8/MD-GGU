package com.mdggu.service;

import com.mdggu.controller.dto.UpdateProfileRequest;
import com.mdggu.model.User;
import com.mdggu.model.UserRole;
import com.mdggu.repository.DocumentRepository;
import com.mdggu.repository.UserRepository;
import com.mdggu.security.LoginAttemptService;
import com.mdggu.security.TooManyAttemptsException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.*;

@ExtendWith(MockitoExtension.class)
@DisplayName("UserService 단위 테스트")
class UserServiceTest {

    @Mock UserRepository userRepository;
    @Mock DocumentRepository documentRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock LoginAttemptService loginAttempts;
    @InjectMocks UserService userService;

    @BeforeEach
    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    private User loginAs(String email) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(email, null, List.of(new SimpleGrantedAuthority("USER"))));
        User current = new User();
        current.setId(1L);
        current.setEmail(email);
        current.setUsername("myNick");
        current.setPassword("existingHash");
        current.setRole(UserRole.USER);
        given(userRepository.findByEmail(email)).willReturn(current);
        return current;
    }

    // ── 회원가입 ────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("신규 사용자 등록 성공. 비밀번호는 해시로 저장")
    void registerNewUser_success() {
        given(userRepository.findByEmail("test@example.com")).willReturn(null);
        given(userRepository.findByUsername(anyString())).willReturn(null);
        given(passwordEncoder.encode("password123")).willReturn("encoded");
        given(userRepository.save(any(User.class))).willAnswer(inv -> inv.getArgument(0));

        User result = userService.registerNewUser("test@example.com", "password123");

        assertThat(result.getEmail()).isEqualTo("test@example.com");
        assertThat(result.getRole()).isEqualTo(UserRole.USER);
        assertThat(result.getPassword()).isEqualTo("encoded");
        assertThat(result.getUsername()).isEqualTo("test");
    }

    @Test
    @DisplayName("이메일 앞부분에 닉네임에 못 쓰는 글자가 있으면 걸러서 닉네임을 만든다")
    void registerNewUser_sanitizesGeneratedUsername() {
        given(userRepository.findByEmail(anyString())).willReturn(null);
        given(userRepository.findByUsername(anyString())).willReturn(null);
        given(passwordEncoder.encode(anyString())).willReturn("encoded");
        given(userRepository.save(any(User.class))).willAnswer(inv -> inv.getArgument(0));

        User result = userService.registerNewUser("a+b@example.com", "password123");

        assertThat(result.getUsername()).isEqualTo("ab");
    }

    @Test
    @DisplayName("이미 사용 중인 이메일로 가입 시 예외 발생")
    void registerNewUser_duplicateEmail_throws() {
        given(userRepository.findByEmail("test@example.com")).willReturn(new User());

        assertThatThrownBy(() -> userService.registerNewUser("test@example.com", "password123"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already taken");
    }

    @Test
    @DisplayName("72바이트를 넘는 비밀번호는 받지 않는다 (BCrypt 가 뒤를 자른다)")
    void registerNewUser_tooLongPassword_throws() {
        given(userRepository.findByEmail(anyString())).willReturn(null);

        assertThatThrownBy(() -> userService.registerNewUser("x@example.com", "가".repeat(25)))
                .isInstanceOf(InvalidRequestException.class);
    }

    // ── 사용자 정보 수정 ─────────────────────────────────────────────────────────

    @Test
    @DisplayName("비밀번호 칸을 비우면 기존 비밀번호 유지")
    void update_emptyPassword_keepsExisting() {
        loginAs("test@example.com");
        given(userRepository.findByUsername("newNick")).willReturn(null);
        given(userRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

        User saved = userService.updateCurrentUser(new UpdateProfileRequest("newNick", null, "", null));

        assertThat(saved.getUsername()).isEqualTo("newNick");
        assertThat(saved.getPassword()).isEqualTo("existingHash");
        then(passwordEncoder).should(never()).encode(anyString());
    }

    @Test
    @DisplayName("비밀번호를 바꿀 때 지금 비밀번호가 없거나 틀리면 거부")
    void update_passwordChange_requiresCurrentPassword() {
        loginAs("test@example.com");

        assertThatThrownBy(() -> userService.updateCurrentUser(
                new UpdateProfileRequest(null, null, "newPassword1", null)))
                .isInstanceOf(InvalidRequestException.class);

        given(passwordEncoder.matches("wrong", "existingHash")).willReturn(false);
        assertThatThrownBy(() -> userService.updateCurrentUser(
                new UpdateProfileRequest(null, null, "newPassword1", "wrong")))
                .isInstanceOf(InvalidRequestException.class);

        then(passwordEncoder).should(never()).encode(anyString());
        then(userRepository).should(never()).save(any());
    }

    @Test
    @DisplayName("지금 비밀번호가 맞으면 새 비밀번호를 해시로 저장")
    void update_passwordChange_withCurrentPassword() {
        loginAs("test@example.com");
        given(passwordEncoder.matches("oldPassword1", "existingHash")).willReturn(true);
        given(passwordEncoder.encode("newPassword1")).willReturn("newHash");
        given(userRepository.save(any())).willAnswer(inv -> inv.getArgument(0));

        User saved = userService.updateCurrentUser(new UpdateProfileRequest(null, null, "newPassword1", "oldPassword1"));

        assertThat(saved.getPassword()).isEqualTo("newHash");
        // 예전 토큰을 무효로 만든다
        assertThat(saved.getTokenVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("공백만 있는 새 비밀번호는 거부한다 (전에는 조용히 건너뛰고 성공이라 답했다)")
    void update_blankNewPassword_rejected() {
        loginAs("test@example.com");
        given(passwordEncoder.matches("oldPassword1", "existingHash")).willReturn(true);

        assertThatThrownBy(() -> userService.updateCurrentUser(
                new UpdateProfileRequest(null, null, "          ", "oldPassword1")))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("지금 비밀번호 확인도 시도 제한에 걸린다")
    void update_currentPasswordCheck_isThrottled() {
        loginAs("test@example.com");
        given(loginAttempts.tryAcquire("test@example.com")).willReturn(Optional.of(Duration.ofMinutes(3)));

        assertThatThrownBy(() -> userService.updateCurrentUser(
                new UpdateProfileRequest(null, null, "newPassword1", "oldPassword1")))
                .isInstanceOf(TooManyAttemptsException.class);
        then(passwordEncoder).should(never()).matches(anyString(), anyString());
    }

    @Test
    @DisplayName("이메일은 바꿀 수 없다 (문서 소유자 값과 토큰 subject 가 이메일이다)")
    void update_emailChange_rejected() {
        loginAs("test@example.com");

        assertThatThrownBy(() -> userService.updateCurrentUser(
                new UpdateProfileRequest(null, "other@example.com", null, null)))
                .isInstanceOf(InvalidRequestException.class);
    }

    @Test
    @DisplayName("중복 닉네임으로 수정 시 예외 발생")
    void update_duplicateUsername_throws() {
        loginAs("test@example.com");
        given(userRepository.findByUsername("takenNick")).willReturn(new User());

        assertThatThrownBy(() -> userService.updateCurrentUser(
                new UpdateProfileRequest("takenNick", "test@example.com", null, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already taken");
    }

    @Test
    @DisplayName("닉네임 형식이 틀리면 예외 발생")
    void update_invalidUsername_throws() {
        loginAs("test@example.com");

        assertThatThrownBy(() -> userService.updateCurrentUser(new UpdateProfileRequest("a", null, null, null)))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> userService.updateCurrentUser(new UpdateProfileRequest("bad nick!", null, null, null)))
                .isInstanceOf(InvalidRequestException.class);
    }

    // ── 탈퇴 ─────────────────────────────────────────────────────────────────────

    @Test
    @DisplayName("탈퇴는 지금 비밀번호를 확인하고 문서도 같이 지운다")
    void delete_requiresPasswordAndRemovesDocuments() {
        User current = loginAs("test@example.com");
        given(passwordEncoder.matches("pw-123456", "existingHash")).willReturn(true);

        userService.deleteCurrentUser("pw-123456");

        then(documentRepository).should().deleteAllByUsername("test@example.com");
        then(userRepository).should().delete(current);
    }

    @Test
    @DisplayName("탈퇴 때 비밀번호가 틀리면 아무것도 지우지 않는다")
    void delete_wrongPassword_keepsEverything() {
        loginAs("test@example.com");
        given(passwordEncoder.matches("wrong", "existingHash")).willReturn(false);

        assertThatThrownBy(() -> userService.deleteCurrentUser("wrong")).isInstanceOf(InvalidRequestException.class);

        then(documentRepository).should(never()).deleteAllByUsername(anyString());
        then(userRepository).should(never()).delete(any());
    }

    // ── 인증 미처리 ──────────────────────────────────────────────────────────────

    @Test
    @DisplayName("미인증, 익명 상태에서 getCurrentUser 호출 시 예외 발생")
    void getCurrentUser_notAuthenticated_throws() {
        assertThatThrownBy(() -> userService.getCurrentUser())
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);

        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", List.of(new SimpleGrantedAuthority("ROLE_ANONYMOUS"))));
        assertThatThrownBy(() -> userService.getCurrentUser())
                .isInstanceOf(AuthenticationCredentialsNotFoundException.class);
    }
}
