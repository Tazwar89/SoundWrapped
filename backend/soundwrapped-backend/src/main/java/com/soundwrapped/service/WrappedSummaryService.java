package com.soundwrapped.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.GetMapping;

import java.util.*;

/**
 * Service for generating the user's annual "Wrapped" summary.
 * Orchestrates data from SoundWrappedService and activity tracking.
 */
@Service
public class WrappedSummaryService {
    private static final Logger log = LoggerFactory.getLogger(WrappedSummaryService.class);

    @Value("${groq.api-key:}")
    private String groqApiKey;

    @Value("${groq.base-url:https://api.groq.com/openai/v1}")
    private String groqBaseUrl;

    private final SoundWrappedService soundWrappedService;
    private final GenreAnalysisService genreAnalysisService;
    private final ActivityTrackingService activityTrackingService;
    private final com.soundwrapped.repository.UserActivityRepository userActivityRepository;

    public WrappedSummaryService(SoundWrappedService soundWrappedService,
                                  GenreAnalysisService genreAnalysisService,
                                  ActivityTrackingService activityTrackingService,
                                  com.soundwrapped.repository.UserActivityRepository userActivityRepository) {
        this.soundWrappedService = soundWrappedService;
        this.genreAnalysisService = genreAnalysisService;
        this.activityTrackingService = activityTrackingService;
        this.userActivityRepository = userActivityRepository;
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
    //   formattedWrappedSummary()
    //   generateYearInReviewPoetry()
    //   generateSonicArchetype()
    //   generateMusicAge()
    //   calculateUndergroundSupportPercentage()
    //   calculateTrendsetterScore()
    //   calculateRepostKingScore()
    //   parseSoundCloudDate()
    //   getGroqDescription(entityName, entityType, customPrompt)   [the overloaded version]
    //   castToMapList()
    //   castToStringList()
    //
    // Also move the utility methods these depend on:
    //   parsedDate()
    //   calculateAccountAgeYears()
    //   countYears()
    //   countTopArtists()
    //   calculateArtistListeningMs()
    //   topNKeys()
    //   topRepostedTracks()
    //   convertMsToHours()
    //   urlExtension()  <-- only if not still needed in SoundWrappedService
}