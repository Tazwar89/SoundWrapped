package com.soundwrapped.auth;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.transaction.annotation.Transactional;

public interface AppSessionRepository extends JpaRepository<AppSession, String> {
	@Transactional
	void deleteByAccountUrn(String accountUrn);
}