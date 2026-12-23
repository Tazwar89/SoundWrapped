package com.soundwrapped.auth;

import com.soundwrapped.history.PlayRepository;
import com.soundwrapped.soundcloud.SoundCloudClient;
import java.net.URI;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
public class AuthController {
	public record Exchange(String code, String nonce) {}

	private final AuthService auth;
	private final AccountRepository accounts;
	private final AppSessionRepository sessions;
	private final PlayRepository plays;
	private final SoundCloudClient soundCloud;
	private final String frontendUrl;

	public AuthController(AuthService auth, AccountRepository accounts, AppSessionRepository sessions,
			PlayRepository plays, SoundCloudClient soundCloud, @Value("${app.frontend-url}") String frontendUrl) {
		this.auth = auth;
		this.accounts = accounts;
		this.sessions = sessions;
		this.plays = plays;
		this.soundCloud = soundCloud;
		this.frontendUrl = frontendUrl;
	}

	@GetMapping("/api/auth/login")
	public Map<String, String> login(@RequestParam String challenge) {
		return Map.of("url", auth.loginUrl(challenge));
	}

	@GetMapping("/callback")
	public ResponseEntity<Void> callback(@RequestParam String code, @RequestParam String state) {
		// After '#', the code never reaches server logs
		String target = frontendUrl + "/#code=" + auth.callback(code, state);
		return ResponseEntity.status(302).location(URI.create(target)).build();
	}

	@PostMapping("/api/auth/exchange")
	public Map<String, String> exchange(@RequestBody Exchange body) {
		return Map.of("session", auth.exchange(body.code(), body.nonce()));
	}

	@PostMapping("/api/auth/logout")
	public void logout(@RequestHeader("Authorization") String header) {
		auth.logout(header.substring(7));
	}

	@GetMapping("/api/me")
	public Map<String, String> me(@RequestAttribute("urn") String urn) {
		Account a = accounts.findById(urn).orElseThrow();
		return Map.of("username", a.username, "profileImage", a.avatarUrl);
	}

	@DeleteMapping("/api/auth/account")
	public void delete(@RequestAttribute("urn") String urn) {
		try {
			soundCloud.disconnect(auth.accessToken(urn));
		}

		catch (Exception ignored) {
			// Delete our copy even if SoundCloud can't be reached
		}
		accounts.deleteById(urn);
		plays.deleteByAccountUrn(urn);
		sessions.deleteByAccountUrn(urn);
	}
}