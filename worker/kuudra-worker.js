/**
 * SkyblockGuiUtils lookup service (Cloudflare Worker).
 *
 * GET /kuudra/<ign>  ->  {"name": "...", "runs": {"basic": 0, "hot": 0, "burning": 0, "fiery": 0, "infernal": 0}, "mp": 0}
 *
 * The Hypixel API key lives only here, as the secret HYPIXEL_KEY (Settings > Variables and Secrets), never in the
 * mod. Only these few numbers are returned (the Hypixel API itself is not passed through). Results are cached for an
 * hour in the optional KV namespace bound as CACHE, so the same player isn't looked up again and again.
 */

const TIERS = { basic: "none", hot: "hot", burning: "burning", fiery: "fiery", infernal: "infernal" };
const CACHE_SECONDS = 3600;

export default {
	async fetch(request, env, ctx) {
		const url = new URL(request.url);
		// /kuudra/<uuid> (what the mod sends) or /kuudra/<name>
		const match = url.pathname.match(/^\/kuudra\/([0-9a-fA-F]{32}|[0-9a-fA-F-]{36}|\w{1,16})$/);
		if (request.method !== "GET" || !match) return json({ error: "not found" }, 404);
		if (!env.HYPIXEL_KEY) return json({ error: "service has no Hypixel key set" }, 500);
		const id = match[1].toLowerCase().replace(/-/g, "");

		if (env.CACHE) {
			const cached = await env.CACHE.get("kuudra:" + id);
			if (cached) return json(JSON.parse(cached));
		}

		let uuid = /^[0-9a-f]{32}$/.test(id) ? id : null;
		if (uuid === null) {
			uuid = await lookupUuid(id);
			if (uuid === null) return json({ error: "couldn't find that player" }, 404);
		}

		// their SkyBlock profiles (Hypixel)
		let response = await fetch("https://api.hypixel.net/v2/skyblock/profiles?uuid=" + uuid, { headers: { "API-Key": env.HYPIXEL_KEY } });
		if (response.status === 403) return json({ error: "service's Hypixel key was rejected" }, 500);
		if (response.status === 429) return json({ error: "Hypixel rate limit, try again in a minute" }, 429);
		if (!response.ok) return json({ error: "Hypixel API error " + response.status }, 502);
		const data = await response.json();
		const profiles = Array.isArray(data.profiles) ? data.profiles : [];

		// the profile they have selected (or any profile they're in)
		let member = null;
		for (const profile of profiles) {
			const m = profile.members && profile.members[uuid];
			if (!m) continue;
			if (profile.selected || member === null) member = m;
			if (profile.selected) break;
		}
		if (member === null) return json({ error: "no SkyBlock profile" }, 404);

		const completed = (member.nether_island_player_data && member.nether_island_player_data.kuudra_completed_tiers) || {};
		const runs = {};
		for (const [tier, key] of Object.entries(TIERS)) runs[tier] = Number(completed[key]) || 0;
		const mp = Number(member.accessory_bag_storage && member.accessory_bag_storage.highest_magical_power) || 0;

		const result = { uuid, runs, mp };
		if (env.CACHE) ctx.waitUntil(env.CACHE.put("kuudra:" + id, JSON.stringify(result), { expirationTtl: CACHE_SECONDS }));
		return json(result);
	},
};

/** Name -> UUID. Mojang often refuses Cloudflare's servers, so there are fallbacks. */
async function lookupUuid(name) {
	const sources = [
		["https://api.mojang.com/users/profiles/minecraft/" + name, (b) => b.id],
		["https://api.minecraftservices.com/minecraft/profile/lookup/name/" + name, (b) => b.id],
		["https://playerdb.co/api/player/minecraft/" + name, (b) => b.data && b.data.player && b.data.player.raw_id],
	];
	for (const [url, pick] of sources) {
		try {
			const response = await fetch(url, { headers: { "User-Agent": "SkyblockGuiUtils-lookup" } });
			if (!response.ok) continue;
			const id = pick(await response.json());
			if (typeof id === "string" && /^[0-9a-fA-F-]{32,36}$/.test(id)) return id.toLowerCase().replace(/-/g, "");
		} catch (e) {
			// try the next one
		}
	}
	return null;
}

function json(body, status = 200) {
	return new Response(JSON.stringify(body), { status, headers: { "Content-Type": "application/json" } });
}
