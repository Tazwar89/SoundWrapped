package com.soundwrapped.history;

import com.soundwrapped.auth.*;
import com.soundwrapped.soundcloud.SoundCloudClient;
import java.time.Instant;
import java.util.*;
import org.slf4j.*;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class HistoryPoller {
	private static final Logger log = LoggerFactory.getLogger(HistoryPoller.class);
	private final AccountRepository accounts;
	private final PlayRepository plays;
	private final AuthService auth;
	private final SoundCloudClient soundCloud;

	public HistoryPoller(AccountRepository accounts, PlayRepository plays, AuthService auth,
			SoundCloudClient soundCloud) {
		this.accounts = accounts;
		this.plays = plays;
		this.auth = auth;
		this.soundCloud = soundCloud;
	}

	@Scheduled(fixedDelayString = "PT15M", initialDelayString = "PT1M")
	public void pollAll() {
		for (Account account : accounts.findAll()) {
			try {
				poll(account);
			}

            catch (Exception e) {
				log.warn("Poll failed: {}", e.getClass().getSimpleName());
			}
		}
	}

	private void poll(Account account) {
		List<String> now = new ArrayList<>();
		soundCloud.recentlyPlayed(auth.accessToken(account.urn))
				.forEach(t -> now.add(t.path("urn").asText()));
		// The first poll only sets a baseline: we don't know when those were played
		if (account.lastSnapshot != null) {
			Instant seen = Instant.now();

            for (String urn : PlayDiff.newPlays(List.of(account.lastSnapshot.split(",")), now)) {
				Play play = new Play();
				play.accountUrn = account.urn;
				play.trackUrn = urn;
				play.observedAt = seen;
				plays.save(play);
			}

			if (now.isEmpty())
				return;
		}

        accounts.saveSnapshot(account.urn, String.join(",", now));
	}
}