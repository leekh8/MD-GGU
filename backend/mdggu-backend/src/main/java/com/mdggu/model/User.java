package com.mdggu.model;

import jakarta.persistence.*;

@Entity
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true)
    private String username;

    @Column(nullable = false, unique = true)
    private String email;

    @Column(nullable = false)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    private UserRole role;

    /**
     * 토큰 판. 토큰에 같이 싣고, 값이 바뀌면 그 전에 나간 토큰을 받지 않는다.
     * 비밀번호를 바꾸면 올린다. 🛑 ddl-auto=update 가 칸을 더할 때 기존 행이 있으므로
     * NOT NULL 로 두지 않는다(Integer, null 은 0 으로 본다).
     */
    @Column(name = "token_version")
    private Integer tokenVersion;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPassword() {
        return passwordHash;
    }

    public void setPassword(String passwordHash) {
        this.passwordHash = passwordHash;
    }

    public UserRole getRole() {
        return role;
    }

    public void setRole(UserRole role) {
        this.role = role;
    }

    public int getTokenVersion() {
        return tokenVersion == null ? 0 : tokenVersion;
    }

    public void bumpTokenVersion() {
        this.tokenVersion = getTokenVersion() + 1;
    }

}
