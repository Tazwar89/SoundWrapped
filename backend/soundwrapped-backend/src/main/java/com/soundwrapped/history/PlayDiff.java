package com.soundwrapped.history;

import java.util.ArrayList;
import java.util.List;

final class PlayDiff {
	private PlayDiff() {}

	/** Unseen tracks at the very end are older ones refilling the list, not new plays. */
	/** Removes tracks at the end of the current list that are likely just backfill from the previous list. */
	private static List<String> dropBackfill(List<String> before, List<String> now) {
		int end = now.size();

		while (end > 0 && !before.contains(now.get(end - 1)))
			end--;

		long seen = now.subList(0, end).stream().filter(before::contains).count();
		// If little of the old list survives, the unseen tail is probably real listening
		return now.size() - end < seen ? now.subList(0, end) : now;
	}

	/** Both lists are newest-first with no duplicates. Returns what was played since before. */
	static List<String> newPlays(List<String> before, List<String> now) {
		now = dropBackfill(before, now);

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