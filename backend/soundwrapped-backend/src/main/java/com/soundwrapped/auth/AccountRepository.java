package com.soundwrapped.auth;

import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface AccountRepository extends JpaRepository<Account, String> {
	// Updates one column, so the poller can't overwrite freshly refreshed tokens
	@Transactional @Modifying
	@Query("update Account a set a.lastSnapshot = :snapshot where a.urn = :urn")
	void saveSnapshot(@Param("urn") String urn, @Param("snapshot") String snapshot);
}