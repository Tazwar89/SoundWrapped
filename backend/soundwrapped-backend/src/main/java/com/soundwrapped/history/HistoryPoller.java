package com.soundwrapped.history;

import com.soundwrapped.auth.*;
import com.soundwrapped.soundcloud.SoundCloudClient;
import java.time.Instant;
import java.util.*;
import org.slf4j.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class HistoryPoller {
	private static final Logger log = LoggerFactory.getLogger(HistoryPoller.class);
	private final AccountRepository accounts;
	private final PlayRepository plays;
	private final AuthService auth;
	private final SoundCloudClient soundCloud;
	private final TransactionTemplate tx;

	public HistoryPoller(AccountRepository accounts, PlayRepository plays, AuthService auth,
			SoundCloudClient soundCloud, TransactionTemplate tx) {
		this.accounts = accounts;
		this.plays = plays;
		this.auth = auth;
		this.soundCloud = soundCloud;
		this.tx = tx;
	}

	@Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT1M")
	public void pollAll() {
		for (Account account : accounts.findAll()) {
			try {
				poll(account);
			}

			catch (Exception e) {
				log.warn("Poll failed for {}: {}", account.urn, e.getClass().getSimpleName());
			}
		}
	}

	private void poll(Account account) {
		List<String> now = new ArrayList<String>();
		soundCloud.recentlyPlayed(auth.accessToken(account.urn))
				.forEach(t -> now.add(t.path("urn").asText()));

		if (now.isEmpty())
			return;

		// Capture before saving so first-poll baseline and diffing use the prior snapshot
		String previousSnapshot = account.lastSnapshot;
		String nextSnapshot = String.join(",", now);

		tx.executeWithoutResult(status -> {
			if (accounts.saveSnapshot(account.urn, nextSnapshot) == 0)
				return; // user disconnected concurrently

			// The first poll only sets a baseline: we don't know when those were played
			if (previousSnapshot == null || previousSnapshot.isBlank())
				return;

			Instant seen = Instant.now();

			for (String urn : PlayDiff.newPlays(List.of(previousSnapshot.split(",")), now)) {
				Play play = new Play();
				play.accountUrn = account.urn;
				play.trackUrn = urn;
				play.observedAt = seen;
				plays.save(play);
			}
		});
	}
}