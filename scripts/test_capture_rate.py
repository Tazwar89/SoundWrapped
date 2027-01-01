import os
import tempfile
import unittest
from datetime import timedelta

from capture_rate import match, parse_time, read_scrobbles

START = parse_time("2026-12-25 12:00:00+00")
TRACKS = {"a": {"title": "Nova - Night Drive (prod. Kai)", "uploader": "nova", "credit": ""},
          "b": {"title": "Sunrise", "uploader": "Kai Lee", "credit": ""}}


def scrobble(artist, name, minutes):
    return {"artist": artist, "name": name, "at": START + timedelta(minutes=minutes)}


def play(urn, minutes):
    return {"urn": urn, "at": START + timedelta(minutes=minutes)}


class MatchTest(unittest.TestCase):
    def test_matches_split_titles_and_uploader_credit(self):
        matched, missed, unused = match(
            [scrobble("Nova", "Night Drive", 0), scrobble("Kai Lee", "Sunrise", 4)],
            [play("a", 15), play("b", 15)], TRACKS)
        self.assertEqual((2, 0, 0), (len(matched), len(missed), len(unused)))

    def test_each_play_counts_once_and_repeats_are_flagged(self):
        matched, missed, _ = match(
            [scrobble("Nova", "Night Drive", 0), scrobble("Nova", "Night Drive", 4)],
            [play("a", 15)], TRACKS)
        self.assertEqual(1, len(matched))
        self.assertTrue(missed[0]["repeat"])

    def test_play_outside_time_window_is_not_matched(self):
        matched, missed, unused = match([scrobble("Nova", "Night Drive", 0)], [play("a", 300)], TRACKS)
        self.assertEqual((0, 1, 1), (len(matched), len(missed), len(unused)))

    def test_reads_export_and_applies_the_period(self):
        with tempfile.TemporaryDirectory() as folder:
            path = os.path.join(folder, "s.csv")
            with open(path, "w") as f:
                f.write("uts,utc_time,artist,track\n")
                f.write(f"{int(START.timestamp())},x,Nova,Night Drive\n")
                f.write(",25 Dec 2026, 12:05,bad,row\n".replace("25 Dec 2026, 12:05", '"25 Dec 2026, 12:05"'))
                f.write("1,x,Old,Song\n")
            found = read_scrobbles(path, START, START + timedelta(hours=1))
        self.assertEqual(["Night Drive", "row"], [s["name"] for s in found])

    def test_parses_postgres_timestamps(self):
        self.assertEqual(START, parse_time("2026-12-25T12:00:00Z"))
        self.assertEqual(START + timedelta(microseconds=120000), parse_time("2026-12-25 12:00:00.12+00"))


if __name__ == "__main__":
    unittest.main()
