/**
 * Mubasheer Browser — Optional Lightweight Backend Proxy (Cloudflare Worker)
 *
 * Proxies ONLY:
 *   - POST /api/music/recognize       -> AudD API (uses env.AUDD_API_KEY)
 *   - POST /api/safebrowsing/check    -> Google Safe Browsing v4 (uses env.SAFE_BROWSING_API_KEY)
 *
 * Normal web browsing, page loading, offline saving, and novel downloading stay 100% direct
 * from the Android device and never pass through this Worker.
 */

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type",
};

const MAX_AUDIO_BYTES = 10 * 1024 * 1024; // 10 MB safety cap
const MAX_URL_LENGTH = 2048;

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS_HEADERS,
    },
  });
}

function sanitizeUrlForCheck(rawUrl) {
  if (typeof rawUrl !== "string") return null;
  const trimmed = rawUrl.trim();
  if (!trimmed || trimmed.length > MAX_URL_LENGTH) return null;
  try {
    const parsed = new URL(trimmed);
    if (parsed.protocol !== "http:" && parsed.protocol !== "https:") {
      return null;
    }
    parsed.search = "";
    parsed.hash = "";
    parsed.username = "";
    parsed.password = "";
    return parsed.toString();
  } catch {
    return null;
  }
}

async function handleMusicRecognize(request, env) {
  if (!env.AUDD_API_KEY) {
    return jsonResponse(
      { status: "error", error: { error_message: "AUDD_API_KEY is not configured on this Worker." } },
      503
    );
  }

  const contentLength = Number(request.headers.get("content-length") || "0");
  if (contentLength > MAX_AUDIO_BYTES) {
    return jsonResponse(
      { status: "error", error: { error_message: "Audio clip exceeds 10 MB limit." } },
      413
    );
  }

  let incomingForm;
  try {
    incomingForm = await request.formData();
  } catch {
    return jsonResponse(
      { status: "error", error: { error_message: "Expected multipart/form-data upload." } },
      400
    );
  }

  const file = incomingForm.get("file");
  if (!file || typeof file === "string") {
    return jsonResponse(
      { status: "error", error: { error_message: "Missing audio file field 'file'." } },
      400
    );
  }
  if (file.size > MAX_AUDIO_BYTES) {
    return jsonResponse(
      { status: "error", error: { error_message: "Audio clip exceeds 10 MB limit." } },
      413
    );
  }

  const outbound = new FormData();
  outbound.append("api_token", env.AUDD_API_KEY);
  outbound.append("file", file, file.name || "clip.m4a");
  outbound.append("return", "apple_music,spotify");

  const upstream = await fetch("https://api.audd.io/", {
    method: "POST",
    body: outbound,
  });

  const text = await upstream.text();
  return new Response(text, {
    status: upstream.status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      ...CORS_HEADERS,
    },
  });
}

async function handleSafeBrowsingCheck(request, env) {
  if (!env.SAFE_BROWSING_API_KEY) {
    return jsonResponse({ threat: false, unverified: true, reason: "SAFE_BROWSING_API_KEY not configured." }, 503);
  }

  let payload;
  try {
    payload = await request.json();
  } catch {
    return jsonResponse({ threat: false, error: "Invalid JSON body." }, 400);
  }

  const sanitizedUrl = sanitizeUrlForCheck(payload?.url);
  if (!sanitizedUrl) {
    return jsonResponse({ threat: false, error: "Invalid or unsupported URL." }, 400);
  }

  const endpoint = `https://safebrowsing.googleapis.com/v4/threatMatches:find?key=${encodeURIComponent(
    env.SAFE_BROWSING_API_KEY
  )}`;

  const body = {
    client: {
      clientId: "mubasheer-browser",
      clientVersion: "5.0",
    },
    threatInfo: {
      threatTypes: [
        "MALWARE",
        "SOCIAL_ENGINEERING",
        "UNWANTED_SOFTWARE",
        "POTENTIALLY_HARMFUL_APPLICATION",
      ],
      platformTypes: ["ANY_PLATFORM", "ANDROID"],
      threatEntryTypes: ["URL"],
      threatEntries: [{ url: sanitizedUrl }],
    },
  };

  const upstream = await fetch(endpoint, {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify(body),
  });

  if (!upstream.ok) {
    return jsonResponse(
      { threat: false, unverified: true, reason: `Safe Browsing upstream HTTP ${upstream.status}` },
      502
    );
  }

  const data = await upstream.json();
  const match = Array.isArray(data?.matches) && data.matches.length > 0 ? data.matches[0] : null;

  if (!match) {
    return jsonResponse({ threat: false });
  }

  const threatType = String(match.threatType || "UNSAFE_SITE");
  const reasonMap = {
    MALWARE: "This site is listed for distributing harmful software.",
    SOCIAL_ENGINEERING: "This site is flagged as a deceptive or phishing webpage.",
    UNWANTED_SOFTWARE: "This site may try to install unwanted software.",
    POTENTIALLY_HARMFUL_APPLICATION: "This site may serve harmful Android downloads.",
  };

  return jsonResponse({
    threat: true,
    threatType,
    reason: reasonMap[threatType] || "This website was flagged by Safe Browsing.",
  });
}

export default {
  async fetch(request, env) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const { pathname } = new URL(request.url);

    // Note: For public production deployments, add Cloudflare WAF Rate Limiting rules
    // (Dashboard -> Security -> WAF -> Rate limiting rules) to prevent API quota abuse.
    if (request.method === "POST" && pathname === "/api/music/recognize") {
      return handleMusicRecognize(request, env);
    }
    if (request.method === "POST" && pathname === "/api/safebrowsing/check") {
      return handleSafeBrowsingCheck(request, env);
    }
    if (request.method === "GET" && pathname === "/health") {
      return jsonResponse({
        ok: true,
        musicConfigured: Boolean(env.AUDD_API_KEY),
        safeBrowsingConfigured: Boolean(env.SAFE_BROWSING_API_KEY),
      });
    }

    return jsonResponse({ error: "Not found" }, 404);
  },
};
