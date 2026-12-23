# SoundWrapped

A personal listening history for SoundCloud: your top tracks and artists over the last 7 days, the last 30 days and all time.

## How it works

SoundCloud's `/me/recently-played/tracks` returns your last 25 tracks, without timestamps. A poller reads it every 15 minutes, compares it with the previous snapshot and records what is new, with the time it was first seen.

Only the track ID and that time are stored for each play. Titles and artists are fetched live.

### Limits

- History starts when you connect. The first poll only sets a baseline.
- Times are approximate, and back-to-back replays are not seen.
- Artist names come from track metadata, or are guessed from the title.

## Stack

Spring Boot (Java 17), PostgreSQL, React, TypeScript and Vite.

## Run locally

Register a SoundCloud app with the redirect URI `http://localhost:8080/callback`. Copy `.envs.example` to `backend/soundwrapped-backend/.env` and fill it in.

```bash
cd backend/soundwrapped-backend
./mvnw spring-boot:run

# in a second terminal
cd frontend
npm ci
npm run dev
```

## Test

```bash
cd backend/soundwrapped-backend && ./mvnw clean test
cd frontend && npm test -- --run && npm run build
```
