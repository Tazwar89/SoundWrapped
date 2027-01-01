# SoundWrapped

A personal listening history for SoundCloud: your top tracks and artists over the last 7 days, the last 30 days and all time.

SoundWrapped is an independent project. It is not affiliated with or endorsed by SoundCloud.

## How it works

SoundCloud's `/me/recently-played/tracks` returns your most recent tracks without timestamps. A poller reads it every 15 minutes, compares it with the previous snapshot and records what is new, with the time it was first seen.

For each play, only the track ID and that time are stored. Titles and artists are fetched live.

### Limits

- History starts when you connect. The first poll only sets a baseline.
- Times are approximate: they show when the play was first seen.
- Replaying the same track back to back is not seen.
- If the server is down for long enough, plays can drop off the recent list before they are read.
- Artist names come from track metadata, or are guessed from an `Artist - Title` title, so some are wrong.
- Statistics cover your 200 most played tracks in the chosen range. The page shows the top 20 tracks and top 10 artists.
- Tracks that have been removed or made private are left out of the lists.

## Stack

- Backend: Spring Boot 3.5 (Java 17), PostgreSQL
- Frontend: React 18, TypeScript, Vite, Tailwind CSS

```
backend/soundwrapped-backend/src/main/java/com/soundwrapped/
  auth/         login (OAuth 2.1 with PKCE), app sessions, account deletion
  history/      poller, play detection, statistics
  soundcloud/   SoundCloud API client
frontend/src/   React app
scripts/        capture-rate measurement
```

### API

| Method and path | Sign-in needed | Purpose |
|---|---|---|
| `GET /` | No | Health check |
| `GET /api/auth/login?challenge=` | No | SoundCloud authorization URL |
| `GET /callback` | No | OAuth redirect target |
| `POST /api/auth/exchange` | No | Trade the one-time code for a session |
| `GET /api/me` | Yes | Username and avatar |
| `GET /api/stats?range=week\|month\|all` | Yes | Top tracks and artists |
| `POST /api/auth/logout` | Yes | End the session |
| `DELETE /api/auth/account` | Yes | Disconnect and delete all data |

Signed-in requests send `Authorization: Bearer <session>`. SoundCloud tokens never leave the server.

## Run locally

You need Java 17, Node 22 and Docker.

1. Register a SoundCloud app with the redirect URI `http://localhost:8080/callback`.
2. Copy `.envs.example` to `backend/soundwrapped-backend/.env` and fill in the SoundCloud credentials.
3. Start the database, backend and frontend:

```bash
docker compose up -d db

cd backend/soundwrapped-backend
./mvnw spring-boot:run

# in a second terminal
cd frontend
npm ci
npm run dev
```

The app runs at `http://localhost:3000`.

If port 5432 is taken, run `POSTGRES_PORT=5433 docker compose up -d db` and change the port in `SPRING_DATASOURCE_URL` to match.

## Test

```bash
(cd backend/soundwrapped-backend && ./mvnw clean test)
(cd frontend && npm test -- --run && npm run build)
```

## Deploy

The hosted version uses Render for the backend and frontend and Supabase for PostgreSQL.

### Backend: Render web service

Root directory `backend/soundwrapped-backend`, runtime Docker, health check path `/`.

| Variable | Value |
|---|---|
| `SOUNDCLOUD_CLIENT_ID` | From your SoundCloud app |
| `SOUNDCLOUD_CLIENT_SECRET` | From your SoundCloud app |
| `REDIRECT_URI` | `https://<backend-host>/callback`, exactly as registered with SoundCloud |
| `APP_FRONTEND_BASE_URL` | `https://<frontend-host>`, without a trailing slash |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://<supabase-session-pooler-host>:5432/postgres` |
| `SPRING_DATASOURCE_USERNAME` | From Supabase |
| `SPRING_DATASOURCE_PASSWORD` | From Supabase |

Run exactly one instance. Login state is held in memory and the poller is not coordinated between instances.

A free Render web service sleeps after 15 minutes without traffic, which stops the poller. Either use a paid instance or have a scheduler such as cron-job.org request `https://<backend-host>/` every 10 minutes. Free instance hours are shared by every free web service in a workspace, and one service running all month uses almost all of them.

### Frontend: Render static site

Root directory `frontend`, build command `npm ci && npm run build`, publish directory `dist`.

Set `VITE_API_BASE_URL` to `https://<backend-host>/api`.

Add a rewrite rule from `/*` to `/index.html` so that pages such as `/privacy` load when opened directly.

## Operating it

### Delete a user's data

Users can do this with "Disconnect and delete my data". Do it by hand when someone asks by email (within 7 days) or has revoked access from SoundCloud (as soon as possible). The poller logs `Poll failed for <account>` when it cannot read an account.

```sql
select urn from accounts where username = '<username>';

begin;
delete from accounts where urn = '<urn>';
delete from plays where account_urn = '<urn>';
delete from app_sessions where account_urn = '<urn>';
commit;
```

### Remove expired sessions

```sql
delete from app_sessions where expires_at < now();
```

### Measure the capture rate

`scripts/capture_rate.py` compares recorded plays with a Last.fm history for the same period. See the notes at the top of the file.

## License

[MIT](LICENSE)