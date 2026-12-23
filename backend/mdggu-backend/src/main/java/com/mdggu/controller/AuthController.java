// 사용자 인증 관련 API 엔드포인트
package com.mdggu.controller;

import com.mdggu.config.RefreshTokenCookie;
import com.mdggu.config.TokenProvider;
import com.mdggu.controller.dto.DeleteAccountRequest;
import com.mdggu.controller.dto.LoginRequest;
import com.mdggu.controller.dto.RegisterRequest;
import com.mdggu.controller.dto.UpdateProfileRequest;
import com.mdggu.controller.dto.UserResponse;
import com.mdggu.security.LoginAttemptService;
import com.mdggu.service.CustomUserDetailsService;
import com.mdggu.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSource;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.DisabledException;
import org.springframework.security.authentication.InternalAuthenticationServiceException;
import org.springframework.security.authentication.LockedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

@Tag(name = "Auth", description = "회원가입, 로그인, 토큰 갱신, 내 정보 관리")
@RestController
@RequestMapping("/api/v1/auth")
public class AuthController {
    private static final Logger log = LoggerFactory.getLogger(AuthController.class);

    private final CustomUserDetailsService userDetailsService;
    private final UserService userService;
    private final TokenProvider tokenProvider;
    private final AuthenticationManager authenticationManager;
    private final MessageSource messageSource;
    private final LoginAttemptService loginAttempts;
    private final RefreshTokenCookie refreshCookie;

    public AuthController(UserService userService, TokenProvider tokenProvider,
                          AuthenticationManager authenticationManager, MessageSource messageSource,
                          CustomUserDetailsService userDetailsService, LoginAttemptService loginAttempts,
                          RefreshTokenCookie refreshCookie) {
        this.userDetailsService = userDetailsService;
        this.userService = userService;
        this.tokenProvider = tokenProvider;
        this.authenticationManager = authenticationManager;
        this.messageSource = messageSource;
        this.loginAttempts = loginAttempts;
        this.refreshCookie = refreshCookie;
    }

    @Operation(summary = "Access Token 갱신", description = "HttpOnly 쿠키의 refreshToken으로 새 accessToken 발급")
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<LoginResponse>> refreshToken(HttpServletRequest request, HttpServletResponse response) {
        String refreshToken = tokenProvider.resolveToken(request, RefreshTokenCookie.NAME);
        Optional<String> subject = tokenProvider.getValidSubject(refreshToken, TokenProvider.REFRESH);
        if (subject.isEmpty()) {
            return unauthorized(response, "Invalid refresh token");
        }
        UserDetails userDetails;
        try {
            userDetails = userDetailsService.loadUserByUsername(subject.get());
        } catch (UsernameNotFoundException e) {
            return unauthorized(response, "Invalid refresh token");
        }
        String accessToken = tokenProvider.generateAccessToken(userDetails);
        return ResponseEntity.ok(new ApiResponse<>(true, "Access token refreshed successfully!",
                new LoginResponse(accessToken)));
    }

    private ResponseEntity<ApiResponse<LoginResponse>> unauthorized(HttpServletResponse response, String message) {
        clearRefreshCookie(response);
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(new ApiResponse<>(false, message));
    }

    @Operation(summary = "회원가입", description = "이메일, 비밀번호로 신규 계정 생성")
    @PostMapping("/register")
    public ResponseEntity<ApiResponse<Void>> registerUser(@Valid @RequestBody RegisterRequest request) {
        if (userService.checkIfUserExist(request.email())) {
            return ResponseEntity.badRequest().body(new ApiResponse<>(false, "Email is already taken!"));
        }
        if (UserService.exceedsBcryptLimit(request.password())) {
            return ResponseEntity.badRequest().body(new ApiResponse<>(false, "Password must be at most 72 bytes"));
        }
        userService.registerNewUser(request.email(), request.password());
        return ResponseEntity.ok(new ApiResponse<>(true, "User registered successfully!"));
    }

    @Operation(summary = "로그인", description = "성공 시 accessToken(body) + refreshToken(HttpOnly 쿠키) 발급. "
            + "같은 이메일로 연달아 틀리면 잠시 429 로 막는다")
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<?>> loginUser(@Valid @RequestBody LoginRequest request,
                                                    HttpServletResponse response) {
        Optional<Duration> blocked = loginAttempts.blockedFor(request.email());
        if (blocked.isPresent()) {
            long seconds = Math.max(1, blocked.get().toSeconds());
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .header(HttpHeaders.RETRY_AFTER, String.valueOf(seconds))
                    .body(new ApiResponse<>(false, message("tooManyLoginAttempts",
                            "Too many failed login attempts. Try again later."),
                            Map.of("retryAfterSeconds", seconds)));
        }

        // BCrypt 는 72바이트 넘는 비밀번호를 받지 않는다. 인증 시도로 넘기지 않고 실패로 센다
        if (UserService.exceedsBcryptLimit(request.password())) {
            loginAttempts.recordFailure(request.email());
            return invalidCredentials();
        }

        try {
            Authentication authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(request.email(), request.password()));
            loginAttempts.recordSuccess(request.email());

            UserDetails userDetails = authentication.getPrincipal() instanceof UserDetails ud
                    ? ud
                    : userDetailsService.loadUserByUsername(authentication.getName());

            String accessToken = tokenProvider.generateAccessToken(userDetails);
            String refreshToken = tokenProvider.generateRefreshToken(userDetails);
            ResponseCookie cookie = refreshCookie.issue(refreshToken, tokenProvider.getRefreshTokenLifetime());
            response.addHeader(HttpHeaders.SET_COOKIE, cookie.toString());

            return ResponseEntity.ok(new ApiResponse<>(true, "User logged in successfully!",
                    new LoginResponse(accessToken)));
        } catch (InternalAuthenticationServiceException e) {
            // DB 오류 같은 서버 쪽 문제. 비밀번호 실패로 세지 않는다
            throw e;
        } catch (DisabledException | LockedException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(new ApiResponse<>(false, message("accountDisabled", "Account is disabled")));
        } catch (AuthenticationException e) {
            loginAttempts.recordFailure(request.email());
            log.info("Login failed");
            return invalidCredentials();
        }
    }

    private ResponseEntity<ApiResponse<?>> invalidCredentials() {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(new ApiResponse<>(false, message("invalidEmailOrPassword", "Invalid email or password")));
    }

    /** 메시지 파일이 없을 때도 기본 문장을 돌려준다(전에는 그 자리에서 예외가 나 500 이 됐다) */
    private String message(String code, String defaultMessage) {
        return messageSource.getMessage(code, null, defaultMessage, LocaleContextHolder.getLocale());
    }

    @Operation(summary = "로그아웃", description = "refreshToken 쿠키 만료 처리")
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logoutUser(HttpServletResponse response) {
        clearRefreshCookie(response);
        return ResponseEntity.ok(new ApiResponse<>(true, "User logged out successfully!"));
    }

    private void clearRefreshCookie(HttpServletResponse response) {
        for (ResponseCookie c : refreshCookie.clear()) {
            response.addHeader(HttpHeaders.SET_COOKIE, c.toString());
        }
    }

    @Operation(summary = "내 정보")
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<UserResponse>> getMyInfo() {
        return ResponseEntity.ok(new ApiResponse<>(true, "User info fetched successfully",
                UserResponse.from(userService.getCurrentUser())));
    }

    @Operation(summary = "내 정보 수정", description = "닉네임, 비밀번호 변경. 비밀번호를 바꿀 때는 currentPassword 필수. 이메일은 못 바꾼다")
    @PutMapping("/me")
    public ResponseEntity<ApiResponse<UserResponse>> updateMyInfo(@Valid @RequestBody UpdateProfileRequest request) {
        UserResponse updated = UserResponse.from(userService.updateCurrentUser(request));
        return ResponseEntity.ok(new ApiResponse<>(true, "User info updated successfully!", updated));
    }

    @Operation(summary = "회원 탈퇴", description = "currentPassword 확인 후 계정과 문서를 지운다")
    @DeleteMapping("/me")
    public ResponseEntity<ApiResponse<Void>> deleteMyAccount(@Valid @RequestBody DeleteAccountRequest request,
                                                             HttpServletResponse response) {
        userService.deleteCurrentUser(request.currentPassword());
        clearRefreshCookie(response);
        return ResponseEntity.ok(new ApiResponse<>(true, "User deleted successfully!"));
    }
}
