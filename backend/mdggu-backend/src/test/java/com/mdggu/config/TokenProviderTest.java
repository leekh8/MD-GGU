package com.mdggu.config;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.List;

import static org.assertj.core.api.Assertions.*;

@DisplayName("TokenProvider 단위 테스트")
class TokenProviderTest {

    static final String SECRET = "unit-test-secret-0123456789-abcdefghijklmnop";
    static final long ACCESS_MS = 1_800_000L;
    static final long REFRESH_MS = 604_800_000L;

    final TokenProvider provider = new TokenProvider(SECRET, ACCESS_MS, REFRESH_MS);
    final UserDetails user = new User("a@example.com", "", List.of(new SimpleGrantedAuthority("USER")));

    private Claims parse(String token) {
        return Jwts.parserBuilder()
                .setSigningKey(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .build().parseClaimsJws(token).getBody();
    }

    @Test
    @DisplayName("만료 값을 밀리초로 쓴다 (전에는 1000 을 또 곱해 30분이 약 20일이 됐다)")
    void expirationIsMilliseconds() {
        Claims access = parse(provider.generateAccessToken(user));
        Claims refresh = parse(provider.generateRefreshToken(user));

        // JWT 의 iat, exp 는 초 단위라 1초 오차를 둔다
        long accessLife = access.getExpiration().getTime() - access.getIssuedAt().getTime();
        long refreshLife = refresh.getExpiration().getTime() - refresh.getIssuedAt().getTime();
        assertThat(accessLife).isBetween(ACCESS_MS - 1000, ACCESS_MS + 1000);
        assertThat(refreshLife).isBetween(REFRESH_MS - 1000, REFRESH_MS + 1000);
    }

    @Test
    @DisplayName("Access 와 Refresh 토큰은 서로의 자리에서 받지 않는다")
    void tokenTypesAreNotInterchangeable() {
        String access = provider.generateAccessToken(user);
        String refresh = provider.generateRefreshToken(user);

        assertThat(provider.getValidSubject(access, TokenProvider.ACCESS)).contains("a@example.com");
        assertThat(provider.getValidSubject(refresh, TokenProvider.REFRESH)).contains("a@example.com");
        assertThat(provider.getValidSubject(refresh, TokenProvider.ACCESS)).isEmpty();
        assertThat(provider.getValidSubject(access, TokenProvider.REFRESH)).isEmpty();
    }

    @Test
    @DisplayName("typ 클레임이 없는 예전 토큰, 다른 키로 서명한 토큰, 만료된 토큰, 깨진 토큰은 받지 않는다")
    void rejectsInvalidTokens() {
        var key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        String legacy = Jwts.builder().setSubject("a@example.com")
                .setExpiration(new Date(System.currentTimeMillis() + 60_000)).signWith(key).compact();
        String otherKey = Jwts.builder().setSubject("a@example.com").claim("typ", "access")
                .setExpiration(new Date(System.currentTimeMillis() + 60_000))
                .signWith(Keys.hmacShaKeyFor("another-secret-0123456789-abcdefghijklmnop".getBytes(StandardCharsets.UTF_8)))
                .compact();
        String expired = Jwts.builder().setSubject("a@example.com").claim("typ", "access")
                .setExpiration(new Date(System.currentTimeMillis() - 60_000)).signWith(key).compact();

        assertThat(provider.getValidSubject(legacy, TokenProvider.ACCESS)).isEmpty();
        assertThat(provider.getValidSubject(otherKey, TokenProvider.ACCESS)).isEmpty();
        assertThat(provider.getValidSubject(expired, TokenProvider.ACCESS)).isEmpty();
        assertThat(provider.getValidSubject("not.a.jwt", TokenProvider.ACCESS)).isEmpty();
        assertThat(provider.getValidSubject("", TokenProvider.ACCESS)).isEmpty();
        assertThat(provider.getValidSubject(null, TokenProvider.ACCESS)).isEmpty();
    }

    private static CustomUserDetails account(long id, String email) {
        com.mdggu.model.User u = new com.mdggu.model.User();
        u.setId(id);
        u.setEmail(email);
        u.setPassword("hash");
        u.setRole(com.mdggu.model.UserRole.USER);
        return new CustomUserDetails(u);
    }

    @Test
    @DisplayName("토큰은 발급한 계정 id 와 토큰 판에만 맞는다 (재가입 계정, 비밀번호 변경 뒤에는 안 맞는다)")
    void tokenIsBoundToAccountIdAndVersion() {
        CustomUserDetails original = account(1L, "a@example.com");
        String token = provider.generateAccessToken(original);
        TokenProvider.TokenClaims claims = provider.getValidClaims(token, TokenProvider.ACCESS).orElseThrow();

        assertThat(provider.matchesUser(claims, original)).isTrue();
        // 탈퇴 뒤 같은 이메일로 다시 가입하면 id 가 다르다
        assertThat(provider.matchesUser(claims, account(2L, "a@example.com"))).isFalse();

        // 비밀번호를 바꾸면 판이 오른다
        com.mdggu.model.User bumped = new com.mdggu.model.User();
        bumped.setId(1L);
        bumped.setEmail("a@example.com");
        bumped.bumpTokenVersion();
        assertThat(provider.matchesUser(claims, new CustomUserDetails(bumped))).isFalse();

        // id, 판이 없는 토큰은 우리 계정과 맞추지 않는다
        String plain = provider.generateAccessToken(user);
        TokenProvider.TokenClaims plainClaims = provider.getValidClaims(plain, TokenProvider.ACCESS).orElseThrow();
        assertThat(provider.matchesUser(plainClaims, original)).isFalse();
    }

    @Test
    @DisplayName("짧은 키, 예시 키는 기동에서 막는다")
    void rejectsWeakSecrets() {
        assertThatThrownBy(() -> new TokenProvider("short", ACCESS_MS, REFRESH_MS))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TokenProvider(TokenProvider.EXAMPLE_SECRET, ACCESS_MS, REFRESH_MS))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TokenProvider(null, ACCESS_MS, REFRESH_MS))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("만료 값을 초로 적은 것 같은 값은 기동에서 막는다")
    void rejectsOutOfRangeExpirations() {
        assertThatThrownBy(() -> new TokenProvider(SECRET, 1800, REFRESH_MS))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TokenProvider(SECRET, ACCESS_MS, 604_800))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new TokenProvider(SECRET, ACCESS_MS, 604_800_000_000L))
                .isInstanceOf(IllegalStateException.class);
    }
}
