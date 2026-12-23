package com.soundwrapped.auth;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "app_sessions")
public class AppSession {
	@Id public String tokenHash;
	public String accountUrn;
	public Instant expiresAt;
}