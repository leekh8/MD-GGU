package com.mdggu.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.Key;
import java.time.Duration;
import java.util.Date;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * JWT 발급과 검증.
 *
 * <p>만료 값은 README 와 application.properties.example 이 적은 대로 <b>밀리초</b>다.
 * 전에는 그 값에 1000 을 다시 곱해서 Access 30분이 약 20일, Refresh 7일이 약
 * 19년짜리 토큰이 나갔다.
 *
 * <p>토큰마다 {@code typ} 클레임(access, refresh)을 넣고 검증 때 맞춰 본다. 전에는
 * 두 토큰이 모양이 같아서 Refresh 토큰을 Bearer 로 보내도 API 가 받아 줬다.
 */
@Component
public class TokenProvider {
    private static final Logger log = LoggerFactory.getLogger(TokenProvider.class);

    public static final String TYPE_CLAIM = "typ";
    static final String USER_ID_CLAIM = "uid";
    static final String VERSION_CLAIM = "ver";
    public static final String ACCESS = "access";
    public static final String REFRESH = "refresh";

    /** application.properties.example 에 적힌 값. 이 값 그대로 띄우면 누구나 토큰을 만들 수 있다 */
    static final String EXAMPLE_SECRET = "your-very-long-secret-key-at-least-256-bits";
    static final int MIN_SECRET_BYTES = 32; // HS256 은 256bit 이상 키를 요구한다
    static final long MIN_ACCESS_MS = Duration.ofMinutes(1).toMillis();
    static final long MAX_ACCESS_MS = Duration.ofDays(1).toMillis();
    static final long MAX_REFRESH_MS = Duration.ofDays(90).toMillis();

    private final Key key;
    private final long accessTokenExpirationMs;
    private final long refreshTokenExpirationMs;

    public TokenProvider(@Value("${jwt.secret}") String secret,
                         @Value("${jwt.access-token-expiration:1800000}") long accessTokenExpirationMs,
                         @Value("${jwt.refresh-token-expiration:604800000}") long refreshTokenExpirationMs) {
        byte[] secretBytes = secret == null ? new byte[0] : secret.getBytes(StandardCharsets.UTF_8);
        if (EXAMPLE_SECRET.equals(secret)) {
            throw new IllegalStateException("jwt.secret is still the example value; set a random secret");
        }
        if (secretBytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "jwt.secret must be at least " + MIN_SECRET_BYTES + " bytes (256 bits)");
        }
        // 단위를 잘못 넣으면(초로 1800 등) 기동에서 멈춘다. 조용히 1.8초짜리 토큰이 나가는 것보다 낫다.
        if (accessTokenExpirationMs < MIN_ACCESS_MS || accessTokenExpirationMs > MAX_ACCESS_MS) {
            throw new IllegalStateException(
                    "jwt.access-token-expiration is in milliseconds and must be between "
                            + MIN_ACCESS_MS + " and " + MAX_ACCESS_MS);
        }
        if (refreshTokenExpirationMs < accessTokenExpirationMs || refreshTokenExpirationMs > MAX_REFRESH_MS) {
            throw new IllegalStateException(
                    "jwt.refresh-token-expiration is in milliseconds and must be between the access token expiration and "
                            + MAX_REFRESH_MS);
        }
        this.key = Keys.hmacShaKeyFor(secretBytes);
        this.accessTokenExpirationMs = accessTokenExpirationMs;
        this.refreshTokenExpirationMs = refreshTokenExpirationMs;
    }

    public String generateAccessToken(UserDetails userDetails) {
        return generateToken(userDetails, ACCESS, accessTokenExpirationMs);
    }

    public String generateRefreshToken(UserDetails userDetails) {
        return generateToken(userDetails, REFRESH, refreshTokenExpirationMs);
    }

    public Duration getRefreshTokenLifetime() {
        return Duration.ofMillis(refreshTokenExpirationMs);
    }

    private String generateToken(UserDetails userDetails, String type, long expirationMs) {
        long now = System.currentTimeMillis();
        Claims claims = Jwts.claims().setSubject(userDetails.getUsername());
        claims.put(TYPE_CLAIM, type);
        // 사용자 id 와 토큰 판을 싣는다. 같은 이메일로 다시 가입한 계정이나 비밀번호를
        // 바꾼 계정에 예전 토큰이 통하지 않게 하려는 것이다(matchesUser 에서 본다).
        if (userDetails instanceof CustomUserDetails cud) {
            claims.put(USER_ID_CLAIM, cud.getUserId());
            claims.put(VERSION_CLAIM, cud.getTokenVersion());
        }
        claims.put("auth", userDetails.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .collect(Collectors.joining(",")));

        return Jwts.builder()
                .setClaims(claims)
                .setIssuedAt(new Date(now))
                .setExpiration(new Date(now + expirationMs))
                .signWith(key, SignatureAlgorithm.HS256)
                .compact();
    }

    /** 검증을 통과한 토큰에서 꺼낸 값 */
    public record TokenClaims(String subject, Long userId, Integer version) {}

    /**
     * 서명, 만료, 종류가 모두 맞으면 subject(이메일)를 돌려준다. 하나라도 어긋나면 빈 값.
     */
    public Optional<String> getValidSubject(String token, String expectedType) {
        return getValidClaims(token, expectedType).map(TokenClaims::subject);
    }

    /**
     * 토큰이 DB 에서 읽은 지금 사용자와 맞는지 본다. 사용자 id 와 토큰 판이 같아야 한다.
     * 우리 쪽 UserDetails 가 아니면(테스트 대역 등) 비교할 값이 없어 통과시킨다.
     */
    public boolean matchesUser(TokenClaims claims, UserDetails userDetails) {
        if (!(userDetails instanceof CustomUserDetails cud)) {
            return true;
        }
        return claims.userId() != null
                && claims.userId().equals(cud.getUserId())
                && claims.version() != null
                && claims.version() == cud.getTokenVersion();
    }

    public Optional<TokenClaims> getValidClaims(String token, String expectedType) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(key)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            if (!expectedType.equals(claims.get(TYPE_CLAIM, String.class))) {
                log.debug("JWT rejected: expected type {}", expectedType);
                return Optional.empty();
            }
            String subject = claims.getSubject();
            if (subject == null || subject.isBlank()) {
                return Optional.empty();
            }
            Number uid = claims.get(USER_ID_CLAIM, Number.class);
            Number ver = claims.get(VERSION_CLAIM, Number.class);
            return Optional.of(new TokenClaims(subject,
                    uid == null ? null : uid.longValue(),
                    ver == null ? null : ver.intValue()));
        } catch (JwtException | IllegalArgumentException e) {
            // 토큰 내용은 로그에 남기지 않는다
            log.debug("JWT validation failed: {}", e.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public String resolveToken(HttpServletRequest request, String cookieName) {
        Cookie[] cookies = request.getCookies();
        if (cookies != null) {
            for (Cookie cookie : cookies) {
                if (cookie.getName().equals(cookieName)) {
                    return cookie.getValue();
                }
            }
        }
        return null;
    }
}
