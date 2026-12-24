package com.soundwrapped.history;

import com.fasterxml.jackson.databind.JsonNode;
import com.soundwrapped.auth.AuthService;
import com.soundwrapped.soundcloud.SoundCloudClient;
import java.time.*;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
public class HistoryController {
	private final PlayRepository plays;
	private final AuthService auth;
	private final SoundCloudClient soundCloud;

	public HistoryController(PlayRepository plays, AuthService auth, SoundCloudClient soundCloud) {
		this.plays = plays;
		this.auth = auth;
		this.soundCloud = soundCloud;
	}

	@GetMapping("/api/stats")
	public Map<String, Object> stats(@RequestAttribute("urn") String urn,
			@RequestParam(defaultValue = "week") String range) {
		Instant from = switch (range) {
			case "week" -> Instant.now().minus(Duration.ofDays(7));
			case "month" -> Instant.now().minus(Duration.ofDays(30));
			default -> Instant.EPOCH;
		};
		Map<String, Long> counts = new LinkedHashMap<>();
		plays.countByTrack(urn, from).forEach(r -> counts.put((String) r[0], (Long) r[1]));

		// Fetched live, never stored. Only the 200 most played tracks are looked up.
		List<String> urns = counts.keySet().stream().limit(200).toList();
		Map<String, JsonNode> details = new HashMap<>();

        for (int i = 0; i < urns.size(); i += 50)
			soundCloud.tracks(auth.accessToken(urn), urns.subList(i, Math.min(i + 50, urns.size())))
					.forEach(t -> details.put(t.path("urn").asText(), t));

		List<Map<String, Object>> tracks = new ArrayList<>();
		Map<String, Long> artists = new HashMap<>();

        for (String id : urns) {
			JsonNode t = details.get(id);

            if (t == null)
                continue; // removed or no longer visible

            String title = t.path("title").asText();
			String uploader = t.path("user").path("username").asText();
			String credit = t.path("metadata_artist").asText("");

            if (credit.isBlank())
				credit = title.contains(" - ") ? title.substring(0, title.indexOf(" - ")) : uploader;

            for (String name : credit.split("(?i)\\s+x\\s+|\\s*,\\s*"))
				artists.merge(name.trim(), counts.get(id), Long::sum);

            if (tracks.size() < 20)
				tracks.add(Map.of("title", title, "artist", credit, "uploader", uploader,
						"url", t.path("permalink_url").asText(), "plays", counts.get(id)));
		}

		Map<String, Object> result = new HashMap<>();
		result.put("since", plays.findFirstByAccountUrnOrderByObservedAtAsc(urn)
				.map(p -> p.observedAt).orElse(null));
		result.put("totalPlays", counts.values().stream().mapToLong(Long::longValue).sum());
		result.put("tracks", tracks);
		result.put("artists", artists.entrySet().stream()
				.sorted(Map.Entry.<String, Long>comparingByValue().reversed()).limit(10)
				.map(e -> Map.of("name", e.getKey(), "plays", e.getValue())).toList());

        return result;
	}
}