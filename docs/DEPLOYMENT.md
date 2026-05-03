# 🚀 SoundWrapped Deployment Guide

This guide covers SoundWrapped's production deployment on Render.com (backend + frontend) with Supabase as the managed PostgreSQL database.

## 📋 Production Architecture

| Component | Service Type | URL |
|-----------|-------------|-----|
| **Frontend** | Render Static Site | [soundwrapped.onrender.com](https://soundwrapped.onrender.com) |
| **Backend** | Render Web Service (Docker) | [soundwrapped-backend.onrender.com](https://soundwrapped-backend.onrender.com) |
| **Database** | Supabase PostgreSQL (session pooler) | Managed by Supabase |

## 🏗️ Local Development Setup

### 1. Clone and Setup
```bash
git clone https://github.com/Tazwar89/SoundWrapped.git
cd SoundWrapped
```

### 2. Environment Configuration

**Backend** — create `.env` in `backend/soundwrapped-backend/`:
```env
# SoundCloud
SOUNDCLOUD_CLIENT_ID=your_soundcloud_client_id
SOUNDCLOUD_CLIENT_SECRET=your_soundcloud_client_secret
REDIRECT_URI=http://localhost:8080/callback

# Database (local PostgreSQL or Supabase)
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5432/postgres
SPRING_DATASOURCE_USERNAME=postgres
SPRING_DATASOURCE_PASSWORD=your_password

# Optional API keys
GROQ_API_KEY=your_groq_key
LASTFM_API_KEY=your_lastfm_key
LASTFM_API_SECRET=your_lastfm_secret
LASTFM_CALLBACK_URL=http://localhost:8080/api/lastfm/callback
APP_FRONTEND_BASE_URL=http://localhost:3000
GOOGLE_KNOWLEDGE_GRAPH_API_KEY=your_google_key
SERPAPI_API_KEY=your_serpapi_key
THEAUDIODB_API_KEY=123
```

**Frontend** — create `.env` in `frontend/`:
```env
VITE_API_BASE_URL=http://localhost:8080/api
VITE_BACKEND_URL=http://localhost:8080
```

### 3. Start Development
```bash
# Backend
cd backend/soundwrapped-backend && mvn spring-boot:run

# Frontend (separate terminal)
cd frontend && npm install && npm run dev
```

## 🌐 Production Deployment

### Database — Supabase

SoundWrapped uses Supabase as its managed PostgreSQL provider. The session pooler is used for IPv4 compatibility.

Required Render backend environment variables:
```
SPRING_DATASOURCE_URL=jdbc:postgresql://aws-1-us-east-2.pooler.supabase.com:5432/postgres
SPRING_DATASOURCE_USERNAME=postgres.your_project_ref
SPRING_DATASOURCE_PASSWORD=your_supabase_password
```

> **Note:** `application.yml` includes `hikari.data-source-properties.prepareThreshold: 0` which is required for Supabase's session pooler.

### Backend — Render Web Service (Docker)

| Setting | Value |
|---------|-------|
| **Root Directory** | `backend/soundwrapped-backend` |
| **Runtime** | Docker |
| **Health Check Path** | `/` |

**Required environment variables in Render:**
```
SOUNDCLOUD_CLIENT_ID
SOUNDCLOUD_CLIENT_SECRET
REDIRECT_URI=https://soundwrapped-backend.onrender.com/callback
APP_FRONTEND_BASE_URL=https://soundwrapped.onrender.com
SPRING_DATASOURCE_URL
SPRING_DATASOURCE_USERNAME
SPRING_DATASOURCE_PASSWORD
SPRING_JPA_HIBERNATE_DDL_AUTO=update
GROQ_API_KEY
LASTFM_API_KEY
LASTFM_API_SECRET
LASTFM_CALLBACK_URL=https://soundwrapped-backend.onrender.com/api/lastfm/callback
GOOGLE_KNOWLEDGE_GRAPH_API_KEY
SERPAPI_API_KEY
THEAUDIODB_API_KEY
```

### Frontend — Render Static Site

| Setting | Value |
|---------|-------|
| **Root Directory** | `frontend` |
| **Build Command** | `npm run build` |
| **Publish Directory** | `dist` |

**Required environment variables in Render:**
```
VITE_API_BASE_URL=https://soundwrapped-backend.onrender.com/api
VITE_BACKEND_URL=https://soundwrapped-backend.onrender.com
```

### SoundCloud OAuth
Register this exact callback URL in your SoundCloud developer app:
```
https://soundwrapped-backend.onrender.com/callback
```

### Last.fm OAuth
Register this exact callback URL in your Last.fm API application:
```
https://soundwrapped-backend.onrender.com/api/lastfm/callback
```

## 🔒 Security Notes

- The SoundCloud client ID and secret are stored only in Render environment variables — they are never exposed to the frontend. The frontend calls `/api/soundcloud/auth-url` to get the OAuth URL from the backend.
- All secrets are managed via Render's environment variable dashboard, never committed to the repository.
- CORS is restricted to `https://soundwrapped.onrender.com` in production.

## 🔍 Troubleshooting

**Backend cold starts:** Render's free tier spins down after 15 minutes of inactivity. First requests after spin-down take 30–60 seconds.

**Last.fm callback fails:** Ensure the callback URL in your Last.fm app settings exactly matches `LASTFM_CALLBACK_URL` — no trailing slash, correct protocol.

**SoundCloud OAuth blank page:** Ensure `REDIRECT_URI` in Render matches the URL registered in your SoundCloud developer app exactly.
