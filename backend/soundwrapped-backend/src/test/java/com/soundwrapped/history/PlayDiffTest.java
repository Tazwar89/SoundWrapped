package com.soundwrapped.history;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class PlayDiffTest {
	// Each letter is a track; lists are newest first
	private static void check(String before, String now, String expected) {
		assertEquals(tracks(expected), PlayDiff.newPlays(tracks(before), tracks(now)), before + " -> " + now);
	}

	private static List<String> tracks(String s) {
		return s.isEmpty() ? List.of() : List.of(s.split(""));
	}

	@Test
	void unchangedListHasNoPlays() {
		check("ABC", "ABC", "");
	}

	@Test
	void detectsNewTracksAndReplays() {
		check("ABC", "DABC", "D");
		check("ABC", "BAC", "B");
		check("ABC", "CAB", "C");
		check("ABC", "DBAC", "DB");
		check("AB", "CDE", "CDE");
	}

	@Test
	void ignoresBackfilledOlderTracks() {
		check("ABCD", "BCDZ", "");
		check("ABC", "ABCZ", "");
	}
}
