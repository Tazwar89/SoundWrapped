package com.soundwrapped.soundcloud;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

@Component
public class SoundCloudClient {
	public record Tokens(String access_token, String refresh_token, int expires_in) {}

	private static final String API = "https://api.soundcloud.com";
	private final RestClient http = RestClient.create();
	private final String clientId, clientSecret, redirectUri;

	public SoundCloudClient(@Value("${soundcloud.client-id}") String clientId,
			@Value("${soundcloud.client-secret}") String clientSecret,
			@Value("${soundcloud.redirect-uri}") String redirectUri) {
		this.clientId = clientId;
		this.clientSecret = clientSecret;
		this.redirectUri = redirectUri;
	}

	public String authorizeUrl(String state, String challenge) {
		return UriComponentsBuilder.fromUriString("https://secure.soundcloud.com/authorize")
				.queryParam("client_id", clientId).queryParam("redirect_uri", redirectUri)
				.queryParam("response_type", "code").queryParam("code_challenge", challenge)
				.queryParam("code_challenge_method", "S256").queryParam("state", state)
				.build().encode().toUriString();
	}

	public Tokens exchange(String code, String verifier) {
		var form = form("authorization_code");
		form.add("code", code);
		form.add("code_verifier", verifier);
		form.add("redirect_uri", redirectUri);

		return token(form);
	}

	public Tokens refresh(String refreshToken) {
		var form = form("refresh_token");
		form.add("refresh_token", refreshToken);

		return token(form);
	}

	private LinkedMultiValueMap<String, String> form(String grant) {
		var form = new LinkedMultiValueMap<String, String>();
		form.add("grant_type", grant);
		form.add("client_id", clientId);
		form.add("client_secret", clientSecret);

		return form;
	}

	private Tokens token(LinkedMultiValueMap<String, String> form) {
		return http.post().uri("https://secure.soundcloud.com/oauth/token")
				.contentType(MediaType.APPLICATION_FORM_URLENCODED).body(form)
				.retrieve().body(Tokens.class);
	}

	public JsonNode me(String token) {
		return get(token, URI.create(API + "/me"));
	}

	public JsonNode recentlyPlayed(String token) {
		return list(get(token, URI.create(API + "/me/recently-played/tracks")));
	}

	public JsonNode tracks(String token, List<String> urns) {
		URI uri = UriComponentsBuilder.fromUriString(API + "/tracks")
				.queryParam("urns", String.join(",", urns))
				.queryParam("access", "playable,preview,blocked")
				.queryParam("linked_partitioning", true).queryParam("limit", 50)
				.build().encode().toUri();

		return list(get(token, uri));
	}

	public void disconnect(String token) {
		http.post().uri(API + "/disconnect").header("Authorization", "OAuth " + token)
				.retrieve().toBodilessEntity();
	}

	private JsonNode get(String token, URI uri) {
		return http.get().uri(uri).header("Authorization", "OAuth " + token)
				.retrieve().body(JsonNode.class);
	}

	private static JsonNode list(JsonNode body) {
		return body.isArray() ? body : body.path("collection");
	}
}