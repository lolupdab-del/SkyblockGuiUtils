# SkyblockGuiUtils lookup service

A small Cloudflare Worker that looks up a player's Kuudra runs and highest magical power for the Kuudra Party Finder
autokick. It holds the Hypixel API key, so players never type a key into the mod (Hypixel's API policy forbids that
for public mods). It returns only those few numbers and caches each player for an hour.

## Set it up (once)

1. **Hypixel application.** Sign in at <https://developer.hypixel.net>, create a **Personal** application for
   "SkyblockGuiUtils" (non-monetized mod) and wait for it to be approved. Until then you can test with your
   development key, but swap in the application's key when it's approved.
2. **Cloudflare account.** Make a free account at <https://dash.cloudflare.com>.
3. **Create the Worker.** Workers & Pages → Create → Create Worker → name it (for example `sgu-lookup`) → Deploy.
   Then **Edit code**, replace everything with the contents of `kuudra-worker.js`, and press **Deploy**.
4. **Add the key.** In the Worker: Settings → Variables and Secrets → Add → type **Secret**, name `HYPIXEL_KEY`,
   value = your Hypixel key → Save. (Only you see it; it's never in the mod or this repo.)
5. **Cache (recommended).** Storage & Databases → KV → Create namespace (for example `sgu-cache`). Then in the
   Worker: Settings → Bindings → Add → KV namespace, variable name `CACHE`, pick the namespace → Save.
6. **Test it.** Open `https://<your-worker>.workers.dev/kuudra/<some ign>` in a browser. You should see something like
   `{"name":"...","runs":{"basic":3,"hot":10,...},"mp":1234}`.
7. **Point the mod at it.** Put the Worker's address in `LOOKUP_URL` in
   `src/main/java/dev/fancybars/kuudra/KuudraKick.java` (no slash at the end) and build.

The free Cloudflare plan allows 100,000 requests a day and 1,000 cache writes a day, far more than this needs.
