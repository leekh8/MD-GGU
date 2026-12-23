// 사용자 관련 비즈니스 로직
package com.mdggu.service;

import com.mdggu.controller.dto.UpdateProfileRequest;
import com.mdggu.model.User;
import com.mdggu.model.UserRole;
import com.mdggu.repository.DocumentRepository;
import com.mdggu.repository.UserRepository;
import com.mdggu.security.LoginAttemptService;
import com.mdggu.security.TooManyAttemptsException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

@Service
public class UserService {
    private static final Logger log = LoggerFactory.getLogger(UserService.class);

    /** BCrypt 는 72바이트까지만 쓴다. 그 뒤는 잘려서 다른 비밀번호가 같은 해시가 된다 */
    public static final int MAX_PASSWORD_BYTES = 72;
    public static final int MIN_PASSWORD_CHARS = 8;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private DocumentRepository documentRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private LoginAttemptService loginAttempts;

    public User registerNewUser(String email, String password) {
        if (checkIfUserExist(email)) {
            throw new InvalidRequestException("Email is already taken!");
        }
        validateNewPassword(password);
        User user = new User();
        user.setEmail(email);
        user.setPassword(passwordEncoder.encode(password));
        user.setRole(UserRole.USER);
        user.setUsername(generateUsername(email));

        log.info("New user registered");
        return userRepository.save(user);
    }

    public boolean checkIfUserExist(String email) {
        return userRepository.findByEmail(email) != null;
    }

    public static boolean exceedsBcryptLimit(String password) {
        return password != null && password.getBytes(StandardCharsets.UTF_8).length > MAX_PASSWORD_BYTES;
    }

    private void validateNewPassword(String password) {
        if (password == null || password.isBlank()) {
            throw new InvalidRequestException("Password must not be blank");
        }
        if (password.length() < MIN_PASSWORD_CHARS) {
            throw new InvalidRequestException("Password must be at least 8 characters long");
        }
        if (exceedsBcryptLimit(password)) {
            throw new InvalidRequestException("Password must be at most 72 bytes");
        }
    }

    private String generateUsername(String email) {
        String baseUsername = email.split("@")[0].replaceAll("[^a-zA-Z0-9._-]", "");
        if (baseUsername.length() < 2) {
            baseUsername = "user";
        }
        if (baseUsername.length() > 16) {
            baseUsername = baseUsername.substring(0, 16);
        }

        String username = baseUsername;
        int count = 1;
        while (userRepository.findByUsername(username) != null) {
            username = baseUsername + count;
            count++;
        }
        return username;
    }

    /** 로그인한 사용자. 없으면 AuthenticationCredentialsNotFoundException(401) */
    public User getCurrentUser() {
        String email = getEmailFromSecurityContext();
        if (email == null) {
            throw new AuthenticationCredentialsNotFoundException("User is not authenticated");
        }
        User user = userRepository.findByEmail(email);
        if (user == null) {
            throw new AuthenticationCredentialsNotFoundException("User no longer exists");
        }
        return user;
    }

    @Transactional
    public User updateCurrentUser(UpdateProfileRequest request) {
        User currentUser = getCurrentUser();

        // 이메일은 문서 소유자 값과 토큰 subject 로 쓰인다. 바꾸면 문서가 주인을 잃고,
        // 옛 이메일로 새로 가입한 사람이 그 문서를 보게 된다. 그래서 바꾸지 않는다.
        String newEmail = request.email();
        if (newEmail != null && !newEmail.isBlank() && !newEmail.equals(currentUser.getEmail())) {
            throw new InvalidRequestException("Email cannot be changed");
        }

        String newUsername = request.username();
        if (newUsername != null && !newUsername.isBlank() && !newUsername.equals(currentUser.getUsername())) {
            if (newUsername.length() < 2 || newUsername.length() > 20) {
                throw new InvalidRequestException("Username must be between 2 and 20 characters long");
            }
            if (!newUsername.matches("^[a-zA-Z0-9._-]+$")) {
                throw new InvalidRequestException("Username can only contain alphanumeric characters and '.', '_', '-'");
            }
            if (userRepository.findByUsername(newUsername) != null) {
                throw new InvalidRequestException("Username is already taken!");
            }
            currentUser.setUsername(newUsername);
        }

        // 비밀번호는 값이 있을 때만 바꾼다. 바꿀 때는 지금 비밀번호를 같이 받는다.
        // Access 토큰만 훔친 쪽이 비밀번호를 바꿔 계정을 가져가지 못하게 한다.
        String newPassword = request.newPassword();
        if (newPassword != null && !newPassword.isEmpty()) {
            requireCurrentPassword(currentUser, request.currentPassword());
            validateNewPassword(newPassword);
            currentUser.setPassword(passwordEncoder.encode(newPassword));
            // 다른 곳에 남은 토큰(훔친 것 포함)을 더는 받지 않는다. 이 요청을 보낸 쪽도
            // 다시 로그인한다
            currentUser.bumpTokenVersion();
        }

        return userRepository.save(currentUser);
    }

    /** 탈퇴. 지금 비밀번호를 확인하고, 그 사용자의 문서도 같이 지운다 */
    @Transactional
    public void deleteCurrentUser(String currentPassword) {
        User currentUser = getCurrentUser();
        requireCurrentPassword(currentUser, currentPassword);
        documentRepository.deleteAllByUsername(currentUser.getEmail());
        userRepository.delete(currentUser);
        log.info("User account deleted: id={}", currentUser.getId());
    }

    /**
     * 지금 비밀번호 확인. 로그인과 같은 시도 제한을 쓴다. 안 그러면 Access 토큰만 가진
     * 쪽이 이 길로 비밀번호를 무제한 맞혀 볼 수 있다.
     */
    private void requireCurrentPassword(User user, String currentPassword) {
        if (currentPassword == null || currentPassword.isEmpty()) {
            throw new InvalidRequestException("Current password is required");
        }
        loginAttempts.tryAcquire(user.getEmail()).ifPresent(wait -> {
            throw new TooManyAttemptsException(wait);
        });
        if (exceedsBcryptLimit(currentPassword) || !passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new InvalidRequestException("Current password is incorrect");
        }
        loginAttempts.recordSuccess(user.getEmail());
    }

    private String getEmailFromSecurityContext() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return null;
        }
        return authentication.getName();
    }
}
