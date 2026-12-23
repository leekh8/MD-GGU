package com.mdggu.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Authorization: Bearer 헤더의 Access 토큰으로 인증한다.
 *
 * <p>스프링 빈(@Component)으로 두지 않는다. 빈이면 서블릿 필터로 한 번 더 등록되고,
 * SecurityConfig 가 {@code new} 로 만든 쪽은 필드 주입을 못 받는다.
 *
 * <p>권한은 토큰이 아니라 DB 에서 읽는다. 탈퇴한 계정이나 권한이 바뀐 계정이 남은
 * 토큰 수명 동안 예전 권한으로 다니지 못하게 하려는 것이다.
 */
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(JwtAuthenticationFilter.class);

    private final TokenProvider tokenProvider;
    private final UserDetailsService userDetailsService;

    public JwtAuthenticationFilter(TokenProvider tokenProvider, UserDetailsService userDetailsService) {
        this.tokenProvider = tokenProvider;
        this.userDetailsService = userDetailsService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {

        String authHeader = request.getHeader("Authorization");
        if (authHeader != null && authHeader.startsWith("Bearer ")
                && SecurityContextHolder.getContext().getAuthentication() == null) {
            String token = authHeader.substring(7).trim();
            tokenProvider.getValidClaims(token, TokenProvider.ACCESS).ifPresent(claims -> {
                try {
                    UserDetails userDetails = userDetailsService.loadUserByUsername(claims.subject());
                    if (!tokenProvider.matchesUser(claims, userDetails)) {
                        log.debug("JWT belongs to an older account or token version");
                        return;
                    }
                    UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                            userDetails, null, userDetails.getAuthorities());
                    authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                } catch (UsernameNotFoundException e) {
                    log.debug("JWT subject no longer exists");
                }
            });
        }

        filterChain.doFilter(request, response);
    }
}
