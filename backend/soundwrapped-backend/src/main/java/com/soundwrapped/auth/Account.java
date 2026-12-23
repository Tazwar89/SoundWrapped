package com.soundwrapped.auth;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "accounts")
public class Account {
	@Id public String urn;
	public String username;
	@Column(length = 1000) public String avatarUrl;
	@Column(length = 2000) public String accessToken;
	@Column(length = 2000) public String refreshToken;
	public Instant expiresAt;
	@Column(length = 4000) public String lastSnapshot;
}