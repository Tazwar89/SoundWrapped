package com.soundwrapped.auth;

import com.soundwrapped.soundcloud.SoundCloudClient;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {
	private record Pending(String verifier, String challenge, Instant expires) {}
	private record Code(String urn, String challenge, Instant expires) {}

	// In memory: fine for a single server instance
	private final Map<String, Pending> pending = new ConcurrentHashMap<>();
	private final Map<String, Code> codes = new ConcurrentHashMap<>();
	private final SecureRandom random = new SecureRandom();
	private final SoundCloudClient soundCloud;
	private final AccountRepository accounts;
	private final AppSessionRepository sessions;

	public AuthService(SoundCloudClient soundCloud, AccountRepository accounts, AppSessionRepository sessions) {
		this.soundCloud = soundCloud;
		this.accounts = accounts;
		this.sessions = sessions;
	}

	public String loginUrl(String browserChallenge) {
		pending.values().removeIf(p -> p.expires().isBefore(Instant.now()));
		String state = random(), verifier = random();
		pending.put(state, new Pending(verifier, browserChallenge, Instant.now().plusSeconds(600)));

		return soundCloud.authorizeUrl(state, sha256(verifier));
	}

	public String callback(String code, String state) {
		Pending p = pending.remove(state);

		if (p == null || p.expires().isBefore(Instant.now()))
            throw unauthorized();

		var tokens = soundCloud.exchange(code, p.verifier());
		var me = soundCloud.me(tokens.access_token());
		String urn = me.path("urn").asText();
		Account account = accounts.findById(urn).orElseGet(Account::new);
		account.urn = urn;
		account.username = me.path("username").asText();
		account.avatarUrl = me.path("avatar_url").asText("");
		store(account, tokens);
		String oneTime = random();
		codes.put(sha256(oneTime), new Code(urn, p.challenge(), Instant.now().plusSeconds(60)));

		return oneTime;
	}

	public String exchange(String code, String nonce) {
		Code c = codes.remove(sha256(code));

		if (c == null || c.expires().isBefore(Instant.now()) || !sha256(nonce).equals(c.challenge()))
			throw unauthorized();

        String token = random();
		AppSession session = new AppSession();
		session.tokenHash = sha256(token);
		session.accountUrn = c.urn();
		session.expiresAt = Instant.now().plusSeconds(30L * 24 * 3600);
		sessions.save(session);

		return token;
	}

	public Optional<String> authenticate(String token) {
		return sessions.findById(sha256(token))
				.filter(s -> s.expiresAt.isAfter(Instant.now()))
				.map(s -> s.accountUrn);
	}

	public void logout(String token) {
		sessions.deleteById(sha256(token));
	}

	/** synchronized because SoundCloud refresh tokens are single-use. */
	public synchronized String accessToken(String urn) {
		Account account = accounts.findById(urn).orElseThrow(AuthService::unauthorized);

		if (account.expiresAt.isBefore(Instant.now().plusSeconds(60)))
			store(account, soundCloud.refresh(account.refreshToken));

        return account.accessToken;
	}

	private void store(Account account, SoundCloudClient.Tokens tokens) {
		account.accessToken = tokens.access_token();
		account.refreshToken = tokens.refresh_token();
		account.expiresAt = Instant.now().plusSeconds(tokens.expires_in());
		accounts.save(account);
	}

	private String random() {
		byte[] bytes = new byte[32];
		random.nextBytes(bytes);

        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	private static String sha256(String text) {
		try {
			byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
			return Base64.getUrlEncoder().withoutPadding().encodeToString(hash);
		}

        catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException(e);
		}
	}

	private static ResponseStatusException unauthorized() {
		return new ResponseStatusException(HttpStatus.UNAUTHORIZED);
	}
}