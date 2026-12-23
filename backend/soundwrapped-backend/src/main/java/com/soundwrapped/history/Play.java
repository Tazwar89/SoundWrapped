package com.soundwrapped.history;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "plays", indexes = @Index(columnList = "accountUrn,observedAt"))
public class Play {
	@Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
	public String accountUrn;
	public String trackUrn;
	public Instant observedAt;
}