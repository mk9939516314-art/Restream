# RESTREAM

Android screen-streaming app, backend API and web dashboard.

## Project structure
- `android/` — native Android application
- `backend/` — Node.js + PostgreSQL API
- `web/` — web dashboard
- `render.yaml` — Render deployment blueprint
- `.github/workflows/android.yml` — Android APK build workflow

## Build APK
Open **Actions → Build RESTREAM Android APK**. The workflow builds a debug APK and uploads it as an artifact. Download it from the completed workflow run.

## Deploy backend
In Render, create a new Blueprint and select this repository. Render reads `render.yaml` and creates the API service and PostgreSQL database.

## Deploy dashboard
Import this repository in Vercel and set the Root Directory to `web`, then deploy.

The Android app and dashboard need the deployed API URL. Configure the same API URL in both clients.
