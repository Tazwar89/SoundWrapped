#!/usr/bin/env python3
"""Compare SoundWrapped's recorded plays with your Last.fm history.

1. In the Supabase SQL editor, run this and download the result as plays.csv:

     select track_urn, observed_at from plays
     where account_urn = (select urn from accounts where username = 'YOUR_SOUNDCLOUD_NAME')
       and observed_at >= '2026-12-24 15:00-05' and observed_at < '2027-01-01 02:00-05'
     order by observed_at;

2. Get your scrobbles for the period, either way:
   - a CSV export with "uts" (or "utc_time"), "artist" and "track" columns, passed
     with --scrobbles (no API key needed), or
   - a Last.fm API key in LASTFM_API_KEY plus --user. Since December 2026, reading
     through the API needs Last.fm Pro.

3. From the repo root:

     python3 scripts/capture_rate.py --plays plays.csv --scrobbles scrobbles.csv

SoundCloud credentials are read from backend/soundwrapped-backend/.env or the environment.
Last.fm plays that did not come from SoundCloud go in a text file, one "Artist - Title"
per line as printed under "Missed", passed with --ignore.

Titles are fetched live and printed only. Don't commit plays.csv or the output.
"""
import argparse
import base64
import csv
import json
import os
import re
import sys
import unicodedata
import urllib.parse
import urllib.request
from datetime import datetime, timedelta, timezone

EARLY = timedelta(minutes=15)  # clock differences
LATE = timedelta(hours=2)      # a late poll still counts as captured


def parse_time(text):
    text = text.strip().replace(" ", "T").replace("Z", "+00:00")
    text = re.sub(r"([+-]\d\d)$", r"\1:00", text)
    # Python before 3.11 only accepts 3 or 6 decimal places
    text = re.sub(r"\.(\d+)", lambda m: "." + m.group(1)[:6].ljust(6, "0"), text)
    when = datetime.fromisoformat(text)
    if when.tzinfo is None:
        sys.exit(f"Timestamp has no time zone: {text}")
    return when


def norm(text):
    text = unicodedata.normalize("NFKD", text.casefold())
    text = "".join(c for c in text if not unicodedata.combining(c))
    return " ".join(re.findall(r"\w+", text))


def contains(haystack, needle):
    return bool(needle) and f" {needle} " in f" {haystack} "


def same_track(scrobble, track):
    """True if a Last.fm (artist, title) plausibly refers to a SoundCloud track."""
    artist, name = norm(scrobble["artist"]), norm(scrobble["name"])
    title = norm(track["title"])
    everything = norm(" ".join([track["title"], track["uploader"], track["credit"]]))
    name_ok = contains(title, name) or contains(name, title)
    artist_ok = contains(everything, artist) or any(
        len(word) > 2 and contains(everything, word) for word in artist.split())
    return name_ok and artist_ok


def match(scrobbles, plays, tracks):
    """One-to-one, oldest first. Returns (matched, missed, unused plays)."""
    unused = sorted(plays, key=lambda p: p["at"])
    matched, missed, previous = [], [], None
    for s in sorted(scrobbles, key=lambda s: s["at"]):
        key = (norm(s["artist"]), norm(s["name"]))
        s["repeat"] = key == previous
        previous = key
        for i, p in enumerate(unused):
            if (s["at"] - EARLY <= p["at"] <= s["at"] + LATE
                    and p["urn"] in tracks and same_track(s, tracks[p["urn"]])):
                matched.append((s, unused.pop(i)))
                break
        else:
            missed.append(s)
    return matched, missed, unused


def request_json(url, data=None, headers=None):
    all_headers = {"User-Agent": "capture-rate/1.0", "Accept": "application/json"}
    all_headers.update(headers or {})
    req = urllib.request.Request(url, data=data, headers=all_headers)
    with urllib.request.urlopen(req, timeout=60) as response:
        return json.load(response)


def read_env(path):
    values = {}
    if os.path.exists(path):
        with open(path, encoding="utf-8") as f:
            for line in f:
                key, sep, value = line.strip().partition("=")
                if sep and not key.startswith("#"):
                    values[key.strip()] = value.strip().strip("\"'")
    return values


def setting(name, env_file):
    value = os.environ.get(name) or env_file.get(name)
    if not value:
        sys.exit(f"Set {name}")
    return value


def fetch_scrobbles(user, key, start, end):
    result, page = [], 1
    while True:
        query = urllib.parse.urlencode({
            "method": "user.getrecenttracks", "user": user, "api_key": key, "format": "json",
            "from": int(start.timestamp()), "to": int(end.timestamp()), "limit": 200, "page": page})
        body = request_json("https://ws.audioscrobbler.com/2.0/?" + query)
        if "error" in body:
            sys.exit("Last.fm: " + body.get("message", "request failed"))
        recent = body["recenttracks"]
        items = recent.get("track", [])
        for t in items if isinstance(items, list) else [items]:
            if "date" not in t:  # currently playing, not yet scrobbled
                continue
            at = datetime.fromtimestamp(int(t["date"]["uts"]), tz=start.tzinfo)
            result.append({"artist": t["artist"]["#text"], "name": t["name"], "at": at})
        if page >= int(recent["@attr"]["totalPages"]):
            return result
        page += 1


def read_scrobbles(path, start, end):
    """Read a Last.fm CSV export, keeping plays that started inside the period."""
    with open(path, newline="", encoding="utf-8-sig") as f:
        reader = csv.DictReader(f)
        columns = set(reader.fieldnames or [])
        if not {"artist", "track"} <= columns or not columns & {"uts", "utc_time"}:
            sys.exit(f"{path} needs uts (or utc_time), artist and track columns. Found: {reader.fieldnames}")
        result = []
        for row in reader:
            if row.get("uts"):
                at = datetime.fromtimestamp(int(row["uts"]), tz=start.tzinfo)
            else:
                at = datetime.strptime(row["utc_time"], "%d %b %Y, %H:%M").replace(tzinfo=timezone.utc)
            if start <= at <= end:
                result.append({"artist": row["artist"], "name": row["track"], "at": at.astimezone(start.tzinfo)})
        return result


def fetch_tracks(urns, client_id, client_secret):
    basic = base64.b64encode(f"{client_id}:{client_secret}".encode()).decode()
    token = request_json(
        "https://secure.soundcloud.com/oauth/token",
        data=b"grant_type=client_credentials",
        headers={"Authorization": "Basic " + basic,
                 "Content-Type": "application/x-www-form-urlencoded"})["access_token"]
    tracks = {}
    for i in range(0, len(urns), 50):
        query = urllib.parse.urlencode({
            "urns": ",".join(urns[i:i + 50]), "access": "playable,preview,blocked",
            "linked_partitioning": "true", "limit": 50})
        body = request_json("https://api.soundcloud.com/tracks?" + query,
                            headers={"Authorization": "OAuth " + token})
        for t in body if isinstance(body, list) else body.get("collection", []):
            tracks[t["urn"]] = {
                "title": t.get("title") or "",
                "uploader": (t.get("user") or {}).get("username") or "",
                "credit": t.get("metadata_artist") or ""}
    return tracks


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--user", help="Last.fm username (API mode, needs Pro)")
    parser.add_argument("--scrobbles", help="CSV export of your scrobbles")
    parser.add_argument("--plays", required=True, help="CSV with track_urn and observed_at")
    parser.add_argument("--start", default="2026-12-24T15:00:00-05:00")
    parser.add_argument("--end", default="2027-01-01T00:00:00-05:00")
    parser.add_argument("--ignore", help='file of "Artist - Title" lines to leave out')
    args = parser.parse_args()

    if not args.user and not args.scrobbles:
        parser.error("give --scrobbles or --user")

    start, end = parse_time(args.start), parse_time(args.end)
    env_file = read_env("backend/soundwrapped-backend/.env")

    with open(args.plays, newline="", encoding="utf-8-sig") as f:
        plays = [{"urn": row["track_urn"], "at": parse_time(row["observed_at"])}
                 for row in csv.DictReader(f)]
    plays = [p for p in plays if start - EARLY <= p["at"] <= end + LATE]

    ignored = set()
    if args.ignore:
        with open(args.ignore, encoding="utf-8") as f:
            ignored = {norm(line) for line in f if line.strip()}

    if args.scrobbles:
        history = read_scrobbles(args.scrobbles, start, end)
    else:
        history = fetch_scrobbles(args.user, setting("LASTFM_API_KEY", env_file), start, end)
    scrobbles = [s for s in history
                 if norm(f"{s['artist']} - {s['name']}") not in ignored]
    if not scrobbles:
        sys.exit("No Last.fm scrobbles in that period.")

    tracks = fetch_tracks(sorted({p["urn"] for p in plays}),
                          setting("SOUNDCLOUD_CLIENT_ID", env_file),
                          setting("SOUNDCLOUD_CLIENT_SECRET", env_file))
    matched, missed, unused = match(scrobbles, plays, tracks)

    print("Missed (on Last.fm, not matched in SoundWrapped):")
    for s in missed:
        note = "   [back-to-back repeat]" if s["repeat"] else ""
        print(f"  {s['at']:%b %d %H:%M}  {s['artist']} - {s['name']}{note}")

    print("\nRecorded by SoundWrapped with no matching scrobble:")
    for p in unused:
        t = tracks.get(p["urn"])
        label = f"{t['uploader']}: {t['title']}" if t else f"{p['urn']} (not available)"
        print(f"  {p['at'].astimezone(start.tzinfo):%b %d %H:%M}  {label}")

    total, hits = len(scrobbles), len(matched)
    repeats = sum(s["repeat"] for s in missed)
    print(f"\nCapture rate: {hits}/{total} = {hits / total:.1%}")
    if repeats:
        print(f"Leaving out back-to-back repeats: {hits}/{total - repeats} = {hits / (total - repeats):.1%}")


if __name__ == "__main__":
    main()
