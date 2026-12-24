package com.soundwrapped.history;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "plays",
    indexes = @Index(columnList = "accountUrn,observedAt"),
    uniqueConstraints = @UniqueConstraint(name = "uk_plays_account_track_time",
        columnNames = {"account_urn", "track_urn", "observed_at"}))
public class Play {
	@Id @GeneratedValue(strategy = GenerationType.IDENTITY) public Long id;
	public String accountUrn;
	public String trackUrn;
	public Instant observedAt;
}