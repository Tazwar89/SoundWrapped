package com.soundwrapped.history;

import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

public interface PlayRepository extends JpaRepository<Play, Long> {
	@Query("select p.trackUrn, count(p) from Play p where p.accountUrn = :urn "
			+ "and p.observedAt >= :from group by p.trackUrn order by count(p) desc")
	List<Object[]> countByTrack(@Param("urn") String urn, @Param("from") Instant from);

	Optional<Play> findFirstByAccountUrnOrderByObservedAtAsc(String accountUrn);

	@Transactional
	void deleteByAccountUrn(String accountUrn);
}