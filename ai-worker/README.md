# Lumiq AI Worker

The Cloudflare Worker powers AI Shot and stores optional Android learning feedback in D1. For framing it tries configured Gemini and Groq providers, then Cloudflare Workers AI. Provider and model settings are in [wrangler.toml](wrangler.toml).

## Local development

Use Node.js 22.12 or later. From `ai-worker`, install the locked dependencies and initialize the local D1 database.

```sh
npm ci
npx wrangler d1 execute lumiq-learning --local --file schema.sql
npm run dev
```

The `/health` endpoint lists available bindings and providers. `GET /v1/guidance` returns guidance from D1. Run `npm test` for the framing, camera advice, and learning fixtures. Live model calls require configured provider access.

## Deploy a Worker

1. Run `npx wrangler login`. Create a database with `npx wrangler d1 create lumiq-learning` and put its ID in the `DB` binding in `wrangler.toml`.
2. Apply the schema to that database with `npx wrangler d1 execute lumiq-learning --remote --file schema.sql`.
3. Deploy with `npm run deploy`. Set a random `APP_TOKEN` with `npx wrangler secret put APP_TOKEN` to protect `/v1/shot`. Set `GEMINI_API_KEY` and `GROQ_API_KEY` with the same command if you want to enable those providers.
4. Check `/health` on your deployed Worker. On iPhone, enter the Worker URL and `APP_TOKEN` in **Settings → AI Shot** and tap **Test server**. iPhone can also use its direct Gemini key setting without the Worker.

Android learning feedback contains framing suggestions and shot outcomes. It excludes photos, location, and device details. The app’s default endpoint is in the Android Gradle config. Set the GitHub Actions variable `LUMIQ_LEARNING_URL` to your Worker’s HTTPS URL, or set it to `off` to disable learning in release builds. [Android Gradle config](../src/android/app/build.gradle.kts)
