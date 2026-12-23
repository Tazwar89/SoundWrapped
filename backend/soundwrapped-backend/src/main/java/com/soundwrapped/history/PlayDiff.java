package com.soundwrapped.history;

import java.util.ArrayList;
import java.util.List;

final class PlayDiff {
	private PlayDiff() {}

	/** Both lists are newest-first with no duplicates. Returns what was played since before. */
	static List<String> newPlays(List<String> before, List<String> now) {
		for (int k = 0; k < now.size(); k++) {
			List<String> moved = now.subList(0, k);
			List<String> older = new ArrayList<>(before);
			older.removeAll(moved);

            if (isSubsequence(now.subList(k, now.size()), older))
                return List.copyOf(moved);
		}

        return List.copyOf(now);
	}

	private static boolean isSubsequence(List<String> part, List<String> whole) {
		int i = 0;
		
        for (String item : whole)
			if (i < part.size() && part.get(i).equals(item))
                i++;

        return i == part.size();
	}
}