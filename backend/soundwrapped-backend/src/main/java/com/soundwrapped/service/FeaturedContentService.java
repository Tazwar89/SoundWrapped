package com.soundwrapped.service;

import com.soundwrapped.entity.Token;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.*;
import org.springframework.util.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestTemplate;
import jakarta.annotation.PostConstruct;

import java.time.LocalDate;
import java.util.*;

/**
 * Service for daily featured content: Song of the Day, Artist of the Day,
 * Genre of the Day, Popular Now, and Buzzing.
 *
 * Caches results in-memory for 24 hours using date-seed-based selection.
 */
@Service
public class FeaturedContentService {
    private static final Logger log = LoggerFactory.getLogger(FeaturedContentService.class);
    private static final String TOKEN_URL = "https://api.soundcloud.com/oauth2/token";

    private final SoundWrappedService soundWrappedService;
    private final LyricsService lyricsService;
    private final EnhancedArtistService enhancedArtistService;

    @Value("${soundcloud.client-id}")
    private String clientId;

    @Value("${soundcloud.client-secret}")
    private String clientSecret;

    @Value("${soundcloud.api.base-url:https://api.soundcloud.com}")
    private String soundCloudApiBaseUrl;

    @Value("${google.knowledge-graph.api-key}")
    private String googleKnowledgeGraphApiKey;

    @Value("${groq.api-key:}")
    private String groqApiKey;

    @Value("${groq.base-url:https://api.groq.com/openai/v1}")
    private String groqBaseUrl;

    @Value("${serpapi.api-key:}")
    private String serpApiKey;

    private final TokenStore tokenStore;
    private final RestTemplate restTemplate;

    // Daily caches
    private static Map<String, Object> cachedGenreOfTheDay = null;
    private static LocalDate cachedGenreDate = null;
    private static Map<String, Object> cachedSongOfTheDay = null;
    private static LocalDate cachedSongDate = null;
    private static Map<String, Object> cachedArtistOfTheDay = null;
    private static LocalDate cachedArtistDate = null;
    private static Map<String, Object> cachedBuzzingTrack = null;
    private static LocalDate cachedBuzzingDate = null;

    public FeaturedContentService(SoundWrappedService soundWrappedService,
                                  LyricsService lyricsService,
                                  EnhancedArtistService enhancedArtistService,
                                  TokenStore tokenStore,
                                  RestTemplate restTemplate) {
        this.soundWrappedService = soundWrappedService;
        this.lyricsService = lyricsService;
        this.enhancedArtistService = enhancedArtistService;
        this.tokenStore = tokenStore;
        this.restTemplate = restTemplate;
    }

    public void clearCache() {
        log.info("Clearing featured content cache...");
        cachedGenreOfTheDay = null;
        cachedGenreDate = null;
        cachedSongOfTheDay = null;
        cachedSongDate = null;
        cachedArtistOfTheDay = null;
        cachedArtistDate = null;
        cachedBuzzingTrack = null;
        cachedBuzzingDate = null;
    }

    // Move getFeaturedTrack(), getFeaturedArtist(), getFeaturedGenreWithTracks(),
    // getBuzzingTrack(), getPopularTracks() here verbatim from SoundWrappedService.
    /**
	 * Gets a random featured genre and fetches popular tracks from that genre.
	 * Uses SoundCloud's tag-based popular tracks endpoint.
	 * 
	 * @return Map containing genre name, description, and popular tracks from that genre
	 */
	public Map<String, Object> getFeaturedGenreWithTracks() {
		try {
			// Check if we have a cached genre for today
			LocalDate today = LocalDate.now();
			if (cachedGenreOfTheDay != null && cachedGenreDate != null && cachedGenreDate.equals(today)) {
				log.info("Returning cached genre of the day: " + cachedGenreOfTheDay.get("genre") + " (cached on " + cachedGenreDate + ")");
				return cachedGenreOfTheDay;
			}
			
			// List of popular genres to choose from
			List<String> popularGenres = Arrays.asList(
				"wave", "hip hop", "pop", "house", "techno", "dubstep",
				"r&b", "folk", "country", "punk", "reggae", "indietronica",
				"future garage", "vaporwave", "synthwave", "drum & bass",
				"rage", "lo-fi", "chillwave", "shoegaze", "post-rock",
				"math rock", "hyperpop", "neo-soul", "afrobeats", "phonk",
				"dancehall", "grime", "drill", "acid jazz", "alternative rock",
				"trip hop", "deep house", "tropical house", "bitpop", "synthpop",
				"indie pop", "progressive house", "progressive metal", "funk",
				"grunge", "melodic death metal", "moombahton", "trance",
				"stoner rock", "new wave", "trap", "cloud rap", "nightcore",
				"witch house", "chopped & screwed", "slowed & reverb", "screamo"
			);
			
			// Use date-based seed for deterministic but daily-changing selection
			// This ensures the same genre is selected throughout the day
			long seed = today.toEpochDay(); // Convert date to a number
			Random random = new Random(seed);
			String selectedGenre = popularGenres.get(random.nextInt(popularGenres.size()));
			
			// Get genre description
			String genreDescription = getGenreDescription(selectedGenre);
			
			// Fetch popular tracks from this genre using tag-based endpoint
			List<Map<String, Object>> genreTracks = getTracksFromGenreTag(selectedGenre, 5);
			
			Map<String, Object> result = new HashMap<String, Object>();
			result.put("genre", selectedGenre);
			// Ensure description is never null - use fallback if generation failed
			result.put("description", genreDescription != null ? genreDescription : 
				selectedGenre.substring(0, 1).toUpperCase() + selectedGenre.substring(1) + " is a diverse and evolving music genre with a rich history and dedicated fanbase.");
			result.put("tracks", genreTracks);
			
			// Cache the result for today
			cachedGenreOfTheDay = result;
			cachedGenreDate = today;
			
			log.info("Featured genre of the day: " + selectedGenre + ", tracks: " + genreTracks.size() + " (cached for " + today + ")");
			return result;
		} catch (Exception e) {
			log.error("Error fetching featured genre with tracks: " + e.getMessage());
			e.printStackTrace();
			// Return default
			Map<String, Object> result = new HashMap<String, Object>();
			result.put("genre", "electronic");
			result.put("description", "Electronic music encompasses a wide range of genres that primarily use electronic instruments and technology.");
			result.put("tracks", new ArrayList<Map<String, Object>>());
			return result;
		}
	}

    /**
	 * Gets a daily "Buzzing" track from the buzzing-playlists SoundCloud profile.
	 * <p>
	 * Fetches all playlists belonging to https://soundcloud.com/buzzing-playlists,
	 * aggregates all tracks, then uses a 24-hour timeseed algorithm to pick one
	 * random track that stays the same for the entire day.
	 * </p>
	 *
	 * @return A track map with an added "buzzing_label" field, or empty map on failure
	 */
	public Map<String, Object> getBuzzingTrack() {
		try {
			LocalDate today = LocalDate.now();
			if (cachedBuzzingTrack != null && cachedBuzzingDate != null && cachedBuzzingDate.equals(today)) {
				log.info("Returning cached Buzzing track for " + today);
				return cachedBuzzingTrack;
			}

			String accessToken = getAccessTokenForRequest();
			if (accessToken == null) {
				log.error("[Buzzing] No access token available");
				return new HashMap<>();
			}

			// Fetch playlists for the "buzzing-playlists" user
			String userPlaylistsUrl = soundCloudApiBaseUrl + "/users/buzzing-playlists/playlists?limit=50&linked_partitioning=true";

			HttpHeaders headers = new HttpHeaders();
			headers.setBearerAuth(accessToken);
			headers.set("User-Agent", "SoundWrapped/1.0");
			headers.set("Accept", "application/json");
			HttpEntity<String> request = new HttpEntity<>(headers);

			ResponseEntity<Map<String, Object>> playlistsResponse = restTemplate.exchange(
				userPlaylistsUrl, HttpMethod.GET, request,
				new ParameterizedTypeReference<Map<String, Object>>() {}
			);

			if (!playlistsResponse.getStatusCode().is2xxSuccessful() || playlistsResponse.getBody() == null) {
				log.error("[Buzzing] Failed to fetch buzzing-playlists user playlists");
				return new HashMap<>();
			}

			// Extract playlist IDs from the paginated response
			Map<String, Object> body = playlistsResponse.getBody();

			// In case body is null or doesn't contain "collection", try to handle it gracefully
			if (body == null) {
				log.error("[Buzzing] Playlists response body is null");

				return new HashMap<String, Object>();
			}

			@SuppressWarnings("unchecked")
			List<Map<String, Object>> playlists = (List<Map<String, Object>>) body.get("collection");

			if (playlists == null) {
				// Try direct list format
				if (body instanceof List) {
					@SuppressWarnings("unchecked")
					List<Map<String, Object>> directPlaylists = (List<Map<String, Object>>) (Object) body;
					playlists = directPlaylists;
				}
			}

			if (playlists == null || playlists.isEmpty()) {
				log.error("[Buzzing] No playlists found for buzzing-playlists user");

				return new HashMap<String, Object>();
			}

			log.info("[Buzzing] Found " + playlists.size() + " playlist(s), collecting tracks...");

			// Aggregate tracks from all playlists
			List<Map<String, Object>> allTracks = new ArrayList<>();
			for (Map<String, Object> playlist : playlists) {
				Object idObj = playlist.get("id");

				if (idObj == null)
					continue;

				String playlistId = String.valueOf(idObj);

				try {
					List<Map<String, Object>> tracks = getTracksFromPlaylistById(playlistId, accessToken);
					allTracks.addAll(tracks);
				}

				catch (Exception e) {
					log.error("[Buzzing] Error fetching tracks from playlist " + playlistId + ": " + e.getMessage());
				}
			}

			if (allTracks.isEmpty()) {
				log.error("[Buzzing] No tracks found across all buzzing playlists");

				return new HashMap<String, Object>();
			}

			log.info("[Buzzing] Total tracks collected: " + allTracks.size());

			// 24-hour timeseed: deterministic pick that changes daily
			long seed = (long) today.getYear() * 10000 + today.getMonthValue() * 100 + today.getDayOfMonth();
			Random rng = new Random(seed);
			int index = rng.nextInt(allTracks.size());

			Map<String, Object> picked = new HashMap<String, Object>(allTracks.get(index));
			picked.put("buzzing_label", "Artist to watch out for");
			log.info("[Buzzing] Today's buzzing track (#" + index + "): " + picked.get("title"));

			cachedBuzzingTrack = picked;
			cachedBuzzingDate = today;

			return picked;
		}

		catch (Exception e) {
			log.error("[Buzzing] Error: " + e.getMessage());
			e.printStackTrace();

			return new HashMap<String, Object>();
		}
    }

    /**
	 * Gets a featured artist from trending/popular tracks.
	 * Selects the artist with the highest trending score across their tracks.
	 * 
	 * @return A featured artist or empty map if none available
	 */
	public Map<String, Object> getFeaturedArtist(boolean forceRefresh) {
		log.info("getFeaturedArtist() method called (forceRefresh: " + forceRefresh + ")");
		try {
			// If force refresh is requested, clear cache first
			if (forceRefresh) {
				log.info("Force refresh requested - clearing artist cache");
				cachedArtistOfTheDay = null;
				cachedArtistDate = null;
			}
			
			// Check if we have a cached artist for today
			LocalDate today = LocalDate.now();
			if (cachedArtistOfTheDay != null && cachedArtistDate != null && cachedArtistDate.equals(today)) {
				// Check if cached description is empty - if so, regenerate
				String cachedDescription = (String) cachedArtistOfTheDay.get("description");
				if (cachedDescription == null || cachedDescription.trim().isEmpty()) {
					log.info("Cached artist description is empty - forcing regeneration");
					cachedArtistOfTheDay = null;
					cachedArtistDate = null;
				} else {
					log.info("Returning cached artist of the day: " + cachedArtistOfTheDay.get("username") + " (cached on " + cachedArtistDate + ")");
					return cachedArtistOfTheDay;
				}
			}
			
			List<Map<String, Object>> popularTracks = getPopularTracks(50);
			log.info("getFeaturedArtist: Retrieved " + popularTracks.size() + " popular tracks");
			if (!popularTracks.isEmpty()) {
				// Extract unique artists with their trending scores
				Map<String, Map<String, Object>> artistMap = new HashMap<String, Map<String, Object>>();
				Map<String, Double> artistTrendingScores = new HashMap<String, Double>();
				
				for (Map<String, Object> track : popularTracks) {
					Object userObj = track.get("user");
					if (userObj instanceof Map) {
						@SuppressWarnings("unchecked")
						Map<String, Object> user = (Map<String, Object>) userObj;
						String userId = String.valueOf(user.get("id"));
						
						// Get popularity score for this track (from chart playlists)
						double popularityScore = ((Number) track.getOrDefault("_popularity_score", 
							((Number) track.getOrDefault("playback_count", 0)).doubleValue())).doubleValue();
						
						if (!artistMap.containsKey(userId)) {
							artistMap.put(userId, user);
							artistTrendingScores.put(userId, popularityScore);
						} else {
							// Add to total popularity score for this artist
							artistTrendingScores.put(userId, artistTrendingScores.get(userId) + popularityScore);
						}
					}
				}
				
				if (!artistMap.isEmpty()) {
					// Sort artists by trending score
					List<Map.Entry<String, Double>> sortedArtists = artistTrendingScores.entrySet().stream()
						.sorted(Map.Entry.<String, Double>comparingByValue().reversed())
						.collect(java.util.stream.Collectors.toList());
					
					// Use date-based seed for deterministic but daily-changing selection
					// This ensures the same artist is selected throughout the day
					long seed = today.toEpochDay(); // Convert date to a number
					Random random = new Random(seed);
					int selectedIndex = random.nextInt(Math.min(sortedArtists.size(), 10)); // Select from top 10
					String selectedArtistId = sortedArtists.get(selectedIndex).getKey();
					Map<String, Object> selectedArtist = artistMap.get(selectedArtistId);
					
					// Get artist description and popular tracks
					log.info("========================================");
					log.info("Getting description for Artist of the Day: " + selectedArtist.get("username"));
					log.info("========================================");
					String artistDescription = getArtistDescription(selectedArtist);
					log.info("Description result: " + (artistDescription != null ? "SUCCESS (length: " + artistDescription.length() + ")" : "NULL"));
					
					// Extract permalink - try multiple fields
					String artistPermalink = null;
					if (selectedArtist.containsKey("permalink") && selectedArtist.get("permalink") != null) {
						artistPermalink = (String) selectedArtist.get("permalink");
					} else if (selectedArtist.containsKey("permalink_url") && selectedArtist.get("permalink_url") != null) {
						String permalinkUrl = (String) selectedArtist.get("permalink_url");
						// Extract permalink from URL (e.g., "https://soundcloud.com/myabandonedhome" -> "myabandonedhome")
						if (permalinkUrl.contains("soundcloud.com/")) {
							String[] parts = permalinkUrl.split("soundcloud.com/");
							if (parts.length > 1) {
								artistPermalink = parts[1].split("/")[0].split("\\?")[0];
							}
						}
					}
					
					// Fallback to username if permalink still not found
					if (artistPermalink == null || artistPermalink.isEmpty()) {
						artistPermalink = (String) selectedArtist.getOrDefault("username", "");
					}
					
					// Ensure permalink_url is in the result for frontend
					if (!selectedArtist.containsKey("permalink_url") || selectedArtist.get("permalink_url") == null) {
						selectedArtist.put("permalink_url", "https://soundcloud.com/" + artistPermalink);
					}
					// Ensure permalink is in the result
					if (!selectedArtist.containsKey("permalink") || selectedArtist.get("permalink") == null) {
						selectedArtist.put("permalink", artistPermalink);
					}
					
					log.info("Artist permalink extraction - username: " + selectedArtist.get("username") + ", permalink: " + artistPermalink + ", permalink_url: " + selectedArtist.get("permalink_url"));
					
					// Use the user ID directly from the selected artist object instead of resolving
					Object userIdObj = selectedArtist.get("id");
					String userId = userIdObj != null ? String.valueOf(userIdObj) : null;
					
					log.info("Calling getTracksFromArtist for: " + artistPermalink + " (user ID: " + userId + ")");
					
					// Try multiple approaches to get tracks
					List<Map<String, Object>> artistTracks = null;
					
					// Approach 1: Try popular-tracks URL directly using the permalink/username we have
					// Format: soundcloud.com/{permalink}/popular-tracks
					if (artistPermalink != null && !artistPermalink.isEmpty()) {
						log.info("Attempting Approach 1: Using popular-tracks URL with permalink: " + artistPermalink);
						artistTracks = getTracksFromPopularTracksUrl(artistPermalink, 5);
						if (artistTracks != null && !artistTracks.isEmpty()) {
							log.info("Approach 1 SUCCESS: Found " + artistTracks.size() + " tracks via popular-tracks URL");
						}
					}
					
					// Approach 2: Try using user ID directly
					if ((artistTracks == null || artistTracks.isEmpty()) && userId != null) {
						log.info("Attempting Approach 2: Using user ID directly: " + userId);
						artistTracks = getTracksFromArtistByUserId(userId, 5);
						if (artistTracks != null && !artistTracks.isEmpty()) {
							log.info("Approach 2 SUCCESS: Found " + artistTracks.size() + " tracks via user ID");
						}
					}
					
					// Approach 3: Fallback to permalink-based method
					if ((artistTracks == null || artistTracks.isEmpty()) && artistPermalink != null && !artistPermalink.isEmpty()) {
						log.info("Attempting Approach 3: Using permalink-based method: " + artistPermalink);
						artistTracks = getTracksFromArtist(artistPermalink, 5);
						if (artistTracks != null && !artistTracks.isEmpty()) {
							log.info("Approach 3 SUCCESS: Found " + artistTracks.size() + " tracks via permalink");
						}
					}
					
					if (artistTracks == null) {
						artistTracks = new ArrayList<Map<String, Object>>();
					}
					
					log.info("Final result: getTracksFromArtist returned " + artistTracks.size() + " tracks");
					
					// Fetch enhanced artist info from TheAudioDB (async/non-blocking)
					try {
						String artistName = (String) selectedArtist.getOrDefault("username", "");
						if (!artistName.isEmpty()) {
							Map<String, Object> enhancedInfo = enhancedArtistService.getEnhancedArtistInfo(artistName);
							if (enhancedInfo != null) {
								// Add enhanced info to result
								selectedArtist.put("enhancedInfo", enhancedInfo);
								
								// Extract high-quality artwork if available
								String artwork = enhancedArtistService.getAlbumArtwork(artistName, null);
								if (artwork != null && !artwork.isEmpty()) {
									selectedArtist.put("highQualityArtwork", artwork);
								}
							}
						}
					} catch (Exception e) {
						log.error("Error fetching enhanced artist info: " + e.getMessage());
						// Continue without enhanced info - not critical
					}
					
					// Create result with artist, description, and tracks
					Map<String, Object> result = new HashMap<String, Object>(selectedArtist);
					// Only cache if we have a valid description - don't cache empty descriptions
					String finalDescription = artistDescription != null ? artistDescription : "";
					result.put("description", finalDescription);
					result.put("tracks", artistTracks);
					
					log.info("========================================");
					log.info("Final Artist of the Day result:");
					log.info("  - Username: " + result.get("username"));
					log.info("  - Description: " + (finalDescription.isEmpty() ? "EMPTY" : "PRESENT (length: " + finalDescription.length() + ")"));
					if (!finalDescription.isEmpty()) {
						log.info("  - Description preview: " + finalDescription.substring(0, Math.min(100, finalDescription.length())) + "...");
					}
					log.info("  - Tracks: " + (artistTracks != null ? artistTracks.size() : 0));
					log.info("========================================");
					
					// Only cache the result if we have a valid description
					// This prevents caching empty descriptions that would block regeneration
					if (!finalDescription.isEmpty()) {
						cachedArtistOfTheDay = result;
						cachedArtistDate = today;
						log.info("✓ Cached artist of the day with valid description");
					} else {
						log.info("✗ Not caching artist - description is empty (will regenerate on next request)");
					}
					
					@SuppressWarnings("unchecked")
					List<Map<String, Object>> cachedTracks = (List<Map<String, Object>>) result.get("tracks");
					log.info("Artist of the day: " + selectedArtist.get("username") + ", tracks in result: " + (cachedTracks != null ? cachedTracks.size() : 0));
					
					// If tracks are still empty, try fallback method directly
					if (cachedTracks == null || cachedTracks.isEmpty()) {
						log.warn("WARNING: Artist tracks are empty after getTracksFromArtist, trying fallback directly...");
						String accessToken = getAccessTokenForRequest();
						if (accessToken != null) {
							List<Map<String, Object>> fallbackTracks = getTracksFromArtistFallback(artistPermalink, 5, accessToken);
							if (fallbackTracks != null && !fallbackTracks.isEmpty()) {
								log.info("Fallback method returned " + fallbackTracks.size() + " tracks, updating result");
								result.put("tracks", fallbackTracks);
							} else {
								log.error("Fallback method also returned 0 tracks");
							}
						} else {
							log.error("Cannot use fallback: no access token available");
						}
					}
					
					return result;
				}
			}
		} catch (Exception e) {
			log.error("Error fetching featured artist: " + e.getMessage());
			e.printStackTrace();
		}
		return new HashMap<String, Object>();
	}

    /**
	 * Gets popular/trending tracks from SoundCloud's official chart playlists.
	 * Fetches tracks from multiple chart playlists and aggregates them.
	 * Prioritizes "all-music-genres" and "new-hot" playlists.
	 * 
	 * @param limit Maximum number of tracks to return
	 * @return List of popular/trending tracks from chart playlists
	 */
	@org.springframework.cache.annotation.Cacheable(value = "popularTracks", key = "#limit", unless = "#result == null || #result.isEmpty()")
	public List<Map<String, Object>> getPopularTracks(int limit) {
		try {
			// Use the playlist URN directly from the embed code: soundcloud:playlists:1714689261
			// This is the US Top 50 charts playlist: https://soundcloud.com/music-charts-us/sets/all-music-genres
			String playlistUrn = "soundcloud:playlists:1714689261";
			// Extract the playlist ID from the URN (the number after the last colon)
			String playlistId = playlistUrn.substring(playlistUrn.lastIndexOf(':') + 1);
			
			log.info("Fetching popular tracks from US chart playlist");
			log.info("Playlist URN: " + playlistUrn);
			log.info("Extracted playlist ID: " + playlistId);
			
			String accessToken = getAccessTokenForRequest();
			if (accessToken == null) {
				log.error("No access token available for popular tracks. User may need to authenticate.");
				return getPopularTracksFallback(limit);
			}
			
			try {
				// Try using the playlist ID directly first (simpler approach)
				log.info("Attempting to fetch tracks directly using playlist ID: " + playlistId);
				List<Map<String, Object>> playlistTracks = getTracksFromPlaylistById(playlistId, accessToken);
				
				if (playlistTracks != null && !playlistTracks.isEmpty()) {
					// Log the first few tracks to debug
					log.info("First " + Math.min(10, playlistTracks.size()) + " tracks from playlist (before limiting):");
					for (int i = 0; i < Math.min(10, playlistTracks.size()); i++) {
						Map<String, Object> track = playlistTracks.get(i);
						Object userObj = track.get("user");
						String artistName = "Unknown";
						if (userObj instanceof Map) {
							@SuppressWarnings("unchecked")
							Map<String, Object> user = (Map<String, Object>) userObj;
							artistName = (String) user.getOrDefault("username", "Unknown");
						}
						log.info("  Track " + (i + 1) + ": " + track.get("title") + " by " + artistName);
					}
					
					// Return the first 'limit' tracks in their original order (first tracks of the playlist)
					// Don't sort - the playlist order is already the chart order
					List<Map<String, Object>> topTracks = playlistTracks.stream()
						.limit(limit)
						.collect(java.util.stream.Collectors.toList());
					
					log.info("Fetched " + topTracks.size() + " first tracks from US chart playlist using ID (in original order)");
					return topTracks;
				}
				
				// If direct ID approach fails, try using the URN
				log.info("Direct ID approach returned no tracks, trying URN approach...");
				// URL-encode the URN for the API call (colon becomes %3A)
				// Use proper URL encoding for path segments (not form encoding)
				String encodedUrn = playlistUrn.replace(":", "%3A");
				String playlistUrl = soundCloudApiBaseUrl + "/playlists/" + encodedUrn;
				log.info("Fetching playlist from: " + playlistUrl);
				log.info("Original URN: " + playlistUrn);
				log.info("Encoded URN: " + encodedUrn);
				
				HttpHeaders headers = new HttpHeaders();
				headers.setBearerAuth(accessToken);
				headers.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
				headers.set("Accept", "application/json");
				HttpEntity<String> request = new HttpEntity<String>(headers);
				
				// First, get the playlist to verify it exists and get its tracks
				ResponseEntity<Map<String, Object>> playlistResponse;
				try {
					playlistResponse = restTemplate.exchange(
						playlistUrl,
						HttpMethod.GET,
						request,
						new ParameterizedTypeReference<Map<String, Object>>(){}
					);
				} catch (org.springframework.web.client.HttpClientErrorException e) {
					log.error("HTTP error fetching playlist: " + e.getStatusCode() + " - " + e.getMessage());
					log.error("Response body: " + e.getResponseBodyAsString());
					throw e;
				}
				
				if (playlistResponse.getStatusCode().is2xxSuccessful() && playlistResponse.getBody() != null) {
					Map<String, Object> playlist = playlistResponse.getBody();
					if (playlist == null) {
						log.error("Playlist response body is null");
						return getPopularTracksFallback(limit);
					}
					log.info("Successfully fetched playlist. Keys: " + playlist.keySet());
					
					// Get tracks from the playlist - they might be in a "tracks" field or we need to fetch them separately
					Object tracksObj = playlist.get("tracks");
					List<Map<String, Object>> playlistTracksFromResponse = new ArrayList<Map<String, Object>>();
					
					if (tracksObj instanceof List) {
						@SuppressWarnings("unchecked")
						List<Map<String, Object>> directTracks = (List<Map<String, Object>>) tracksObj;
						playlistTracksFromResponse = directTracks;
						log.info("Found " + playlistTracksFromResponse.size() + " tracks directly in playlist response");
					}

					else {
						// Tracks might not be included, try fetching them separately
						Object playlistIdFromResponseObj = playlist.get("id");

						if (playlistIdFromResponseObj != null) {
							String playlistIdFromResponse = String.valueOf(playlistIdFromResponseObj);
							log.info("Fetching tracks separately for playlist ID: " + playlistIdFromResponse);
							playlistTracksFromResponse = getTracksFromPlaylistById(playlistIdFromResponse, accessToken);
						}
					}

					if (playlistTracksFromResponse != null && !playlistTracksFromResponse.isEmpty()) {
						// Return the first 'limit' tracks in their original order (first tracks of the playlist)
						// Don't sort - the playlist order is already the chart order
						List<Map<String, Object>> topTracks = playlistTracksFromResponse.stream()
							.limit(limit)
							.collect(java.util.stream.Collectors.toList());
						
						log.info("Fetched " + topTracks.size() + " first tracks from US chart playlist (in original order)");
						return topTracks;
					} else {
						log.error("No tracks found in playlist response");
					}
				} else {
					log.error("Failed to fetch playlist. Status: " + playlistResponse.getStatusCode());
				}
			} catch (org.springframework.web.client.HttpClientErrorException e) {
				log.error("HTTP error fetching playlist URN " + playlistUrn + ": " + e.getStatusCode() + " - " + e.getMessage());
				log.error("Response body: " + e.getResponseBodyAsString());
				log.error("Attempted URL: " + soundCloudApiBaseUrl + "/playlists/" + playlistUrn.replace(":", "%3A"));
				e.printStackTrace();
			} catch (Exception e) {
				log.error("Failed to fetch from playlist URN " + playlistUrn + ": " + e.getMessage());
				log.error("Exception type: " + e.getClass().getSimpleName());
				e.printStackTrace();
			}
			
			// Fallback to alternative method if playlist fetch fails
			log.error("Falling back to alternative method for popular tracks");
			return getPopularTracksFallback(limit);
		} catch (Exception e) {
			log.error("Error fetching popular tracks from charts: " + e.getMessage());
			e.printStackTrace();
			// Fallback to old method
			return getPopularTracksFallback(limit);
		}
	}

    /**
	 * Gets a featured track using an alternative algorithm to avoid overlap with Popular Now.
	 * 
	 * Strategy: Selects from discovery tracks (high engagement, rising tracks) or from
	 * popular tracks positions 11-30 (avoiding top 10 which might overlap with Popular Now).
	 * Does NOT use Genre of the Day tracks to avoid redundancy.
	 * 
	 * @return A featured track or empty map if none available
	 */
	public Map<String, Object> getFeaturedTrack() {
		try {
			// Check if we have a cached track for today
			LocalDate today = LocalDate.now();

			if (cachedSongOfTheDay != null && cachedSongDate != null && cachedSongDate.equals(today)) {
				log.info("Returning cached song of the day: " + cachedSongOfTheDay.get("title") + " (cached on " + cachedSongDate + ")");

				return cachedSongOfTheDay;
			}

			// Primary Strategy: Discovery tracks (high engagement, rising tracks)
			// These are tracks with good engagement metrics but not necessarily in top charts
			log.info("Fetching Song of the Day from discovery tracks...");
			List<Map<String, Object>> discoveryTracks = getDiscoveryTracks(20);

			if (!discoveryTracks.isEmpty()) {
				// Use date-based seed to select a track consistently throughout the day
				long seed = today.toEpochDay();
				Random random = new Random(seed);
				int selectedIndex = random.nextInt(Math.min(discoveryTracks.size(), 10));
				Map<String, Object> selectedTrack = discoveryTracks.get(selectedIndex);

				// Fetch lyrics for the track (async/non-blocking)
				try {
					Object userObj = selectedTrack.get("user");

					if (userObj instanceof Map<?, ?> userMap) {
						@SuppressWarnings("unchecked")
						Map<String, Object> userMapTyped = (Map<String, Object>) userMap;
						String artist = (String) userMapTyped.getOrDefault("username", "");
						String title = (String) selectedTrack.getOrDefault("title", "");

						if (!artist.isEmpty() && !title.isEmpty()) {
							String lyrics = lyricsService.getLyrics(artist, title);

							if (lyrics != null && !lyrics.isEmpty())
								selectedTrack.put("lyrics", lyrics);
						}
					}
				}

				catch (Exception e) {
					log.error("Error fetching lyrics for featured track: " + e.getMessage());
					// Continue without lyrics - not critical
				}

				// Cache the result for today
				cachedSongOfTheDay = selectedTrack;
				cachedSongDate = today;

				log.info("Song of the day (from discovery): " + selectedTrack.get("title") + " (cached for " + today + ")");

				return selectedTrack;
			}

			// Fallback: Use popular tracks positions 11-30 (avoiding top 10 which might overlap with Popular Now)
			log.info("Discovery method returned no tracks, using popular tracks 11-30 as fallback...");
			List<Map<String, Object>> popularTracks = getPopularTracks(50);
			if (!popularTracks.isEmpty()) {
				// Select from tracks 11-30 (avoiding top 10 which might overlap with Popular Now)
				long seed = today.toEpochDay();
				Random random = new Random(seed);
				int startIndex = Math.min(10, popularTracks.size() - 1);
				int endIndex = Math.min(30, popularTracks.size());
				if (endIndex > startIndex) {
					int selectedIndex = startIndex + random.nextInt(endIndex - startIndex);
					Map<String, Object> selectedTrack = new HashMap<String, Object>(popularTracks.get(selectedIndex));
					
					// Fetch lyrics for the track (async/non-blocking)
					try {
						Object userObj = selectedTrack.get("user");
						if (userObj instanceof Map<?, ?> userMap) {
							@SuppressWarnings("unchecked")
							Map<String, Object> userMapTyped = (Map<String, Object>) userMap;
							String artist = (String) userMapTyped.getOrDefault("username", "");
							String title = (String) selectedTrack.getOrDefault("title", "");
							if (!artist.isEmpty() && !title.isEmpty()) {
								String lyrics = lyricsService.getLyrics(artist, title);
								if (lyrics != null && !lyrics.isEmpty()) {
									selectedTrack.put("lyrics", lyrics);
								}
							}
						}
					} catch (Exception e) {
						log.error("Error fetching lyrics for featured track: " + e.getMessage());
						// Continue without lyrics - not critical
					}
					
					cachedSongOfTheDay = selectedTrack;
					cachedSongDate = today;
					
					log.info("Song of the day (from popular tracks 11-30): " + selectedTrack.get("title") + " (cached for " + today + ")");
					return selectedTrack;
				} else if (popularTracks.size() > 0) {
					// If we don't have enough tracks for 11-30 range, use any available track
					int selectedIndex = random.nextInt(popularTracks.size());
					Map<String, Object> selectedTrack = new HashMap<String, Object>(popularTracks.get(selectedIndex));
					
					// Fetch lyrics for the track (async/non-blocking)
					try {
						Object userObj = selectedTrack.get("user");
						if (userObj instanceof Map<?, ?> userMap) {
							@SuppressWarnings("unchecked")
							Map<String, Object> userMapTyped = (Map<String, Object>) userMap;
							String artist = (String) userMapTyped.getOrDefault("username", "");
							String title = (String) selectedTrack.getOrDefault("title", "");
							if (!artist.isEmpty() && !title.isEmpty()) {
								String lyrics = lyricsService.getLyrics(artist, title);
								if (lyrics != null && !lyrics.isEmpty()) {
									selectedTrack.put("lyrics", lyrics);
								}
							}
						}
					} catch (Exception e) {
						log.error("Error fetching lyrics for featured track: " + e.getMessage());
						// Continue without lyrics - not critical
					}
					
					cachedSongOfTheDay = selectedTrack;
					cachedSongDate = today;
					
					log.info("Song of the day (from popular tracks, limited selection): " + selectedTrack.get("title") + " (cached for " + today + ")");
					return selectedTrack;
				}
			}
		} catch (Exception e) {
			log.error("Error fetching featured track: " + e.getMessage());
			e.printStackTrace();
		}
		return new HashMap<String, Object>();
	}

    // All private helpers they call (getDiscoveryTracks, getTracksFromGenreTag,
    // getGenreAliases, isEnglishTitle, getGenreDescription, getArtistDescription,
    // checkWikipediaEntry, getWikipediaDescription, checkGoogleKnowledgeGraph,
    // getGoogleKnowledgeGraphDescription, getSerpAPIDescription, getGroqDescription,
    // getTracksFromArtist, getTracksFromPopularTracksUrl, getTracksFromArtistByUserId,
    // getTracksFromArtistFallback, getTracksFromPlaylist, getTracksFromPlaylistById,
    // getPopularTracksFallback, getAccessTokenForRequest, getClientCredentialsToken,
    // getFeaturedGenre [legacy]) also move here.
    /**
	 * Gets a description for a music genre using Groq API.
	 * Uses context-aware prompts to ensure descriptions are about the music genre, not unrelated topics.
	 * Falls back to hardcoded descriptions if Groq API fails.
	 * 
	 * @param genreName The name of the genre
	 * @return A description of the genre
	 */
	private String getGenreDescription(String genreName) {
		// PRIORITY ORDER: Groq > Hardcoded > Generic
		log.info("Getting genre description for: " + genreName);
		
		// 1. Try Groq API first (highest priority) - ensures context-aware descriptions
		String groqDescription = getGroqDescription(genreName, "music genre");
		if (groqDescription != null && !groqDescription.trim().isEmpty()) {
			log.info("✓ Successfully got Groq description for genre: " + genreName);
			return groqDescription;
		}

		log.info("✗ Groq description failed for genre: " + genreName + ", using generic fallback");

		// Final fallback: generic description
		return genreName.substring(0, 1).toUpperCase() + genreName.substring(1)
				+ " is a diverse and evolving music genre with a rich history and dedicated fanbase.";
	}

    /**
	 * Gets popular tracks from a specific genre using SoundCloud's tag-based endpoint.
	 * 
	 * @param genreName The genre name (e.g., "wave", "electronic")
	 * @param limit Maximum number of tracks to return
	 * @return List of popular tracks from that genre
	 */
	private List<Map<String, Object>> getTracksFromGenreTag(String genreName, int limit) {
		try {
			String accessToken = getAccessTokenForRequest();
			if (accessToken == null) {
				log.error("No access token available for genre tag request.");
				return new ArrayList<Map<String, Object>>();
			}
			
		// Try using the resolve endpoint first for tag URLs (e.g., soundcloud.com/tags/ambient/popular-tracks)
		// If that fails, fall back to the direct /tracks?tags= endpoint
		String encodedGenre = java.net.URLEncoder.encode(genreName.toLowerCase(), "UTF-8");
		String tagUrl = "https://soundcloud.com/tags/" + encodedGenre + "/popular-tracks";
		
		log.info("Fetching tracks from genre tag: " + genreName);
		log.info("Encoded genre: " + encodedGenre);
		log.info("Tag URL: " + tagUrl);
		
		// First, try to resolve the tag URL
		String url = null;
		try {
			String resolveUrl = soundCloudApiBaseUrl + "/resolve?url=" + java.net.URLEncoder.encode(tagUrl, "UTF-8");
			log.info("Attempting to resolve tag URL: " + resolveUrl);
			
			HttpHeaders resolveHeaders = new HttpHeaders();
			resolveHeaders.setBearerAuth(accessToken);
			resolveHeaders.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
			resolveHeaders.set("Accept", "application/json");
			HttpEntity<String> resolveRequest = new HttpEntity<String>(resolveHeaders);
			
			ResponseEntity<Map<String, Object>> resolveResponse = restTemplate.exchange(
				resolveUrl,
				HttpMethod.GET,
				resolveRequest,
				new ParameterizedTypeReference<Map<String, Object>>(){}
			);
			
			if (resolveResponse.getStatusCode().is2xxSuccessful()) {
				Map<String, Object> resolved = resolveResponse.getBody();
				if (resolved == null) {
					log.info("Resolved tag response body is null");
				} else {
				Object kind = resolved.get("kind");
				if ("playlist".equals(kind) || "system-playlist".equals(kind)) {
					// If it resolves to a playlist, get tracks from the playlist
					Object playlistId = resolved.get("id");
					if (playlistId != null) {
						url = soundCloudApiBaseUrl + "/playlists/" + playlistId + "/tracks?limit=" + (limit * 10) + "&linked_partitioning=true";
						log.info("Resolved to playlist, using URL: " + url);
					}
				}
				}
			}
		}
        
        catch (Exception e) {
			log.info("Could not resolve tag URL, will try direct /tracks?tags= endpoint: " + e.getMessage());
		}

		// Fallback to direct /tracks?tags= endpoint if resolve didn't work
		if (url == null) {
			url = soundCloudApiBaseUrl + "/tracks?tags=" + encodedGenre + 
				"&limit=" + (limit * 10) + "&linked_partitioning=true";
			log.info("Using direct tracks endpoint: " + url);
		}
		
        try {
			HttpHeaders headers = new HttpHeaders();
				headers.setBearerAuth(accessToken);
				headers.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
				headers.set("Accept", "application/json");
				HttpEntity<String> request = new HttpEntity<String>(headers);
				
				// SoundCloud returns paginated responses as objects with "collection" field
				ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
					url, 
					HttpMethod.GET, 
					request, 
					new ParameterizedTypeReference<Map<String, Object>>(){}
				);
				
				log.info("Genre tag response status: " + response.getStatusCode());
				
				if (!response.getStatusCode().is2xxSuccessful()) {
					log.error("Genre tag API returned non-2xx status: " + response.getStatusCode());
					return new ArrayList<Map<String, Object>>();
				}
				
				Map<String, Object> responseBody = response.getBody();
				if (responseBody == null) {
					log.error("No response body from genre tag endpoint");
					return new ArrayList<Map<String, Object>>();
				}
				
				// Log response body keys for debugging
				log.info("Genre tag response body keys: " + responseBody.keySet());
				
				// Extract tracks from paginated response
				@SuppressWarnings("unchecked")
				List<Map<String, Object>> tracks = (List<Map<String, Object>>) responseBody.get("collection");
				
				// Log how many tracks were returned
				if (tracks != null) {
					log.info("Received " + tracks.size() + " tracks from API for genre: " + genreName);
					if (tracks.size() > 0) {
						// Log first track's tags for debugging
						Map<String, Object> firstTrack = tracks.get(0);
						Object firstTagList = firstTrack.get("tag_list");
						log.info("Sample track tags: " + firstTagList);
					}
				}
                
                else
					log.info("No tracks in collection (tracks is null)");
				
				if (tracks == null || tracks.isEmpty()) {
					// Try direct list format (some endpoints return arrays directly)
					if (responseBody instanceof List) {
						@SuppressWarnings("unchecked")
						List<Map<String, Object>> directTracks = (List<Map<String, Object>>) responseBody;
						if (directTracks != null && !directTracks.isEmpty()) {
							log.info("Found " + directTracks.size() + " tracks in direct list format");
							
							// Filter tracks: English titles only and genre must be in tags
							String genreLower = genreName.toLowerCase();
							// Normalize genre: remove spaces, hyphens, and special characters like "&"
							String genreNormalized = genreLower.replaceAll("[\\s&-]", "").replace("&", "");
							// Create genre aliases for common variations (e.g., "drum & bass" -> "dnb", "drumandbass")
							List<String> genreAliases = getGenreAliases(genreLower);
							List<Map<String, Object>> filteredDirectTracks = new ArrayList<Map<String, Object>>();
							
							for (Map<String, Object> track : directTracks) {
								// Check if title is in English
								Object titleObj = track.get("title");
								if (titleObj == null || !(titleObj instanceof String))
									continue;

								String title = (String) titleObj;
								if (!isEnglishTitle(title)) {
									log.info("  Filtered out (non-English): " + title);
									continue;
								}
								
								// Check if genre name appears in tag_list
								Object tagListObj = track.get("tag_list");
								if (tagListObj == null || !(tagListObj instanceof String)) {
									log.info("  Filtered out (no tags): " + title);
									continue;
								}
								String tagList = ((String) tagListObj).toLowerCase();
								
								// Check if genre name appears in tags (more flexible matching)
								String[] tags = tagList.split(",");
								boolean genreFound = false;
								for (String tag : tags) {
									String normalizedTag = tag.trim().toLowerCase();
									// Normalize tag: remove spaces, hyphens, and special characters
									String tagNormalized = normalizedTag.replaceAll("[\\s&-]", "").replace("&", "");
									
									// Use exact match on normalized strings OR check if tag contains genre name
									// This handles cases like "country music", "country pop", etc.
									if (normalizedTag.equals(genreLower) || tagNormalized.equals(genreNormalized) ||
										normalizedTag.contains(genreLower) || tagNormalized.contains(genreNormalized)) {
										genreFound = true;
										break;
									}
									
									// Also check against genre aliases
									for (String alias : genreAliases) {
										if (normalizedTag.equals(alias) || normalizedTag.contains(alias) ||
											tagNormalized.contains(alias.replaceAll("[\\s&-]", "").replace("&", ""))) {
											genreFound = true;
											break;
										}
									}
									if (genreFound)
                                        break;
								}
								
								if (!genreFound) {
									log.info("  Filtered out (genre not in tags): " + title + " | tags: " + tagList);
									continue;
								}
								
								log.info("  ✓ Included: " + title + " | tags: " + tagList);
								filteredDirectTracks.add(track);
							}
							
							log.info("Filtered direct tracks to " + filteredDirectTracks.size() + " with English titles and genre in tags (from " + directTracks.size() + " total)");
							
							return filteredDirectTracks.stream()
								.sorted((a, b) -> {
									long countA = ((Number) a.getOrDefault("playback_count", 0)).longValue();
									long countB = ((Number) b.getOrDefault("playback_count", 0)).longValue();
									return Long.compare(countB, countA);
								})
								.limit(limit)
								.collect(java.util.stream.Collectors.toList());
						}
					}
					log.error("No tracks in collection from genre tag endpoint");
					return new ArrayList<Map<String, Object>>();
				}
				
				log.info("Found " + tracks.size() + " tracks in collection");
				
				// Filter tracks: English titles only and genre must be in tags
				String genreLower = genreName.toLowerCase();
				// Normalize genre: remove spaces, hyphens, and special characters like "&"
				String genreNormalized = genreLower.replaceAll("[\\s&-]", "").replace("&", "");
				// Create genre aliases for common variations (e.g., "drum & bass" -> "dnb", "drumandbass")
				List<String> genreAliases = getGenreAliases(genreLower);
				List<Map<String, Object>> filteredTracks = new ArrayList<Map<String, Object>>();
				
				for (Map<String, Object> track : tracks) {
					// Check if title is in English
					Object titleObj = track.get("title");
					if (titleObj == null || !(titleObj instanceof String))
						continue;

					String title = (String) titleObj;
					if (!isEnglishTitle(title)) {
						log.info("  Filtered out (non-English): " + title);
						continue;
					}
					
					// Check if genre name appears in tag_list
					Object tagListObj = track.get("tag_list");
					if (tagListObj == null || !(tagListObj instanceof String)) {
						log.info("  Filtered out (no tags): " + title);
						continue;
					}
					String tagList = ((String) tagListObj).toLowerCase();
					
					// Check if genre name appears in tags (more flexible matching)
					String[] tags = tagList.split(",");
					boolean genreFound = false;
					for (String tag : tags) {
						String normalizedTag = tag.trim().toLowerCase();
						// Normalize tag: remove spaces, hyphens, and special characters
						String tagNormalized = normalizedTag.replaceAll("[\\s&-]", "").replace("&", "");
						
						// Use exact match on normalized strings OR check if tag contains genre name
						// This handles cases like "country music", "country pop", etc.
						if (normalizedTag.equals(genreLower) || tagNormalized.equals(genreNormalized) ||
							normalizedTag.contains(genreLower) || tagNormalized.contains(genreNormalized)) {
							genreFound = true;
							break;
						}
						
						// Also check against genre aliases
						for (String alias : genreAliases) {
							if (normalizedTag.equals(alias) || normalizedTag.contains(alias) ||
								tagNormalized.contains(alias.replaceAll("[\\s&-]", "").replace("&", ""))) {
								genreFound = true;
								break;
							}
						}
						if (genreFound)
                            break;
					}
					
					if (!genreFound) {
						log.info("  Filtered out (genre not in tags): " + title + " | tags: " + tagList);
						continue;
					}
					
					log.info("  ✓ Included: " + title + " | tags: " + tagList);
					filteredTracks.add(track);
				}
				
				log.info("Filtered to " + filteredTracks.size() + " tracks with English titles and genre in tags (from " + tracks.size() + " total)");
				
				// Sort by playback_count and limit
				return filteredTracks.stream()
					.sorted((a, b) -> {
						long countA = ((Number) a.getOrDefault("playback_count", 0)).longValue();
						long countB = ((Number) b.getOrDefault("playback_count", 0)).longValue();
						return Long.compare(countB, countA);
					})
					.limit(limit)
					.collect(java.util.stream.Collectors.toList());
			}
			
			catch (HttpClientErrorException e) {
				log.error("HTTP error for genre " + genreName + ": " + e.getStatusCode() + " - " + e.getMessage());
				return new ArrayList<Map<String, Object>>();
			}
	
			catch (Exception e) {
				log.error("Error fetching tracks for genre " + genreName + ": " + e.getMessage());
				e.printStackTrace();
				return new ArrayList<Map<String, Object>>();
			}
		}

		catch (Exception e) {
			log.error("Error fetching tracks from genre tag " + genreName + ": " + e.getMessage());
			e.printStackTrace();
			return new ArrayList<Map<String, Object>>();
		}
	}

    /**
	 * Gets an access token for API requests. Uses user's token if available, otherwise client credentials.
	 * 
	 * @return Access token string, or null if unavailable
	 */
	private String getAccessTokenForRequest() {
		// Try to use user's access token first
		var tokenOpt = tokenStore.getToken();
		if (tokenOpt.isPresent()) {
			Token token = tokenOpt.get();

			if (!token.isExpired())
				return token.getAccessToken();

            else {
				// Token is expired, try to refresh it
				try {
					String refreshToken = token.getRefreshToken();
					if (refreshToken != null && !refreshToken.isBlank()) {
						log.info("Token expired, attempting to refresh...");
						String newAccessToken = soundWrappedService.refreshAccessToken(refreshToken);

						if (newAccessToken != null)
							return newAccessToken;
					}
				}

                catch (Exception e) {
					log.info("Failed to refresh user token: " + e.getMessage());
					// Fall through to client credentials
				}
			}
		}

		// If user token not available or refresh failed, use client credentials token
		log.info("Using client credentials token for public endpoints");
		return getClientCredentialsToken();
	}

    /**
	 * Helper method to fetch tracks from a playlist by ID.
	 * @param playlistId The playlist ID
	 * @param accessToken The access token for authentication
	 * @return List of tracks from the playlist
	 */
	private List<Map<String, Object>> getTracksFromPlaylistById(String playlistId, String accessToken) {
		try {
			List<Map<String, Object>> allTracks = new ArrayList<Map<String, Object>>();
			String nextUrl = soundCloudApiBaseUrl + "/playlists/" + playlistId + "/tracks?limit=50&linked_partitioning=true";
			
			log.info("Fetching tracks from playlist ID: " + playlistId);
			
			HttpHeaders headers = new HttpHeaders();
			headers.setBearerAuth(accessToken);
			headers.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
			headers.set("Accept", "application/json");
			HttpEntity<String> request = new HttpEntity<String>(headers);
			
			// Fetch all tracks with pagination to ensure we get them in the correct order
			int maxPages = 3; // Limit to prevent infinite loops, but get enough tracks
			int pageCount = 0;
			
			while (nextUrl != null && pageCount < maxPages) {
				log.info("Fetching page " + (pageCount + 1) + " from: " + nextUrl);
				
				ResponseEntity<Map<String, Object>> tracksResponse = restTemplate.exchange(
					nextUrl,
					HttpMethod.GET,
					request,
					new ParameterizedTypeReference<Map<String, Object>>(){}
				);
				
				log.info("Tracks API response status: " + tracksResponse.getStatusCode());
				
				if (tracksResponse.getStatusCode().is2xxSuccessful() && tracksResponse.getBody() != null) {
					Map<String, Object> responseBody = tracksResponse.getBody();
					if (responseBody == null) {
						log.error("Tracks response body is null for playlist " + playlistId);
						break;
					}
					log.info("Tracks response body keys: " + responseBody.keySet());
					
					// Check if tracks are in a "collection" field (paginated response)
					@SuppressWarnings("unchecked")
					List<Map<String, Object>> tracks = (List<Map<String, Object>>) responseBody.get("collection");
					
					if (tracks == null || tracks.isEmpty()) {
						// Try direct list format
						if (responseBody instanceof List) {
							@SuppressWarnings("unchecked")
							List<Map<String, Object>> directTracks = (List<Map<String, Object>>) responseBody;
							tracks = directTracks;
						}
					}
					
					if (tracks != null && !tracks.isEmpty()) {
						allTracks.addAll(tracks);
						log.info("Fetched " + tracks.size() + " tracks from page " + (pageCount + 1) + ". Total so far: " + allTracks.size());
						
						// Check for next page URL
						Object nextHref = responseBody.get("next_href");
						if (nextHref != null && nextHref instanceof String) {
							nextUrl = (String) nextHref;
						} else {
							nextUrl = null;
						}
					} else {
						log.error("No tracks found in response for playlist " + playlistId + " on page " + (pageCount + 1));
						break;
					}
				} else {
					log.error("Failed to fetch tracks from playlist " + playlistId);
					log.error("Response status: " + tracksResponse.getStatusCode());
					break;
				}
				
				pageCount++;
			}
			
			if (!allTracks.isEmpty()) {
				log.info("Successfully fetched " + allTracks.size() + " total tracks from playlist ID: " + playlistId);
				// Return tracks in the order they were received (playlist order)
				return allTracks;
			} else {
				log.error("No tracks found in response for playlist " + playlistId);
			}
			
			return new ArrayList<Map<String, Object>>();
		} catch (Exception e) {
			log.error("Error fetching tracks from playlist ID " + playlistId + ": " + e.getMessage());
			e.printStackTrace();
			return new ArrayList<Map<String, Object>>();
		}
	}

    /**
	 * Gets a description for an artist based on their profile information.
	 * Generates AI-style descriptions similar to genre descriptions.
	 * Returns null if no verified information is available.
	 * 
	 * NEW CONDITIONS: Only generates description if artist has:
	 * - >= 10000 followers, OR
	 * - A Wikipedia entry, OR
	 * - A Google Search About section (indicated by substantial SoundCloud bio >100 chars)
	 * 
	 * @param artist Artist data from SoundCloud API
	 * @return A description of the artist, or null if no verified information is available
	 */
	private String getArtistDescription(Map<String, Object> artist) {
		log.info("========================================");
		log.info("getArtistDescription called");
		log.info("========================================");
		
		String username = (String) artist.getOrDefault("username", "");
		String fullName = (String) artist.getOrDefault("full_name", "");
		Object followersCountObj = artist.get("followers_count");
		long followersCount = followersCountObj instanceof Number ? ((Number) followersCountObj).longValue() : 0;
		Object trackCountObj = artist.get("track_count");
		long trackCount = trackCountObj instanceof Number ? ((Number) trackCountObj).longValue() : 0;
		
		log.info("  - Username: " + username);
		log.info("  - Full name: " + fullName);
		log.info("  - Followers: " + followersCount);
		log.info("  - Track count: " + trackCount);
		
		// Determine search terms for Wikipedia check
		// Try username first, then fullName, as username is more likely to match Wikipedia
		String searchTerm = username != null && !username.isEmpty() ? username : 
			(fullName != null && !fullName.isEmpty() ? fullName : null);
		
		log.info("  - Search term: " + searchTerm);
		
		// With SerpAPI, Wikipedia, and Google Knowledge Graph, we can try OpenAI for ANY artist
		// SerpAPI can find information about most artists, even if they don't have Wikipedia entries
		// or high follower counts. We'll let OpenAI decide if it can generate a description.
		
		// Optional: Check Wikipedia and Google KG for logging purposes (not required)
		boolean hasWikipediaEntry = false;
		boolean hasGoogleAboutSection = false;
		
		if (searchTerm != null) {
			log.info("  - Checking Wikipedia entry for: " + searchTerm);
			hasWikipediaEntry = checkWikipediaEntry(searchTerm);
			log.info("  - Has Wikipedia entry: " + hasWikipediaEntry);
			
			log.info("  - Checking Google Knowledge Graph for: " + searchTerm);
			hasGoogleAboutSection = checkGoogleKnowledgeGraph(searchTerm);
			log.info("  - Has Google KG entry: " + hasGoogleAboutSection);
		} else {
			log.info("  - Skipping Wikipedia/Google KG checks (search term is null)");
		}
		
		// Always try OpenAI - let it decide if it can generate a description
		// SerpAPI will provide comprehensive web search results even for obscure artists
		log.info("  ✓ Proceeding with OpenAI description generation for artist");
		log.info("  - Followers: " + followersCount);
		log.info("  - Has Wikipedia: " + hasWikipediaEntry);
		log.info("  - Has Google KG: " + hasGoogleAboutSection);
		log.info("  - Will use SerpAPI, Wikipedia, and Google KG for research");
		
		// PRIORITY ORDER: Groq API (free, with Wikipedia/Google KG/SerpAPI research)
		// We do NOT fall back to SoundCloud bio - Groq must generate the description
		
		// Use Groq API with Wikipedia, Google Knowledge Graph, and SerpAPI research
		if (searchTerm != null && !searchTerm.trim().isEmpty()) {
			log.info("  - Calling getGroqDescription for: " + searchTerm + " (music artist)");
			try {
				String groqDescription = getGroqDescription(searchTerm, "music artist");
				if (groqDescription != null && !groqDescription.trim().isEmpty()) {
					log.info("  ✓ Successfully got Groq description (length: " + groqDescription.length() + " chars)");
					log.info("  - Preview: " + groqDescription.substring(0, Math.min(100, groqDescription.length())) + "...");
					return groqDescription;
				} else {
					log.info("  ✗ Groq description returned null or empty");
					log.info("  - This could be due to:");
					log.info("    1. API key issues");
					log.info("    2. Rate limiting");
					log.info("    3. Insufficient information found");
					log.info("    4. API error");
				}
			} catch (Exception e) {
				log.info("  ✗ Exception during Groq description generation: " + e.getClass().getSimpleName());
				log.info("  - Message: " + e.getMessage());
				e.printStackTrace();
			}
		} else {
			log.info("  ✗ Search term is null or empty, cannot get Groq description");
			log.info("  - Username: " + username);
			log.info("  - Full name: " + fullName);
		}
		
		// Return null if Groq fails - no fallback to SoundCloud bio
		// This ensures we only show AI-generated descriptions based on verified sources
		log.info("  ✗ Returning null - description generation failed");
		return null;
	}

    /**
	 * Gets tracks from an artist by resolving their popular-tracks URL directly.
	 * Format: soundcloud.com/{permalink}/popular-tracks
	 */
	private List<Map<String, Object>> getTracksFromPopularTracksUrl(String artistPermalink, int limit) {
		log.info("========================================");
		log.info("getTracksFromPopularTracksUrl() called for permalink: " + artistPermalink + ", limit: " + limit);
		log.info("========================================");
		try {
			String accessToken = getAccessTokenForRequest();
			if (accessToken == null) {
				log.error("No access token available for popular-tracks URL request.");
				return new ArrayList<Map<String, Object>>();
			}
			
			// Construct the popular-tracks URL
			String popularTracksUrl = "https://soundcloud.com/" + artistPermalink + "/popular-tracks";
			String resolveUrl = soundCloudApiBaseUrl + "/resolve?url=" + java.net.URLEncoder.encode(popularTracksUrl, "UTF-8");
			log.info("Resolving popular-tracks URL: " + popularTracksUrl);
			
			HttpHeaders resolveHeaders = new HttpHeaders();
			resolveHeaders.setBearerAuth(accessToken);
			resolveHeaders.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
			resolveHeaders.set("Accept", "application/json");
			HttpEntity<String> resolveRequest = new HttpEntity<String>(resolveHeaders);
			
			ResponseEntity<Map<String, Object>> resolveResponse;
			try {
				resolveResponse = restTemplate.exchange(
					resolveUrl,
					HttpMethod.GET,
					resolveRequest,
					new ParameterizedTypeReference<Map<String, Object>>(){}
				);
			} catch (org.springframework.web.client.HttpClientErrorException e) {
				log.error("HTTP error resolving popular-tracks URL: " + e.getStatusCode() + " - " + e.getMessage());
				log.error("Response body: " + e.getResponseBodyAsString());
				return new ArrayList<Map<String, Object>>();
			} catch (Exception e) {
				log.error("Exception resolving popular-tracks URL: " + e.getClass().getSimpleName() + " - " + e.getMessage());
				e.printStackTrace();
				return new ArrayList<Map<String, Object>>();
			}
			
			log.info("Resolve response status: " + resolveResponse.getStatusCode());
			
			if (resolveResponse.getStatusCode().is2xxSuccessful()) {
				Map<String, Object> resolved = resolveResponse.getBody();
				if (resolved == null) {
					log.error("Resolved popular-tracks response body is null");
					return new ArrayList<Map<String, Object>>();
				}
				Object kind = resolved.get("kind");
				log.info("Resolved kind: " + kind);
				
				// If it resolves to a playlist, get tracks from the playlist
				if ("playlist".equals(kind) || "set".equals(kind)) {
					// First, check if tracks are directly in the resolved object
					@SuppressWarnings("unchecked")
					List<Map<String, Object>> directTracks = (List<Map<String, Object>>) resolved.get("tracks");
					if (directTracks != null && !directTracks.isEmpty()) {
						log.info("Found " + directTracks.size() + " tracks directly in resolved playlist");
						return directTracks.stream().limit(limit).collect(java.util.stream.Collectors.toList());
					}
					
					// If not, try to get tracks from the playlist ID
					Object playlistId = resolved.get("id");
					log.info("Resolved playlist ID: " + playlistId);
					if (playlistId != null) {
						String tracksUrl = soundCloudApiBaseUrl + "/playlists/" + playlistId + "/tracks?limit=" + limit + "&linked_partitioning=true";
						log.info("Fetching tracks from playlist URL: " + tracksUrl);
						
						HttpHeaders headers = new HttpHeaders();
						headers.setBearerAuth(accessToken);
						headers.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
						headers.set("Accept", "application/json");
						HttpEntity<String> request = new HttpEntity<String>(headers);
						
						// Try as paginated response with collection field
						ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
							tracksUrl,
							HttpMethod.GET,
							request,
							new ParameterizedTypeReference<Map<String, Object>>(){}
						);
						
						log.info("Tracks API response status: " + response.getStatusCode());
						
						if (response.getStatusCode().is2xxSuccessful()) {
							Map<String, Object> responseBody = response.getBody();
							if (responseBody == null) {
								log.error("Tracks response body is null for playlist URL: " + tracksUrl);
								return new ArrayList<Map<String, Object>>();
							}
							log.info("Tracks response body keys: " + responseBody.keySet());
							@SuppressWarnings("unchecked")
							List<Map<String, Object>> tracks = (List<Map<String, Object>>) responseBody.get("collection");
							
							if (tracks != null && !tracks.isEmpty()) {
								log.info("Found " + tracks.size() + " popular tracks from playlist");
								return tracks.stream().limit(limit).collect(java.util.stream.Collectors.toList());
							}
						}
					}
				} else {
					log.error("Resolved kind is not 'playlist' or 'set' for popular-tracks URL, kind: " + kind);
				}
			} else {
				log.error("Failed to resolve popular-tracks URL - status: " + resolveResponse.getStatusCode());
			}
			
			return new ArrayList<Map<String, Object>>();
			
		}

        catch (Exception e) {
			log.error("========================================");
			log.error("EXCEPTION in getTracksFromPopularTracksUrl for permalink: " + artistPermalink);
			log.error("Error: " + e.getMessage());
			log.error("========================================");
			e.printStackTrace();
			return new ArrayList<Map<String, Object>>();
		}
	}

    /**
	 * Fallback method to get popular tracks when chart playlists fail.
	 * Fetches tracks and sorts by playback_count.
	 */
	private List<Map<String, Object>> getPopularTracksFallback(int limit) {
		try {
			String accessToken = getAccessTokenForRequest();
			if (accessToken == null) {
				log.error("No access token available for popular tracks. User may need to authenticate.");
				return new ArrayList<Map<String, Object>>();
			}
			
			log.info("Using fallback method to fetch popular tracks");
			String url = soundCloudApiBaseUrl + "/tracks?limit=" + (limit * 3) + "&linked_partitioning=true";
			log.info("Fallback URL: " + url);
			
			HttpHeaders headers = new HttpHeaders();
			headers.setBearerAuth(accessToken);
			headers.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
			headers.set("Accept", "application/json");
			HttpEntity<String> request = new HttpEntity<String>(headers);
			
			// SoundCloud API returns paginated responses as objects with "collection" field, not direct arrays
			ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
				url, 
				HttpMethod.GET, 
				request, 
				new ParameterizedTypeReference<Map<String, Object>>(){}
			);
			
			log.info("Fallback response status: " + response.getStatusCode());
			Map<String, Object> responseBody = response.getBody();
			if (responseBody == null) {
				log.error("Fallback method: No response body from SoundCloud API");
				return new ArrayList<Map<String, Object>>();
			}
			
			// Extract tracks from paginated response
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> tracks = (List<Map<String, Object>>) responseBody.get("collection");
			if (tracks == null || tracks.isEmpty()) {
				log.error("Fallback method: No tracks in collection from SoundCloud API");
				log.error("Response keys: " + responseBody.keySet());
				return new ArrayList<Map<String, Object>>();
			}
			
			log.info("Fallback method: Retrieved " + tracks.size() + " tracks from SoundCloud");
			
			// Sort by playback_count descending and limit results
			List<Map<String, Object>> filteredTracks = tracks.stream()
				.filter(track -> {
					Object playbackCount = track.get("playback_count");
					return playbackCount != null && ((Number) playbackCount).longValue() > 100;
				})
				.sorted((a, b) -> {
					long countA = ((Number) a.getOrDefault("playback_count", 0)).longValue();
					long countB = ((Number) b.getOrDefault("playback_count", 0)).longValue();
					return Long.compare(countB, countA);
				})
				.limit(limit)
				.collect(java.util.stream.Collectors.toList());
			
			log.info("Fallback method: Returning " + filteredTracks.size() + " filtered tracks");
			return filteredTracks;
		} catch (Exception e) {
			log.error("Error in fallback method for popular tracks: " + e.getMessage());
			e.printStackTrace();
			return new ArrayList<Map<String, Object>>();
		}
	}

    /**
	 * Checks if an artist has a Wikipedia entry using the Wikipedia API.
	 * Uses the search API to find matching articles.
	 * 
	 * @param searchTerm The artist's name to search for
	 * @return true if a Wikipedia entry exists, false otherwise
	 */
	private boolean checkWikipediaEntry(String searchTerm) {
		log.info("    [checkWikipediaEntry] Checking for: " + searchTerm);
		try {
			// Wikipedia API endpoint for searching
			String encodedSearch = java.net.URLEncoder.encode(searchTerm, "UTF-8");
			String wikiUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/" + encodedSearch;
			log.info("    [checkWikipediaEntry] URL: " + wikiUrl);
			
			HttpHeaders headers = new HttpHeaders();
			headers.set("User-Agent", "SoundWrapped/1.0 (https://soundwrapped.com; contact@example.com)");
			headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
			HttpEntity<String> request = new HttpEntity<String>(headers);
			
			ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
				wikiUrl,
				HttpMethod.GET,
				request,
				new ParameterizedTypeReference<Map<String, Object>>() {}
			);
			
			Map<String, Object> responseBody = response.getBody();
			if (responseBody != null) {
				// Check if the response indicates a valid page (not a disambiguation or missing page)
				String type = (String) responseBody.get("type");
				// "standard" means a regular article exists
				// "disambiguation" means multiple pages exist (still counts as having an entry)
				if ("standard".equals(type) || "disambiguation".equals(type)) {
					return true;
				}
			}
		} catch (Exception e) {
			// If Wikipedia API call fails, silently return false
			// This prevents API failures from blocking the description generation
			log.info("[checkWikipediaEntry] Wikipedia check failed for '" + searchTerm + "': " + e.getMessage());
		}
		
		return false;
	}

    /**
	 * Checks if an entity has a Google Knowledge Graph entry (About section).
	 * Uses the Google Knowledge Graph Search API.
	 * 
	 * @param searchTerm The entity name to search for (artist name or genre name)
	 * @return true if a Knowledge Graph entry exists with detailed description, false otherwise
	 */
	private boolean checkGoogleKnowledgeGraph(String searchTerm) {
		log.info("[checkGoogleKnowledgeGraph] Checking for: " + searchTerm);
		try {
			// Google Knowledge Graph Search API endpoint
			String encodedQuery = java.net.URLEncoder.encode(searchTerm, "UTF-8");
			String kgUrl = "https://kgsearch.googleapis.com/v1/entities:search" +
				"?query=" + encodedQuery +
				"&key=" + googleKnowledgeGraphApiKey +
				"&limit=1" +
				"&indent=true";
			log.info("[checkGoogleKnowledgeGraph] URL: " + kgUrl.replace(googleKnowledgeGraphApiKey, "***"));
			
			HttpHeaders headers = new HttpHeaders();
			headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
			HttpEntity<String> request = new HttpEntity<String>(headers);
			
			ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
				kgUrl,
				HttpMethod.GET,
				request,
				new ParameterizedTypeReference<Map<String, Object>>() {}
			);
			
			Map<String, Object> responseBody = response.getBody();
			if (responseBody != null) {
				@SuppressWarnings("unchecked")
				List<Map<String, Object>> itemList = (List<Map<String, Object>>) responseBody.get("itemListElement");
				if (itemList != null && !itemList.isEmpty()) {
					// Check if the first result has a detailed description (About section)
					Map<String, Object> firstItem = itemList.get(0);
					@SuppressWarnings("unchecked")
					Map<String, Object> result = (Map<String, Object>) firstItem.get("result");
					if (result != null) {
						// Check for detailedDescription or description field
						@SuppressWarnings("unchecked")
						Map<String, Object> detailedDescription = (Map<String, Object>) result.get("detailedDescription");
						if (detailedDescription != null) {
							String articleBody = (String) detailedDescription.get("articleBody");
							if (articleBody != null && articleBody.length() > 50) {
								return true;
							}
						}
						// Also check for description field
						String description = (String) result.get("description");
						if (description != null && description.length() > 50) {
							return true;
						}
					}
				}
			}
		} catch (Exception e) {
			// If Google Knowledge Graph API call fails, silently return false
			// This prevents API failures from blocking the description generation
			log.info("[checkGoogleKnowledgeGraph] Google Knowledge Graph check failed for '" + searchTerm + "': " + e.getMessage());
		}
		
		return false;
	}

    /**
	 * Gets a description from Groq API (free tier) using research-first approach.
	 * 
	 * This method:
	 * 1. First conducts research using Wikipedia, Google Knowledge Graph, and SerpAPI
	 * 2. Collects all research results
	 * 3. Sends research results to Groq with a prompt to generate a description
	 * 4. Returns the generated description
	 * 
	 * Groq is free to use and provides fast inference. This approach ensures we have
	 * verified information before asking Groq to generate the description.
	 * 
	 * @param entityName The name of the entity (artist or genre)
	 * @param entityType The type of entity: "music genre" or "music artist"
	 * @return Description from Groq, or null if not found or API call fails
	 */
	@org.springframework.cache.annotation.Cacheable(value = "groqDescriptions", key = "#entityName.toLowerCase() + '|' + #entityType.toLowerCase()", unless = "#result == null || #result.isEmpty()")
	private String getGroqDescription(String entityName, String entityType) {		
		log.info("getGroqDescription called for: " + entityName + " (" + entityType + ")");
		log.info(" [GROQ] Using Groq API (free tier, fast inference)");

		// Diagnostic: Check Groq API key status
		log.info("  [DIAGNOSTIC] Initial Groq API key check:");
		log.info("  - @Value injected groqApiKey: " + (this.groqApiKey == null || this.groqApiKey.trim().isEmpty() ? "NULL/EMPTY" : "PRESENT (length: " + this.groqApiKey.length() + ")"));
		log.info("  - System property GROQ_API_KEY: " + (System.getProperty("GROQ_API_KEY") != null ? "PRESENT" : "NULL"));
		log.info("  - Environment variable GROQ_API_KEY: " + (System.getenv("GROQ_API_KEY") != null ? "PRESENT" : "NULL"));
		
		// Check if Groq API key is loaded - try multiple sources
		String apiKey = groqApiKey;
		if (apiKey == null || apiKey.trim().isEmpty()) {
			// Try to get from system property as fallback (set by Dotenv)
			String systemPropKey = System.getProperty("GROQ_API_KEY");
			if (systemPropKey != null && !systemPropKey.trim().isEmpty()) {
				apiKey = systemPropKey;
				log.info("  - Groq API key loaded from system property");
			} else {
				// Try environment variable as last resort
				String envKey = System.getenv("GROQ_API_KEY");
				if (envKey != null && !envKey.trim().isEmpty()) {
					apiKey = envKey;
					log.info("  - Groq API key loaded from environment variable");
				}
			}
		}
		
		if (apiKey == null || apiKey.trim().isEmpty()) {
			log.info("✗ Groq API key is not configured");
			log.info("  - Checked @Value injection: " + (this.groqApiKey == null || this.groqApiKey.trim().isEmpty() ? "not found" : "found"));
			log.info("  - Checked system property GROQ_API_KEY: " + (System.getProperty("GROQ_API_KEY") != null ? "found" : "not found"));
			log.info("  - Checked environment variable GROQ_API_KEY: " + (System.getenv("GROQ_API_KEY") != null ? "found" : "not found"));
			log.info("  - Please ensure GROQ_API_KEY is set in .env file or as environment variable");
			log.error("✗ Groq API key is not configured");
			return null;
		}
		log.info("  - Groq API key configured (length: " + apiKey.length() + ", starts with: " + apiKey.substring(0, Math.min(7, apiKey.length())) + "...)");
		
		// Get Groq base URL (defaults to OpenAI-compatible endpoint)
		String baseUrl = groqBaseUrl != null && !groqBaseUrl.trim().isEmpty() ? groqBaseUrl : "https://api.groq.com/openai/v1";
		log.info("  - Groq base URL: " + baseUrl);
		
		// Declare apiUrl outside try block so it's accessible in catch block
		String apiUrl = null;
		
		try {
			// Step 1: Conduct research first (Wikipedia, Google KG, SerpAPI)
			log.info("  [STEP 1] Conducting research for " + entityType + ": " + entityName);
			
			String searchTerm = entityName + " " + entityType;
			StringBuilder researchContext = new StringBuilder();
			
			// Get Wikipedia information
			log.info("  - Searching Wikipedia...");
			String wikiInfo = getWikipediaDescription(searchTerm);
			if (wikiInfo != null && !wikiInfo.trim().isEmpty()) {
				researchContext.append("Wikipedia Information:\n").append(wikiInfo).append("\n\n");
				log.info("  ✓ Found Wikipedia information (length: " + wikiInfo.length() + " chars)");
			} else {
				log.info("  ✗ No Wikipedia information found");
			}
			
			// Get Google Knowledge Graph information
			log.info("  - Searching Google Knowledge Graph...");
			String googleKGInfo = getGoogleKnowledgeGraphDescription(searchTerm);
			if (googleKGInfo != null && !googleKGInfo.trim().isEmpty()) {
				researchContext.append("Google Knowledge Graph Information:\n").append(googleKGInfo).append("\n\n");
				log.info("  ✓ Found Google KG information (length: " + googleKGInfo.length() + " chars)");
			} else {
				log.info("  ✗ No Google Knowledge Graph information found");
			}
			
			// Get SerpAPI web search information
			log.info("  - Searching web via SerpAPI...");
			String serpApiInfo = getSerpAPIDescription(searchTerm);
			if (serpApiInfo != null && !serpApiInfo.trim().isEmpty()) {
				researchContext.append("Web Search Information:\n").append(serpApiInfo).append("\n\n");
				log.info("  ✓ Found SerpAPI information (length: " + serpApiInfo.length() + " chars)");
			} else {
				log.info("  ✗ No SerpAPI information found");
			}
			
			// Check if we have any research data
			if (researchContext.length() == 0) {
				log.info("  ✗ No research data found from any source");
				return null;
			}
			
			// Step 2: Build prompt with research context
			log.info("  [STEP 2] Building prompt with research context (total length: " + researchContext.length() + " chars)");
			String prompt;
			if ("music genre".equals(entityType)) {
				prompt = String.format(
					"Based on the following research information, write a concise, informative paragraph (approximately 2-3 sentences, 50-100 words) about the music genre '%s'. " +
					"Focus specifically on the MUSIC GENRE, not any other meaning of the word. " +
					"Include: the genre's origins and history, key characteristics and sound, notable artists or subgenres, " +
					"and its influence on modern music. Write in an engaging, informative style suitable for a music discovery platform. " +
					"Write exactly one paragraph - do not use multiple paragraphs. Keep it concise and to the point.\n\n" +
					"Research Information:\n%s",
					entityName, researchContext.toString()
				);
			} else if ("music artist".equals(entityType)) {
				prompt = String.format(
					"Based on the following research information, write a concise, informative paragraph (approximately 2-3 sentences, 50-100 words) about the music artist '%s'. " +
					"Include: their background and career, musical style and genre, notable works or achievements, " +
					"and their influence on music. Write in an engaging, informative style suitable for a music discovery platform. " +
					"Write exactly one paragraph - do not use multiple paragraphs. Keep it concise and to the point.\n\n" +
					"Research Information:\n%s",
					entityName, researchContext.toString()
				);
			} else {
				log.error("Unknown entity type: " + entityType);
				return null;
			}
			
			// Step 3: Call Groq API with research context
			apiUrl = baseUrl + "/chat/completions";
			
			log.info("  [STEP 3] Calling Groq API to generate description");
			log.info("  - Groq API URL: " + apiUrl);
			log.info("  - API Key (first 10 chars): " + (apiKey != null && apiKey.length() > 10 ? apiKey.substring(0, 10) + "..." : "N/A"));
			
			// Build request body for Groq Chat API (simple chat completion, no function calling)
			// Using llama-3.3-70b-versatile (llama-3.1-70b-versatile was decommissioned)
			Map<String, Object> requestBody = new HashMap<String, Object>();
			requestBody.put("model", "llama-3.3-70b-versatile");
			List<Map<String, Object>> messages = new ArrayList<Map<String, Object>>();
			Map<String, Object> userMessage = new HashMap<String, Object>();
			userMessage.put("role", "user");
			userMessage.put("content", prompt);
			messages.add(userMessage);
			requestBody.put("messages", messages);
			requestBody.put("temperature", 0.7);
			requestBody.put("max_tokens", 150); // Reduced for shorter descriptions (50-100 words)
			
			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.APPLICATION_JSON);
			headers.setBearerAuth(apiKey);
			HttpEntity<Map<String, Object>> request = new HttpEntity<Map<String, Object>>(requestBody, headers);
			
			log.info("  - Making HTTP POST request to Groq...");
			log.info("  - Request Body: " + requestBody);
			
			ResponseEntity<Map<String, Object>> response;
			try {
				response = restTemplate.exchange(
					apiUrl,
					HttpMethod.POST,
					request,
					new ParameterizedTypeReference<Map<String, Object>>() {}
				);
				log.info("  - Groq API call completed successfully");
			}

			catch (Exception apiException) {
				log.error("  ✗ EXCEPTION DURING API CALL:");
				log.error("  - Exception type: " + apiException.getClass().getName());
				log.error("  - Exception message: " + apiException.getMessage());

				if (apiException instanceof org.springframework.web.client.HttpClientErrorException) {
					org.springframework.web.client.HttpClientErrorException httpEx = (org.springframework.web.client.HttpClientErrorException) apiException;
					log.error("  - HTTP Status: " + httpEx.getStatusCode());
					String responseBody = httpEx.getResponseBodyAsString();
					log.error("  - Response Body: " + responseBody);
					log.error("  ✗ HTTP ERROR: " + httpEx.getStatusCode() + " - " + responseBody);
				}

				apiException.printStackTrace();
				throw apiException; // Re-throw to be caught by outer catch blocks
			}

			log.info("  - Groq API response status: " + response.getStatusCode());
				
				Map<String, Object> responseBody = response.getBody();
				if (responseBody == null) {
					log.error("  ✗ Groq response body is null");
					return null;
				}
				
				// Check for errors
				if (responseBody.containsKey("error")) {
					@SuppressWarnings("unchecked")
					Map<String, Object> error = (Map<String, Object>) responseBody.get("error");
					log.error("  ✗ Groq API error: " + error);
					return null;
				}
				
				@SuppressWarnings("unchecked")
				List<Map<String, Object>> choices = (List<Map<String, Object>>) responseBody.get("choices");
				if (choices == null || choices.isEmpty()) {
					log.error("  ✗ No choices in Groq response");
					return null;
				}
				
				Map<String, Object> firstChoice = choices.get(0);
				
				// Check finish_reason
				Object finishReason = firstChoice.get("finish_reason");
				if (finishReason != null) {
					log.info("  - Finish reason: " + finishReason);
					if ("content_filter".equals(finishReason)) {
						log.error("  ✗ Response was filtered by content filter");
						return null;
					}
				}
				
				@SuppressWarnings("unchecked")
				Map<String, Object> message = (Map<String, Object>) firstChoice.get("message");
				if (message == null) {
					log.error("  ✗ No message in Groq response choice");
					return null;
				}
				
				// Get the content from the message
				Object contentObj = message.get("content");
				String text = null;
				
				log.info("  - Checking response content from Groq...");
				log.info("  - Content object type: " + (contentObj != null ? contentObj.getClass().getName() : "null"));
				
				// Handle content
				if (contentObj != null) {
					if (contentObj instanceof String) {
						text = (String) contentObj;
						log.info("  - Content is string, length: " + (text != null ? text.length() : 0));
						if (text != null && text.length() > 0) {
							log.info("  - Content preview: " + text.substring(0, Math.min(200, text.length())) + "...");
						}
					} else {
						log.info("  - Content is not a string, converting...");
						text = contentObj.toString();
					}
				} else {
					log.info("  - Content object is null");
				}
				
				if (text != null && text.trim().length() > 20) {
					String trimmed = text.trim().toLowerCase();
					// Check if Groq indicates it doesn't have information
					if (trimmed.contains("i don't have") || trimmed.contains("i don't know") || 
						trimmed.contains("not enough information") || trimmed.contains("unable to find") ||
						trimmed.contains("no specific information") || trimmed.contains("limited information") ||
						trimmed.contains("i cannot provide") || trimmed.contains("i'm unable to")) {
						log.error("  ✗ Groq indicated no information available for '" + entityName + "'");
						return null;
					}
					
					String originalText = text.trim();
					if (originalText.length() > 1000) {
						int lastPeriod = originalText.lastIndexOf('.', 1000);
						if (lastPeriod > 500) {
							return originalText.substring(0, lastPeriod + 1);
						}
						return originalText.substring(0, 997) + "...";
					}
					
					log.info("  ✓ Successfully got Groq description (length: " + originalText.length() + " chars)");
					log.info("  - Preview: " + originalText.substring(0, Math.min(150, originalText.length())) + "...");
					return originalText;
				} else {
					if (text == null) {
						log.error("  ✗ Groq response text is null");
					} else {
						log.error("  ✗ Groq response text is too short (length: " + text.trim().length() + ", minimum: 20)");
						log.error("  - Text content: '" + text + "'");
					}
					return null;
				}
		} catch (HttpClientErrorException e) {			
			log.info("✗ HTTP ERROR calling Groq API for '" + entityName + "'");
			log.info("Status Code: " + e.getStatusCode());
			log.info("Status Text: " + e.getStatusText());
			log.info("Message: " + e.getMessage());
			
			log.error("✗ HTTP ERROR calling Groq API for '" + entityName + "'");
			log.error("Status Code: " + e.getStatusCode());
			log.error("Status Text: " + e.getStatusText());
			log.error("Message: " + e.getMessage());
			if (e.getResponseBodyAsString() != null) {
				String responseBody = e.getResponseBodyAsString();
				log.info("Response Body: " + responseBody);
				log.error("Response Body: " + responseBody);
				
				// Check for common API key errors
				if (responseBody.contains("API key not valid") || responseBody.contains("invalid API key") || 
					responseBody.contains("Incorrect API key") || responseBody.contains("Invalid API key")) {
					log.info("");
					log.info("⚠️  API KEY ERROR DETECTED!");
					log.info("The Groq API key appears to be invalid or not properly configured.");
					log.info("Please check:");
					log.info("1. The API key is correct in your .env file");
					log.info("2. The Groq API key is valid (get one at https://console.groq.com/api-keys)");
					log.info("3. The API key has the necessary permissions");
					log.info("4. Generate a new API key if needed");
					log.info("");
					log.error("");
					log.error("⚠️  API KEY ERROR DETECTED!");
					log.error("The Groq API key appears to be invalid or not properly configured.");
					log.error("Please check:");
					log.error("1. The API key is correct in your .env file");
					log.error("2. The Groq API key is valid (get one at https://console.groq.com/api-keys)");
					log.error("3. The API key has the necessary permissions");
					log.error("4. Generate a new API key if needed");
					log.error("");
				}
			}
			if (apiUrl != null) {
				log.error("Request URL: " + apiUrl);
			} else {
				log.error("Request URL: (not set - error occurred before URL construction)");
			}
			log.error("Full Stack Trace:");
			e.printStackTrace();
		} catch (org.springframework.web.client.RestClientException e) {
			// Catch RestClientException (parent of HttpClientErrorException)
			log.info("✗ REST CLIENT EXCEPTION calling Groq API for '" + entityName + "'");
			log.info("Exception Type: " + e.getClass().getName());
			log.info("Message: " + e.getMessage());
			log.info("Full Stack Trace:");
			e.printStackTrace();
			log.error("✗ REST CLIENT EXCEPTION calling Groq API for '" + entityName + "'");
			log.error("Exception Type: " + e.getClass().getName());
			log.error("Message: " + e.getMessage());
			log.error("Full Stack Trace:");
			e.printStackTrace();
		} catch (Exception e) {
			log.info("✗ GENERAL EXCEPTION calling Groq API for '" + entityName + "'");
			log.info("Exception Type: " + e.getClass().getName());
			log.info("Message: " + e.getMessage());
			log.info("Full Stack Trace:");
			e.printStackTrace();
		}
		}
		
		log.error("✗ Returning null - Groq description generation failed for: " + entityName);
		return null;
	}

    /**
	 * Gets a description from Wikipedia for an artist.
	 * Tries multiple name variations to find the correct Wikipedia page.
	 * Handles cases like "osamason" -> "OsamaSon" by trying various capitalizations.
	 * 
	 * @param searchTerm The artist's name to search for
	 * @return Description from Wikipedia, or null if not found
	 */
	private String getWikipediaDescription(String searchTerm) {
		// Build list of search variations to try
		java.util.List<String> searchVariations = new java.util.ArrayList<String>();
		
		// Add original search term
		searchVariations.add(searchTerm);
		
		// Add title case (first letter uppercase, rest lowercase)
		if (searchTerm.length() > 0) {
			searchVariations.add(searchTerm.substring(0, 1).toUpperCase() + searchTerm.substring(1).toLowerCase());
		}
		
		// Add all lowercase
		searchVariations.add(searchTerm.toLowerCase());
		
		// Add all uppercase
		searchVariations.add(searchTerm.toUpperCase());
		
		// For names that might have mixed case (like "osamason" -> "OsamaSon")
		// Try camelCase variations if the name contains common suffixes
		String lower = searchTerm.toLowerCase();
		if (lower.contains("son")) {
			int sonIndex = lower.indexOf("son");
			if (sonIndex > 0) {
				// Try "OsamaSon" style: capitalize first letter and the "Son" part
				String beforeSon = lower.substring(0, sonIndex);
				String sonPart = lower.substring(sonIndex);
				String camelCase = (beforeSon.length() > 0 ? beforeSon.substring(0, 1).toUpperCase() : "") +
					(beforeSon.length() > 1 ? beforeSon.substring(1) : "") +
					(sonPart.length() > 0 ? sonPart.substring(0, 1).toUpperCase() : "") +
					(sonPart.length() > 1 ? sonPart.substring(1) : "");
				searchVariations.add(camelCase);
			}
		}
		
		// Also try with common suffixes like "rapper", "musician" appended
		// This helps when the Wikipedia page title includes the profession
		searchVariations.add(searchTerm + " (rapper)");
		searchVariations.add(searchTerm + " (musician)");
		if (searchTerm.length() > 0) {
			String titleCase = searchTerm.substring(0, 1).toUpperCase() + searchTerm.substring(1).toLowerCase();
			searchVariations.add(titleCase + " (rapper)");
			searchVariations.add(titleCase + " (musician)");
		}
		
		// Remove duplicates
		java.util.Set<String> uniqueVariations = new java.util.LinkedHashSet<String>(searchVariations);
		
		for (String variation : uniqueVariations) {
			try {
				String encodedSearch = java.net.URLEncoder.encode(variation, "UTF-8");
				String wikiUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/" + encodedSearch;
				
				HttpHeaders headers = new HttpHeaders();
				headers.set("User-Agent", "SoundWrapped/1.0 (https://soundwrapped.com; contact@example.com)");
				headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
				HttpEntity<String> request = new HttpEntity<String>(headers);
				
				ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
					wikiUrl,
					HttpMethod.GET,
					request,
					new ParameterizedTypeReference<Map<String, Object>>() {}
				);
				
				Map<String, Object> responseBody = response.getBody();
				if (responseBody != null) {
					String type = (String) responseBody.get("type");
					// Only use "standard" type (not disambiguation)
					if ("standard".equals(type)) {
						String extract = (String) responseBody.get("extract");
						if (extract != null && extract.length() > 50) {
							// Return the full extract paragraph (Wikipedia's extract is already a concise summary)
							// Only truncate if it's extremely long (over 1000 chars) to prevent UI issues
							if (extract.length() > 1000) {
								// Try to truncate at a sentence boundary near 1000 chars
								int lastPeriod = extract.lastIndexOf('.', 1000);
								if (lastPeriod > 500) {
									return extract.substring(0, lastPeriod + 1);
								}
								// If no good sentence boundary, truncate at 997 chars
								return extract.substring(0, 997) + "...";
							}
							return extract.trim();
						}
					}
				}
			} catch (Exception e) {
				// Continue to next variation if this one fails
				continue;
			}
		}
		
		return null;
	}

    /**
	 * Searches the web using SerpAPI for comprehensive information about an entity.
	 * Extracts knowledge graph, answer box, organic results, and related questions.
	 * 
	 * @param searchTerm The search term (with "music artist" or "music genre" appended)
	 * @return Formatted search results combining knowledge graph, answer box, and top organic results, or null if not found
	 */
	private String getSerpAPIDescription(String searchTerm) {
		log.info("========================================");
		log.info("SerpAPI search called for: " + searchTerm);
		log.info("========================================");
		
		// Check if API key is configured
		if (serpApiKey == null || serpApiKey.trim().isEmpty()) {
			// Try to get from system property or environment variable
			String systemPropKey = System.getProperty("SERPAPI_API_KEY");
			if (systemPropKey != null && !systemPropKey.trim().isEmpty()) {
				serpApiKey = systemPropKey;
				log.info("  - SerpAPI key loaded from system property");
			} else {
				String envKey = System.getenv("SERPAPI_API_KEY");
				if (envKey != null && !envKey.trim().isEmpty()) {
					serpApiKey = envKey;
					log.info("  - SerpAPI key loaded from environment variable");
				}
			}
		}
		
		if (serpApiKey == null || serpApiKey.trim().isEmpty()) {
			log.error("✗ SerpAPI key is not configured");
			return null;
		}
		
		try {
			String encodedQuery = java.net.URLEncoder.encode(searchTerm, "UTF-8");
			String serpApiUrl = "https://serpapi.com/search.json" +
				"?q=" + encodedQuery +
				"&api_key=" + serpApiKey +
				"&engine=google" +
				"&num=5"; // Get top 5 organic results
			
			log.info("  - SerpAPI URL: " + serpApiUrl.replace(serpApiKey, "***"));
			
			HttpHeaders headers = new HttpHeaders();
			headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
			HttpEntity<String> request = new HttpEntity<String>(headers);
			
			ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
				serpApiUrl,
				HttpMethod.GET,
				request,
				new ParameterizedTypeReference<Map<String, Object>>() {}
			);
			
			log.info("  - SerpAPI response status: " + response.getStatusCode());
			
			Map<String, Object> responseBody = response.getBody();
			if (responseBody == null) {
				log.info("  ✗ SerpAPI response body is null");
				return null;
			}
			
			StringBuilder result = new StringBuilder();
			
			// Extract Knowledge Graph (if available)
			@SuppressWarnings("unchecked")
			Map<String, Object> knowledgeGraph = (Map<String, Object>) responseBody.get("knowledge_graph");
			if (knowledgeGraph != null) {
				String description = (String) knowledgeGraph.get("description");
				if (description != null && !description.trim().isEmpty()) {
					result.append("Knowledge Graph: ").append(description).append("\n\n");
					log.info("  ✓ Found Knowledge Graph description");
				}
				
				// Get extended description if available
				@SuppressWarnings("unchecked")
				Map<String, Object> descriptionSource = (Map<String, Object>) knowledgeGraph.get("description_source");
				if (descriptionSource != null) {
					String link = (String) descriptionSource.get("link");
					if (link != null) {
						result.append("Source: ").append(link).append("\n\n");
						log.info("  ✓ Found Knowledge Graph source");
					}
				}
			}
			
			// Extract Answer Box (if available)
			@SuppressWarnings("unchecked")
			Map<String, Object> answerBox = (Map<String, Object>) responseBody.get("answer_box");
			if (answerBox != null) {
				String answer = (String) answerBox.get("answer");
				if (answer != null && !answer.trim().isEmpty()) {
					result.append("Quick Facts: ").append(answer).append("\n\n");
					log.info("  ✓ Found Answer Box");
				}
				
				String snippet = (String) answerBox.get("snippet");
				if (snippet != null && !snippet.trim().isEmpty()) {
					result.append("Details: ").append(snippet).append("\n\n");
					log.info("  ✓ Found Answer Box details");
				}
			}
			
			// Extract top organic results (snippets)
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> organicResults = (List<Map<String, Object>>) responseBody.get("organic_results");
			if (organicResults != null && !organicResults.isEmpty()) {
				result.append("Additional Information:\n");
				int count = Math.min(3, organicResults.size()); // Get top 3 results
				for (int i = 0; i < count; i++) {
					Map<String, Object> resultItem = organicResults.get(i);
					String snippet = (String) resultItem.get("snippet");
					if (snippet != null && !snippet.trim().isEmpty()) {
						result.append("- ").append(snippet).append("\n");
					}
				}
				log.info("  ✓ Found " + count + " organic results");
			}
			
			// Extract related questions if available
			@SuppressWarnings("unchecked")
			List<Map<String, Object>> relatedQuestions = (List<Map<String, Object>>) responseBody.get("related_questions");
			if (relatedQuestions != null && !relatedQuestions.isEmpty()) {
				result.append("\nRelated Questions:\n");
				int count = Math.min(2, relatedQuestions.size()); // Get top 2 questions
				for (int i = 0; i < count; i++) {
					Map<String, Object> question = relatedQuestions.get(i);
					String questionText = (String) question.get("question");
					String questionSnippet = (String) question.get("snippet");
					if (questionText != null && !questionText.trim().isEmpty()) {
						result.append("Q: ").append(questionText);
						if (questionSnippet != null && !questionSnippet.trim().isEmpty()) {
							result.append("\nA: ").append(questionSnippet);
						}
						result.append("\n");
					}
				}
				log.info("  ✓ Found " + count + " related questions");
			}
			
			String finalResult = result.toString().trim();
			if (finalResult.isEmpty()) {
				log.info("  ✗ No information extracted from SerpAPI response");
				return null;
			}
			
			log.info("  ✓ SerpAPI search successful (result length: " + finalResult.length() + " chars)");
			return finalResult;
			
		} catch (HttpClientErrorException e) {
			log.error("  ✗ HTTP ERROR calling SerpAPI for '" + searchTerm + "'");
			log.error("Status Code: " + e.getStatusCode());
			log.error("Response Body: " + e.getResponseBodyAsString());
			return null;
		} catch (Exception e) {
			log.error("  ✗ Exception calling SerpAPI for '" + searchTerm + "': " + e.getMessage());
			e.printStackTrace();
			return null;
		}
	}

    /**
	 * Gets a description from Google Knowledge Graph for an entity (artist or genre).
	 * 
	 * @param searchTerm The entity name to search for
	 * @return Description from Knowledge Graph, or null if not found
	 */
	private String getGoogleKnowledgeGraphDescription(String searchTerm) {
		try {
			// Google Knowledge Graph Search API endpoint
			String encodedQuery = java.net.URLEncoder.encode(searchTerm, "UTF-8");
			String kgUrl = "https://kgsearch.googleapis.com/v1/entities:search" +
				"?query=" + encodedQuery +
				"&key=" + googleKnowledgeGraphApiKey +
				"&limit=1" +
				"&indent=true";
			
			HttpHeaders headers = new HttpHeaders();
			headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
			HttpEntity<String> request = new HttpEntity<String>(headers);
			
			ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
				kgUrl,
				HttpMethod.GET,
				request,
				new ParameterizedTypeReference<Map<String, Object>>() {}
			);
			
			Map<String, Object> responseBody = response.getBody();
			if (responseBody != null) {
				@SuppressWarnings("unchecked")
				List<Map<String, Object>> itemList = (List<Map<String, Object>>) responseBody.get("itemListElement");
				if (itemList != null && !itemList.isEmpty()) {
					Map<String, Object> firstItem = itemList.get(0);
					@SuppressWarnings("unchecked")
					Map<String, Object> result = (Map<String, Object>) firstItem.get("result");
					if (result != null) {
						// Try to get detailedDescription first (more comprehensive)
						@SuppressWarnings("unchecked")
						Map<String, Object> detailedDescription = (Map<String, Object>) result.get("detailedDescription");
						if (detailedDescription != null) {
							String articleBody = (String) detailedDescription.get("articleBody");
							if (articleBody != null && articleBody.length() > 50) {
								// Return the full articleBody paragraph
								// Only truncate if it's extremely long (over 1000 chars) to prevent UI issues
								if (articleBody.length() > 1000) {
									// Try to truncate at a sentence boundary near 1000 chars
									int lastPeriod = articleBody.lastIndexOf('.', 1000);
									if (lastPeriod > 500) {
										return articleBody.substring(0, lastPeriod + 1);
									}
									// If no good sentence boundary, truncate at 997 chars
									return articleBody.substring(0, 997) + "...";
								}
								return articleBody.trim();
							}
						}
						// Fallback to description field
						String description = (String) result.get("description");
						if (description != null && description.length() > 50) {
							// Return the full description
							return description.trim();
						}
					}
				}
			}
		} catch (Exception e) {
			// If Google Knowledge Graph API call fails, return null
			log.info("[checkGoogleKnowledgeGraph] Google Knowledge Graph description fetch failed for '" + searchTerm + "': " + e.getMessage());
		}
		
		return null;
	}

    /**
	 * Get genre aliases for flexible tag matching.
	 * Handles common variations like "drum & bass" -> "dnb", "drumandbass", etc.
	 */
	private List<String> getGenreAliases(String genreName) {
		List<String> aliases = new ArrayList<String>();
		String lower = genreName.toLowerCase();
		
		// Add the original genre name
		aliases.add(lower);
		
		// Handle "drum & bass" variations
		if (lower.contains("drum") && lower.contains("bass")) {
			aliases.add("dnb");
			aliases.add("drumandbass");
			aliases.add("drum n bass");
			aliases.add("jungle"); // Related genre
		}
		
		// Handle "r&b" variations
		if (lower.equals("r&b") || lower.equals("r and b")) {
			aliases.add("rnb");
			aliases.add("randb");
			aliases.add("rhythm and blues");
		}
		
		// Handle "lo-fi" variations
		if (lower.contains("lo-fi") || lower.contains("lofi")) {
			aliases.add("lofi");
			aliases.add("lo fi");
			aliases.add("lowfi");
		}
		
		// Handle "hip-hop" variations
		if (lower.contains("hip") && lower.contains("hop")) {
			aliases.add("hiphop");
			aliases.add("hip hop");
		}
		
		return aliases;
	}

    /**
	 * Checks if a track title is in English.
	 * Uses a simple heuristic: if the title contains mostly ASCII characters, it's likely English.
	 * 
	 * @param title The track title
	 * @return true if title appears to be in English
	 */
	private boolean isEnglishTitle(String title) {
		if (title == null || title.isEmpty()) {
			return false;
		}
		
		// Count ASCII characters (0-127) vs non-ASCII characters
		int asciiCount = 0;
		int nonAsciiCount = 0;
		
		for (char c : title.toCharArray()) {
			if (c <= 127) {
				asciiCount++;
			} else {
				nonAsciiCount++;
			}
		}
		
		// If more than 10% non-ASCII characters, likely not English
		int totalChars = asciiCount + nonAsciiCount;
		if (totalChars == 0) {
			return false;
		}
		
		double nonAsciiRatio = (double) nonAsciiCount / totalChars;
		return nonAsciiRatio < 0.1; // Allow up to 10% non-ASCII (for special characters, emojis, etc.)
	}

    /**
	 * Gets discovery tracks - tracks with high engagement that may not be in top charts.
	 * Fetches tracks and sorts by engagement metrics (likes, reposts, comments) rather than just playback count.
	 * This helps discover rising tracks that aren't necessarily in the top 50 chart.
	 * 
	 * @param limit Maximum number of tracks to return
	 * @return List of discovery tracks sorted by engagement
	 */
	private List<Map<String, Object>> getDiscoveryTracks(int limit) {
		try {
			String accessToken = getAccessTokenForRequest();
			if (accessToken == null) {
				log.error("No access token available for discovery tracks.");
				return new ArrayList<Map<String, Object>>();
			}
			
			// Fetch a larger set of tracks to find ones with good engagement
			// We'll sort by engagement score rather than just playback count
			String url = soundCloudApiBaseUrl + "/tracks?limit=" + (limit * 5) + 
				"&linked_partitioning=true";
			
			log.info("Fetching discovery tracks from: " + url);
			
			HttpHeaders headers = new HttpHeaders();
			headers.setBearerAuth(accessToken);
			headers.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
			headers.set("Accept", "application/json");
			HttpEntity<String> request = new HttpEntity<String>(headers);
			
			ResponseEntity<Map<String, Object>> response = restTemplate.exchange(
				url,
				HttpMethod.GET,
				request,
				new ParameterizedTypeReference<Map<String, Object>>(){}
			);
			
			if (response.getStatusCode().is2xxSuccessful()) {
				Map<String, Object> responseBody = response.getBody();
				if (responseBody == null) {
					log.error("Discovery tracks response body is null");
					return new ArrayList<Map<String, Object>>();
				}
				@SuppressWarnings("unchecked")
				List<Map<String, Object>> tracks = (List<Map<String, Object>>) responseBody.get("collection");
				
				if (tracks != null && !tracks.isEmpty()) {
					// Filter for tracks with good engagement and sort by engagement score
					// This helps discover tracks that are rising but not necessarily charting
					List<Map<String, Object>> filteredTracks = tracks.stream()
						.filter(track -> {
							// Only include tracks with some engagement
							long likes = ((Number) track.getOrDefault("favoritings_count", 0)).longValue();
							long reposts = ((Number) track.getOrDefault("reposts_count", 0)).longValue();
							long comments = ((Number) track.getOrDefault("comment_count", 0)).longValue();
							long plays = ((Number) track.getOrDefault("playback_count", 0)).longValue();
							
							// Include tracks with decent engagement (at least 1000 plays and some likes/reposts)
							// This filters out very new tracks but includes rising ones
							return plays >= 1000 && (likes > 10 || reposts > 5 || comments > 5);
						})
						.sorted((a, b) -> {
							// Calculate engagement score: likes + reposts*2 + comments*0.5
							// This prioritizes tracks with high engagement relative to plays
							long likesA = ((Number) a.getOrDefault("favoritings_count", 0)).longValue();
							long repostsA = ((Number) a.getOrDefault("reposts_count", 0)).longValue();
							long commentsA = ((Number) a.getOrDefault("comment_count", 0)).longValue();
							long playsA = ((Number) a.getOrDefault("playback_count", 0)).longValue();
							
							long likesB = ((Number) b.getOrDefault("favoritings_count", 0)).longValue();
							long repostsB = ((Number) b.getOrDefault("reposts_count", 0)).longValue();
							long commentsB = ((Number) b.getOrDefault("comment_count", 0)).longValue();
							long playsB = ((Number) b.getOrDefault("playback_count", 0)).longValue();
							
							// Engagement score: weighted sum of interactions
							long scoreA = likesA + repostsA * 2 + commentsA / 2;
							long scoreB = likesB + repostsB * 2 + commentsB / 2;
							
							// Prefer tracks with higher engagement-to-plays ratio (rising tracks)
							// But also consider absolute engagement
							double ratioA = playsA > 0 ? (double) scoreA / playsA : 0;
							double ratioB = playsB > 0 ? (double) scoreB / playsB : 0;
							
							// Sort by engagement ratio first, then by absolute engagement
							int ratioCompare = Double.compare(ratioB, ratioA);
							if (ratioCompare != 0) {
								return ratioCompare;
							}
							return Long.compare(scoreB, scoreA);
						})
						.limit(limit)
						.collect(java.util.stream.Collectors.toList());
					
					log.info("Found " + filteredTracks.size() + " discovery tracks with good engagement");
					return filteredTracks;
				}
			}
		} catch (Exception e) {
			log.error("Error fetching discovery tracks: " + e.getMessage());
			e.printStackTrace();
		}
		return new ArrayList<Map<String, Object>>();
	}

    /**
	 * Gets popular tracks from a specific artist by resolving their popular-tracks URL.
	 * Uses the format: soundcloud.com/{artist}/popular-tracks
	 * 
	 * @param artistPermalink The artist's permalink (username or custom URL)
	 * @param limit Maximum number of tracks to return
	 * @return List of popular tracks from that artist
	 */
	private List<Map<String, Object>> getTracksFromArtist(String artistPermalink, int limit) {
		log.info("========================================");
		log.info("getTracksFromArtist() called with permalink: " + artistPermalink + ", limit: " + limit);
		log.info("========================================");
		try {
			String accessToken = getAccessTokenForRequest();
			if (accessToken == null) {
				log.error("No access token available for artist tracks request.");
				return new ArrayList<Map<String, Object>>();
			}
			log.info("Access token obtained (length: " + (accessToken != null ? accessToken.length() : 0) + ")");
			
			log.info("Fetching tracks from artist: " + artistPermalink);
			
			if (artistPermalink == null || artistPermalink.isEmpty()) {
				log.error("Artist permalink is null or empty, cannot fetch tracks");
				return new ArrayList<Map<String, Object>>();
			}
			
		// Try to get tracks from popular-tracks URL first
		log.info("Attempting to fetch tracks from popular-tracks URL...");
		List<Map<String, Object>> popularTracks = getTracksFromPopularTracksUrl(artistPermalink, limit);
		
		if (popularTracks != null && !popularTracks.isEmpty()) {
			log.info("Successfully fetched " + popularTracks.size() + " tracks from popular-tracks URL");
			return popularTracks;
		}
		
		// If popular-tracks URL fails, use fallback but sort by popularity
		log.info("Popular-tracks URL failed, using fallback method...");
		return getTracksFromArtistFallback(artistPermalink, limit, accessToken);
			
		} catch (Exception e) {
			log.error("========================================");
			log.error("EXCEPTION in getTracksFromArtist for: " + artistPermalink);
			log.error("Error: " + e.getMessage());
			log.error("Exception type: " + e.getClass().getName());
			log.error("========================================");
			e.printStackTrace();
			log.error("Attempting fallback method after exception...");
			try {
				String accessToken = getAccessTokenForRequest();
				if (accessToken != null) {
					return getTracksFromArtistFallback(artistPermalink, limit, accessToken);
				}
			} catch (Exception e2) {
				log.error("Fallback also failed: " + e2.getMessage());
				e2.printStackTrace();
			}
			return new ArrayList<Map<String, Object>>();
		}
	}

    /**
	 * Gets tracks from an artist using their user ID directly (more reliable than resolving permalink).
	 */
	private List<Map<String, Object>> getTracksFromArtistByUserId(String userId, int limit) {
		log.info("========================================");
		log.info("getTracksFromArtistByUserId() called for user ID: " + userId + ", limit: " + limit);
		log.info("========================================");
		try {
			String accessToken = getAccessTokenForRequest();
			if (accessToken == null) {
				log.error("No access token available for artist tracks request.");
				return new ArrayList<Map<String, Object>>();
			}
			
			// Fetch a large number of tracks to ensure we get the popular ones
			// SoundCloud returns tracks in chronological order, so we need to fetch many and sort by popularity
			int fetchLimit = Math.max(limit * 20, 200); // Fetch at least 200 tracks to get popular ones
			String tracksUrl = soundCloudApiBaseUrl + "/users/" + userId + "/tracks?limit=" + fetchLimit + "&linked_partitioning=true";
			log.info("Fetching tracks from URL: " + tracksUrl);
			log.info("Fetching " + fetchLimit + " tracks to find the most popular ones");
			
			HttpHeaders headers = new HttpHeaders();
			headers.setBearerAuth(accessToken);
			headers.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
			headers.set("Accept", "application/json");
			HttpEntity<String> request = new HttpEntity<String>(headers);
			
			ResponseEntity<Map<String, Object>> response;
			try {
				response = restTemplate.exchange(
					tracksUrl,
					HttpMethod.GET,
					request,
					new ParameterizedTypeReference<Map<String, Object>>(){}
				);
				
				log.info("Tracks API response status: " + response.getStatusCode());
				
				if (response.getStatusCode().is2xxSuccessful()) {
					Map<String, Object> responseBody = response.getBody();
					if (responseBody == null) {
						log.error("Tracks response body is null for user ID: " + userId);
						return new ArrayList<Map<String, Object>>();
					}
					log.info("Response body keys: " + responseBody.keySet());
					@SuppressWarnings("unchecked")
					List<Map<String, Object>> tracks = (List<Map<String, Object>>) responseBody.get("collection");
					
					if (tracks != null && !tracks.isEmpty()) {
						log.info("Found " + tracks.size() + " tracks, sorting by popularity (playback_count)...");
						// Sort by playback_count (descending) to get the most popular tracks
						// This ensures we get the artist's actual popular tracks, not just recent ones
						List<Map<String, Object>> sortedTracks = tracks.stream()
							.sorted((a, b) -> {
								long countA = ((Number) a.getOrDefault("playback_count", 0)).longValue();
								long countB = ((Number) b.getOrDefault("playback_count", 0)).longValue();
								return Long.compare(countB, countA); // Descending order (most popular first)
							})
							.limit(limit)
							.collect(java.util.stream.Collectors.toList());
						
						log.info("SUCCESS - Returning " + sortedTracks.size() + " popular tracks (sorted by playback_count) for user ID: " + userId);
						if (!sortedTracks.isEmpty()) {
							long topPlayCount = ((Number) sortedTracks.get(0).getOrDefault("playback_count", 0)).longValue();
							log.info("Top track playback_count: " + topPlayCount);
						}
						return sortedTracks;
					} else {
						log.error("No tracks found in collection for user ID: " + userId);
					}
				} else {
					log.error("Failed to fetch tracks - status: " + response.getStatusCode());
				}
			} catch (org.springframework.web.client.HttpClientErrorException e) {
				log.error("HTTP error fetching tracks: " + e.getStatusCode() + " - " + e.getMessage());
				log.error("Response body: " + e.getResponseBodyAsString());
			} catch (Exception e) {
				log.error("Exception fetching tracks: " + e.getClass().getSimpleName() + " - " + e.getMessage());
				e.printStackTrace();
			}
			
			return new ArrayList<Map<String, Object>>();
			
		} catch (Exception e) {
			log.error("========================================");
			log.error("EXCEPTION in getTracksFromArtistByUserId for user ID: " + userId);
			log.error("Error: " + e.getMessage());
			log.error("========================================");
			e.printStackTrace();
			return new ArrayList<Map<String, Object>>();
		}
	}

    /**
	 * Fallback method to get tracks from artist by resolving their profile and fetching tracks.
	 */
	private List<Map<String, Object>> getTracksFromArtistFallback(String artistPermalink, int limit, String accessToken) {
		log.info("========================================");
		log.info("getTracksFromArtistFallback() called for: " + artistPermalink);
		log.info("========================================");
		try {
			if (accessToken == null) {
				log.error("Fallback: No access token available");
				return new ArrayList<Map<String, Object>>();
			}
			
			log.info("Trying fallback method for artist: " + artistPermalink);
			
			// Resolve the artist's profile URL to get their user ID
			String artistUrl = "https://soundcloud.com/" + artistPermalink;
			String resolveUrl = soundCloudApiBaseUrl + "/resolve?url=" + java.net.URLEncoder.encode(artistUrl, "UTF-8");
			log.info("Fallback: Resolving artist profile URL: " + artistUrl);
			
			HttpHeaders resolveHeaders = new HttpHeaders();
			resolveHeaders.setBearerAuth(accessToken);
			resolveHeaders.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
			resolveHeaders.set("Accept", "application/json");
			HttpEntity<String> resolveRequest = new HttpEntity<String>(resolveHeaders);
			
			ResponseEntity<Map<String, Object>> resolveResponse;
			try {
				resolveResponse = restTemplate.exchange(
					resolveUrl,
					HttpMethod.GET,
					resolveRequest,
					new ParameterizedTypeReference<Map<String, Object>>(){}
				);
			} catch (org.springframework.web.client.HttpClientErrorException e) {
				log.error("Fallback: HTTP error resolving artist profile: " + e.getStatusCode() + " - " + e.getMessage());
				log.error("Fallback: Response body: " + e.getResponseBodyAsString());
				return new ArrayList<Map<String, Object>>();
			} catch (Exception e) {
				log.error("Fallback: Exception resolving artist profile: " + e.getClass().getSimpleName() + " - " + e.getMessage());
				e.printStackTrace();
				return new ArrayList<Map<String, Object>>();
			}
			
			log.info("Fallback: Resolve response status: " + resolveResponse.getStatusCode());
			
			if (resolveResponse.getStatusCode().is2xxSuccessful()) {
				Map<String, Object> resolved = resolveResponse.getBody();
				if (resolved == null) {
					log.error("Fallback: Resolved artist profile response body is null");
					return new ArrayList<Map<String, Object>>();
				}
				Object kind = resolved.get("kind");
				log.info("Fallback: Resolved kind: " + kind);
				
				if ("user".equals(kind)) {
					Object userId = resolved.get("id");
					log.info("Fallback: Resolved user ID: " + userId);
					if (userId != null) {
						// Try multiple approaches to get tracks
						
						// Approach 1: Try /users/{userId}/tracks (may only work for authenticated user's own tracks)
						// Fetch a large number of tracks to ensure we get the popular ones
						// SoundCloud returns tracks in chronological order (newest first), so we need to fetch many and sort by popularity
						int fetchLimit = Math.max(limit * 20, 200); // Fetch at least 200 tracks to get popular ones
						String tracksUrl = soundCloudApiBaseUrl + "/users/" + userId + "/tracks?limit=" + fetchLimit + "&linked_partitioning=true";
						log.info("Fallback: Attempting Approach 1 - Fetching tracks from URL: " + tracksUrl);
						log.info("Fallback: Fetching " + fetchLimit + " tracks to find the most popular ones (not just recent)");
						
						HttpHeaders headers = new HttpHeaders();
						headers.setBearerAuth(accessToken);
						headers.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");
						headers.set("Accept", "application/json");
						HttpEntity<String> request = new HttpEntity<String>(headers);
						
						ResponseEntity<Map<String, Object>> response;
						try {
							response = restTemplate.exchange(
								tracksUrl,
								HttpMethod.GET,
								request,
								new ParameterizedTypeReference<Map<String, Object>>(){}
							);
							
							log.info("Fallback: Approach 1 - Tracks API response status: " + response.getStatusCode());
							
							if (response.getStatusCode().is2xxSuccessful()) {
								Map<String, Object> responseBody = response.getBody();
								if (responseBody == null) {
									log.error("Fallback: Tracks response body is null for artist: " + artistPermalink);
									return new ArrayList<Map<String, Object>>();
								}
								log.info("Fallback: Approach 1 - Response body keys: " + responseBody.keySet());
								@SuppressWarnings("unchecked")
								List<Map<String, Object>> tracks = (List<Map<String, Object>>) responseBody.get("collection");
								
								if (tracks != null && !tracks.isEmpty()) {
									log.info("Fallback: Approach 1 - Found " + tracks.size() + " tracks, sorting by popularity (playback_count)...");
									// Sort by playback_count (descending) to get the most popular tracks
									// This ensures we get the artist's actual popular tracks, not just recent ones
									List<Map<String, Object>> sortedTracks = tracks.stream()
										.sorted((a, b) -> {
											long countA = ((Number) a.getOrDefault("playback_count", 0)).longValue();
											long countB = ((Number) b.getOrDefault("playback_count", 0)).longValue();
											return Long.compare(countB, countA); // Descending order (most popular first)
										})
										.limit(limit)
										.collect(java.util.stream.Collectors.toList());
									
									log.info("Fallback: Approach 1 - SUCCESS - Returning " + sortedTracks.size() + " popular tracks (sorted by playback_count) for artist: " + artistPermalink);
									if (!sortedTracks.isEmpty()) {
										long topPlayCount = ((Number) sortedTracks.get(0).getOrDefault("playback_count", 0)).longValue();
										log.info("Fallback: Top track playback_count: " + topPlayCount);
									}
									return sortedTracks;
								}
							}
						} catch (org.springframework.web.client.HttpClientErrorException e) {
							log.error("Fallback: Approach 1 - HTTP error fetching tracks: " + e.getStatusCode() + " - " + e.getMessage());
							log.error("Fallback: Approach 1 - Response body: " + e.getResponseBodyAsString());
							// Continue to Approach 2
						} catch (Exception e) {
							log.error("Fallback: Approach 1 - Exception fetching tracks: " + e.getClass().getSimpleName() + " - " + e.getMessage());
							// Continue to Approach 2
						}
						
						// Approach 2: Use search API to find tracks by the artist's username
						log.info("Fallback: Attempting Approach 2 - Using search API for artist: " + artistPermalink);
						try {
							String searchUrl = soundCloudApiBaseUrl + "/tracks?q=" + java.net.URLEncoder.encode(artistPermalink, "UTF-8") + "&limit=" + (limit * 5) + "&linked_partitioning=true";
							log.info("Fallback: Approach 2 - Search URL: " + searchUrl);
							
							ResponseEntity<Map<String, Object>> searchResponse = restTemplate.exchange(
								searchUrl,
								HttpMethod.GET,
								request,
								new ParameterizedTypeReference<Map<String, Object>>(){}
							);
							
							log.info("Fallback: Approach 2 - Search response status: " + searchResponse.getStatusCode());
							
							if (searchResponse.getStatusCode().is2xxSuccessful()) {
								Map<String, Object> searchBody = searchResponse.getBody();
								if (searchBody == null) {
									log.error("Fallback: Search response body is null for artist: " + artistPermalink);
									return new ArrayList<Map<String, Object>>();
								}
								log.info("Fallback: Approach 2 - Search response body keys: " + searchBody.keySet());
								@SuppressWarnings("unchecked")
								List<Map<String, Object>> searchTracks = (List<Map<String, Object>>) searchBody.get("collection");
								
								if (searchTracks != null && !searchTracks.isEmpty()) {
									// Filter tracks to only include those by this artist
									List<Map<String, Object>> artistTracks = new ArrayList<Map<String, Object>>();
									for (Map<String, Object> track : searchTracks) {
										Object userObj = track.get("user");
										if (userObj instanceof Map) {
											@SuppressWarnings("unchecked")
											Map<String, Object> trackUser = (Map<String, Object>) userObj;
											String trackUserId = String.valueOf(trackUser.get("id"));
											if (trackUserId.equals(String.valueOf(userId))) {
												artistTracks.add(track);
											}
										}
									}
									
									if (!artistTracks.isEmpty()) {
										log.info("Fallback: Approach 2 - Found " + artistTracks.size() + " tracks by artist, sorting by popularity...");
										// Sort by playback_count (descending) and limit
										List<Map<String, Object>> sortedTracks = artistTracks.stream()
											.sorted((a, b) -> Long.compare(
												((Number) b.getOrDefault("playback_count", 0)).longValue(),
												((Number) a.getOrDefault("playback_count", 0)).longValue()))
											.limit(limit)
											.collect(java.util.stream.Collectors.toList());
										
										log.info("Fallback: Approach 2 - SUCCESS - Returning " + sortedTracks.size() + " tracks for artist: " + artistPermalink);
										return sortedTracks;
									}
								}
							}
						} catch (Exception e) {
							log.error("Fallback: Approach 2 - Exception: " + e.getClass().getSimpleName() + " - " + e.getMessage());
							e.printStackTrace();
						}
						
						log.error("Fallback: Both approaches failed - No tracks found for artist: " + artistPermalink);
					} else {
						log.error("Fallback: User ID is null for artist: " + artistPermalink);
					}
				} else {
					log.error("Fallback: Resolved kind is not 'user' for artist: " + artistPermalink + ", kind: " + kind);
				}
			} else {
				log.error("Fallback: Failed to resolve artist profile - status: " + resolveResponse.getStatusCode());
			}
		} catch (Exception e) {
			log.error("========================================");
			log.error("EXCEPTION in getTracksFromArtistFallback for: " + artistPermalink);
			log.error("Error: " + e.getMessage());
			log.error("========================================");
			e.printStackTrace();
		}
		log.error("Fallback: Returning empty list for artist: " + artistPermalink);
		return new ArrayList<Map<String, Object>>();
	}

    /**
	 * Gets an app-level access token using client credentials flow.
	 * This allows public endpoints to work without user authentication.
	 * 
	 * @return Access token string, or null if unavailable
	 */
	private String getClientCredentialsToken() {
		try {
			log.info("Attempting to get client credentials token...");
			HttpHeaders headers = new HttpHeaders();
			headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
			headers.set("User-Agent", "SoundWrapped/1.0 (https://github.com/tazwarsikder/SoundWrapped)");

			MultiValueMap<String, String> body = new LinkedMultiValueMap<String, String>();
			body.add("grant_type", "client_credentials");
			body.add("client_id", clientId);
			body.add("client_secret", clientSecret);

			HttpEntity<MultiValueMap<String, String>> request = new HttpEntity<MultiValueMap<String, String>>(body, headers);
			ResponseEntity<Map<String, Object>> response = restTemplate
					.exchange(TOKEN_URL, HttpMethod.POST, request, new ParameterizedTypeReference<Map<String, Object>>(){});

			Map<String, Object> responseBody = response.getBody();

			if (responseBody == null || !responseBody.containsKey("access_token")) {
				log.error("Failed to get client credentials token. Response: " + responseBody);
				log.error("Note: SoundCloud may not support client_credentials grant type. Falling back to null.");

				return null;
			}

			String accessToken = (String) responseBody.get("access_token");
			log.info("Successfully obtained client credentials token (length: " + (accessToken != null ? accessToken.length() : 0) + ")");

			return accessToken;
		}

        catch (org.springframework.web.client.HttpClientErrorException e) {
			log.error("HTTP error getting client credentials token: " + e.getStatusCode() + " - " + e.getMessage());
			log.error("Response body: " + e.getResponseBodyAsString());
			log.error("Note: SoundCloud may not support client_credentials grant type.");

			return null;
		}

        catch (Exception e) {
			log.error("Error getting client credentials token: " + e.getMessage());
			e.printStackTrace();

			return null;
		}
	}

    /**
	 * Clear caches on startup to ensure fresh data with tracks
	 */
	@PostConstruct
	public void clearCachesOnStartup() {
		log.info("Clearing daily caches on startup to ensure fresh data...");
		/*cachedGenreOfTheDay = null;
		cachedGenreDate = null;
		cachedSongOfTheDay = null;
		cachedSongDate = null;
		cachedArtistOfTheDay = null;
		cachedArtistDate = null;
		cachedBuzzingTrack = null;
		cachedBuzzingDate = null;*/
        clearCache();
	}
}