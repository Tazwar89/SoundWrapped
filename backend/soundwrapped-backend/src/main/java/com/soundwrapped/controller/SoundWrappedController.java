package com.soundwrapped.controller;

import com.soundwrapped.service.SoundWrappedService;
import com.soundwrapped.service.FeaturedContentService;
import com.soundwrapped.service.AnalyticsService;
import com.soundwrapped.service.MusicDoppelgangerService;
import com.soundwrapped.service.ArtistAnalyticsService;
import com.soundwrapped.service.MusicTasteMapService;
import com.soundwrapped.service.SimilarArtistsService;
import com.soundwrapped.repository.UserActivityRepository;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.time.LocalDateTime;

/**
 * REST controller for handling SoundCloud API endpoints.
 * <p>
 * Provides user profile data, likes, playlists, followers, and tracks,
 * along with a personalized "SoundCloud Wrapped" summary.
 * Tokens are managed automatically via TokenStore.
 * </p>
 *
 * @author Tazwar Sikder
 */
@RestController
@RequestMapping("/api/soundcloud")
public class SoundWrappedController {
	private final SoundWrappedService soundWrappedService;
	private final FeaturedContentService featuredContentService;
	private final AnalyticsService analyticsService;
	private final MusicDoppelgangerService musicDoppelgangerService;
	private final ArtistAnalyticsService artistAnalyticsService;
	private final MusicTasteMapService musicTasteMapService;
	private final SimilarArtistsService similarArtistsService;
	private final UserActivityRepository userActivityRepository;

	public SoundWrappedController(
			SoundWrappedService soundCloudService,
			FeaturedContentService featuredContentService,
			AnalyticsService analyticsService,
			MusicDoppelgangerService musicDoppelgangerService,
			ArtistAnalyticsService artistAnalyticsService,
			MusicTasteMapService musicTasteMapService,
			SimilarArtistsService similarArtistsService,
			UserActivityRepository userActivityRepository) {
		this.soundWrappedService = soundCloudService;
		this.featuredContentService = featuredContentService;
		this.analyticsService = analyticsService;
		this.musicDoppelgangerService = musicDoppelgangerService;
		this.artistAnalyticsService = artistAnalyticsService;
		this.musicTasteMapService = musicTasteMapService;
		this.similarArtistsService = similarArtistsService;
		this.userActivityRepository = userActivityRepository;
	}

	// =========================
	// User Data Endpoints
	// =========================

	@GetMapping("/profile")
	public Map<String, Object> getUserProfile() {
		try {
			return soundWrappedService.getUserProfile();
		} catch (Exception e) {
			Map<String, Object> errorProfile = new HashMap<>();
			errorProfile.put("error", "Unable to fetch profile data");
			errorProfile.put("message", e.getMessage());
			return errorProfile;
		}
	}

	@GetMapping("/likes")
	public List<Map<String, Object>> getUserLikes() {
		return soundWrappedService.getUserLikes();
	}

	@GetMapping("/playlists")
	public List<Map<String, Object>> getUserPlaylists() {
		try {
			return soundWrappedService.getUserPlaylists();
		} catch (Exception e) {
			return new ArrayList<>();
		}
	}

	@GetMapping("/followers")
	public List<Map<String, Object>> getUserFollowers() {
		return soundWrappedService.getUserFollowers();
	}

	@GetMapping("/tracks")
	public List<Map<String, Object>> getUserTracks() {
		try {
			Map<String, Object> profile = soundWrappedService.getUserProfile();
			String userId = String.valueOf(profile.getOrDefault("id", "unknown"));

			return soundWrappedService.getUserTopTracksByPlays(userId, 50);
		}

		catch (Exception e) {
			return new ArrayList<Map<String, Object>>();
		}
	}

	@GetMapping("/popular/tracks")
	public List<Map<String, Object>> getPopularTracks(@RequestParam(defaultValue = "4") int limit) {
		try {
			return featuredContentService.getPopularTracks(limit);
		}

		catch (Exception e) {
			return new ArrayList<Map<String, Object>>();
		}
	}

	@GetMapping("/buzzing")
	public Map<String, Object> getBuzzingTrack() {
		try {
			return featuredContentService.getBuzzingTrack();
		}

		catch (Exception e) {
			return new HashMap<String, Object>();
		}
	}

	@GetMapping("/featured/track")
	public Map<String, Object> getFeaturedTrack() {
		try {
			return featuredContentService.getFeaturedTrack();
		}

		catch (Exception e) {
			return new HashMap<String, Object>();
		}
	}

	@GetMapping("/featured/artist")
	public Map<String, Object> getFeaturedArtist(@RequestParam(required = false) Boolean forceRefresh) {
		try {
			boolean shouldForceRefresh = forceRefresh != null && forceRefresh;

			return featuredContentService.getFeaturedArtist(shouldForceRefresh);
		}

		catch (Exception e) {
			return new HashMap<String, Object>();
		}
	}

	@GetMapping("/featured/genre")
	public Map<String, Object> getFeaturedGenre() {
		try {
			return featuredContentService.getFeaturedGenreWithTracks();
		}

		catch (Exception e) {
			Map<String, Object> result = new HashMap<String, Object>();
			result.put("genre", "electronic");
			result.put("description", "Electronic music encompasses a wide range of genres that primarily use electronic instruments and technology.");
			result.put("tracks", new ArrayList<>());

			return result;
		}
	}

	/**
	 * Clear the daily cache for featured content (artist, genre, song).
	 */
	@PostMapping("/featured/clear-cache")
	public Map<String, Object> clearFeaturedCache() {
		Map<String, Object> result = new HashMap<String, Object>();
		try {
			featuredContentService.clearCache();
			result.put("success", true);
			result.put("message", "Featured content cache cleared.");

			return result;
		}

		catch (Exception e) {
			result.put("success", false);
			result.put("message", "Failed to clear cache: " + e.getMessage());

			return result;
		}
	}

	// =========================
	// Wrapped Summary
	// =========================

	@GetMapping("/wrapped/full")
	public Map<String, Object> getWrappedSummary() {
    	try {
        	return soundWrappedService.formattedWrappedSummary();
    	}

		catch (Exception e) {
        	try {
            	Map<String, Object> profile = soundWrappedService.getUserProfile();

				return buildFallbackWrapped(profile);
        	}
			catch (Exception profileError) {
            	return buildEmptyWrapped();
        	}
    	}
	}

	private Map<String, Object> buildFallbackWrapped(Map<String, Object> profile) {
    	Map<String, Object> wrappedProfile = new HashMap<>();
    	wrappedProfile.put("username", profile.get("username"));
    	wrappedProfile.put("followers", profile.get("followers_count"));
    	wrappedProfile.put("tracksUploaded", profile.getOrDefault("track_count", 0));
    	wrappedProfile.put("playlistsCreated", profile.getOrDefault("playlist_count", 0));
    	wrappedProfile.put("accountAgeYears", 0);

    	Map<String, Object> stats = new HashMap<>();
    	stats.put("totalListeningHours", 0);
    	stats.put("likesGiven", profile.getOrDefault("public_favorites_count", 0));
    	stats.put("tracksUploaded", profile.getOrDefault("track_count", 0));
    	stats.put("commentsPosted", 0);
    	stats.put("booksYouCouldHaveRead", 0);

    	return buildWrappedShell(wrappedProfile, stats, "Unable to load full data - please try again.");
	}

	private Map<String, Object> buildEmptyWrapped() {
    	Map<String, Object> profile = new HashMap<>();
    	profile.put("username", "Unknown");
    	profile.put("accountAgeYears", 0);
		profile.put("followers", 0);
		profile.put("tracksUploaded", 0);
    	profile.put("playlistsCreated", 0);

		Map<String, Object> stats = new HashMap<>();
		stats.put("totalListeningHours", 0);
		stats.put("likesGiven", 0);
		stats.put("tracksUploaded", 0);
		stats.put("commentsPosted", 0);
		stats.put("booksYouCouldHaveRead", 0);

    	return buildWrappedShell(profile, stats, "Unable to load data - please try again later");
	}

	private Map<String, Object> buildWrappedShell(Map<String, Object> profile, Map<String, Object> stats, String funFact) {
		Map<String, Object> wrapped = new HashMap<>();
		wrapped.put("profile", profile);
		wrapped.put("topTracks", new ArrayList<>());
		wrapped.put("topArtists", new ArrayList<>());
		wrapped.put("topRepostedTracks", new ArrayList<>());
		wrapped.put("stats", stats);
		wrapped.put("funFact", funFact);
		wrapped.put("peakYear", "");
		wrapped.put("globalTasteComparison", "");
		wrapped.put("stories", new ArrayList<>());

		return wrapped;
	}

	@GetMapping("/dashboard/analytics")
	public Map<String, Object> getDashboardAnalytics() {
		try {
			Map<String, Object> profile = soundWrappedService.getUserProfile();
			String userId = String.valueOf(profile.getOrDefault("id", "unknown"));
			List<Map<String, Object>> tracks = soundWrappedService.getUserTracks();
			return analyticsService.getDashboardAnalytics(userId, profile, tracks);
		} catch (Exception e) {
			Map<String, Object> error = new HashMap<>();
			error.put("error", "Unable to fetch analytics");
			error.put("message", e.getMessage());
			return error;
		}
	}

	@GetMapping("/music-doppelganger")
	public Map<String, Object> getMusicDoppelganger() {
		try {
			return musicDoppelgangerService.findMusicDoppelganger();
		} catch (Exception e) {
			Map<String, Object> error = new HashMap<>();
			error.put("found", false);
			error.put("message", "Error analyzing taste similarity: " + e.getMessage());
			return error;
		}
	}

	@GetMapping("/artist/analytics")
	public Map<String, Object> getArtistAnalytics() {
		try {
			Map<String, Object> profile = soundWrappedService.getUserProfile();
			String userId = String.valueOf(profile.getOrDefault("id", "unknown"));
			return artistAnalyticsService.getArtistAnalytics(userId);
		} catch (Exception e) {
			Map<String, Object> error = new HashMap<>();
			error.put("error", "Unable to fetch artist analytics");
			error.put("message", e.getMessage());
			return error;
		}
	}

	@GetMapping("/artist/recommendations")
	public List<Map<String, Object>> getArtistRecommendations(@RequestParam String trackId) {
		try {
			return artistAnalyticsService.getArtistRecommendations(trackId);
		} catch (Exception e) {
			return new ArrayList<>();
		}
	}

	@GetMapping("/music-taste-map")
	public List<Map<String, Object>> getMusicTasteMap() {
		try {
			return musicTasteMapService.getMusicTasteMap();
		} catch (Exception e) {
			return new ArrayList<>();
		}
	}

	@GetMapping("/recent-activity")
	public List<Map<String, Object>> getRecentActivity(@RequestParam(defaultValue = "10") int limit) {
		try {
			return soundWrappedService.getRecentActivity(limit);
		} catch (Exception e) {
			return new ArrayList<>();
		}
	}

	@GetMapping("/online-users")
	public Map<String, Object> getCurrentlyOnlineUsers() {
		Map<String, Object> result = new HashMap<>();
		try {
			LocalDateTime fiveMinutesAgo = LocalDateTime.now().minusMinutes(5);
			long onlineCount = userActivityRepository.countDistinctActiveUsersSince(fiveMinutesAgo);
			result.put("onlineCount", onlineCount);
			result.put("timestamp", LocalDateTime.now().toString());
			return result;
		} catch (Exception e) {
			result.put("onlineCount", 0);
			result.put("error", e.getMessage());
			return result;
		}
	}

	@GetMapping("/similar-artists")
	public Map<String, Object> getSimilarArtists(@RequestParam String artist, @RequestParam(defaultValue = "10") int limit) {
		Map<String, Object> result = new HashMap<>();
		try {
			List<Map<String, Object>> similarArtists = similarArtistsService.getSimilarArtists(artist, limit);
			result.put("artist", artist);
			result.put("similarArtists", similarArtists);
			result.put("count", similarArtists.size());
			return result;
		} catch (Exception e) {
			result.put("artist", artist);
			result.put("similarArtists", new ArrayList<>());
			result.put("error", e.getMessage());
			return result;
		}
	}

	/**
	 * Health check endpoint — used by Render's health check scanner.
	 */
	@GetMapping("/")
	public ResponseEntity<String> healthCheck() {
		return ResponseEntity.ok("SoundWrapped API is running");
	}

	// Debug endpoint to test SoundCloud API connection
	@GetMapping("/debug/test-api")
	public Map<String, Object> testSoundCloudAPI() {
		if (!isDebugEnabled())
			return Map.of("error", "Debug endpoints are disabled in this environment.");

		try {
			// Test basic API call - use reflection to get clientId since it's private
			java.lang.reflect.Field clientIdField = soundWrappedService.getClass().getDeclaredField("clientId");
			clientIdField.setAccessible(true);
			String clientId = (String) clientIdField.get(soundWrappedService);

			String testUrl = "https://api.soundcloud.com/tracks?client_id=" + clientId + "&limit=1";
			org.springframework.web.client.RestTemplate restTemplate = new org.springframework.web.client.RestTemplate();
			org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
			headers.set("User-Agent", "SoundWrapped/1.0");
			headers.set("Accept", "application/json");
			org.springframework.http.HttpEntity<String> request = new org.springframework.http.HttpEntity<String>(headers);

			org.springframework.core.ParameterizedTypeReference<List<Map<String, Object>>> typeRef = 
				new org.springframework.core.ParameterizedTypeReference<List<Map<String, Object>>>(){};
			org.springframework.http.ResponseEntity<List<Map<String, Object>>> response = 
				restTemplate.exchange(testUrl, org.springframework.http.HttpMethod.GET, request, typeRef);

			Map<String, Object> result = new HashMap<String, Object>();
			result.put("status", "success");
			List<Map<String, Object>> body = response.getBody();
			result.put("httpStatus", response.getStatusCode().toString());
			result.put("tracksReturned", body != null ? body.size() : 0);
			result.put("clientIdConfigured", clientId != null && !clientId.isEmpty());

			if (body != null && !body.isEmpty())
				result.put("sampleTrack", body.get(0));

			return result;
		}

		catch (Exception e) {
			Map<String, Object> result = new HashMap<String, Object>();
			result.put("status", "error");
			result.put("error", e.getMessage());
			result.put("errorType", e.getClass().getSimpleName());
			e.printStackTrace();

			return result;
		}
	}

	// Debug endpoint to check token status
	@GetMapping("/debug/tokens")
	public Map<String, Object> getTokenStatus() {
		if (!isDebugEnabled())
			return Map.of("error", "Debug endpoints are disabled in this environment.");

		Map<String, Object> status = new HashMap<String, Object>();
		status.put("hasAccessToken", soundWrappedService.getTokenStore().getAccessToken() != null);
		status.put("hasRefreshToken", soundWrappedService.getTokenStore().getRefreshToken() != null);
		status.put("accessTokenLength", soundWrappedService.getTokenStore().getAccessToken() != null ? 
			soundWrappedService.getTokenStore().getAccessToken().length() : 0);
		status.put("hasValidToken", soundWrappedService.getTokenStore().hasValidToken());
		status.put("needsRefresh", soundWrappedService.getTokenStore().needsRefresh());

		// Include expiration info if available
		var tokenOpt = soundWrappedService.getTokenStore().getToken();

		if (tokenOpt.isPresent()) {
			var token = tokenOpt.get();
			status.put("expiresAt", token.getExpiresAt() != null ? token.getExpiresAt().toString() : "unknown");
			status.put("isExpired", token.isExpired());
			status.put("isExpiringSoon", token.isExpiredOrExpiringSoon());
		}

		return status;
	}

	/**
	 * Proactively refresh the access token.
	 */
	@PostMapping("/refresh-token")
	public Map<String, Object> refreshToken() {
		Map<String, Object> result = new HashMap<>();
		try {
			String refreshToken = soundWrappedService.getTokenStore().getRefreshToken();
			if (refreshToken == null || refreshToken.isBlank()) {
				result.put("success", false);
				result.put("message", "No refresh token available. User must re-authenticate.");
				return result;
			}
			String newAccessToken = soundWrappedService.refreshAccessToken(refreshToken);
			result.put("success", true);
			result.put("message", "Token refreshed successfully");
			result.put("hasAccessToken", newAccessToken != null);
			return result;
		} catch (Exception e) {
			result.put("success", false);
			result.put("message", "Failed to refresh token: " + e.getMessage());
			result.put("error", e.getClass().getSimpleName());
			return result;
		}
	}

	// Test OAuth URL generation
	@GetMapping("/debug/oauth-url")
	public Map<String, Object> getOAuthUrl() {
		if (!isDebugEnabled())
			return Map.of("error", "Debug endpoints are disabled in this environment.");

		Map<String, Object> result = new HashMap<String, Object>();
		String clientId = System.getenv().getOrDefault("SOUNDCLOUD_CLIENT_ID", "");
		String redirectUri = System.getenv().getOrDefault("REDIRECT_URI", "http://localhost:8080/callback");
		String scope = "";
		String responseType = "code";
		String authUrl = String.format("https://api.soundcloud.com/connect?client_id=%s&redirect_uri=%s&response_type=%s&scope=%s",
			clientId, redirectUri, responseType, scope);
		result.put("oauthUrl", authUrl);
		result.put("clientId", clientId);
		result.put("redirectUri", redirectUri);

		return result;
	}

	/**
	 * Returns the SoundCloud OAuth authorization URL so the frontend never
	 * needs to know the client ID. The client ID is read from the
	 * SOUNDCLOUD_CLIENT_ID environment variable on the backend.
	 */
	@GetMapping("/auth-url")
	public Map<String, Object> getAuthUrl() {
    	Map<String, Object> result = new HashMap<String, Object>();
		String clientId = System.getenv().getOrDefault("SOUNDCLOUD_CLIENT_ID", "");
    	String redirectUri = System.getenv().getOrDefault("REDIRECT_URI", "http://localhost:8080/callback");
    	String authUrl = String.format(
        	"https://api.soundcloud.com/connect?client_id=%s&redirect_uri=%s&response_type=code&scope=",
        	clientId, java.net.URLEncoder.encode(redirectUri, java.nio.charset.StandardCharsets.UTF_8)
    	);
    	result.put("authUrl", authUrl);

		return result;
	}

	private boolean isDebugEnabled() {
    	return "true".equalsIgnoreCase(System.getenv("DEBUG_ENDPOINTS_ENABLED"));
	}
}