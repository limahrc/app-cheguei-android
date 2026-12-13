/**
 * Cloudflare Worker 100% gratuito (sem dependências npm) para disparar Push Notifications
 * via API oficial Firebase Cloud Messaging (FCM HTTP v1) mantendo o Firebase no plano Spark.
 *
 * Secret obrigatório no Worker:
 *   FIREBASE_SERVICE_ACCOUNT_JSON -> conteúdo JSON da chave privada da Service Account do Firebase.
 */

const GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
const FIREBASE_JWKS_URL =
  "https://www.googleapis.com/service_accounts/v1/jwk/securetoken@system.gserviceaccount.com";

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    if (request.method !== "POST" || url.pathname !== "/notify-arrival") {
      return jsonResponse({ error: "Not found" }, 404);
    }

    if (!env.FIREBASE_SERVICE_ACCOUNT_JSON) {
      return jsonResponse({ error: "Missing FIREBASE_SERVICE_ACCOUNT_JSON secret" }, 500);
    }

    const authHeader = request.headers.get("Authorization") || "";
    if (!authHeader.startsWith("Bearer ")) {
      return jsonResponse({ error: "Missing Bearer token" }, 401);
    }
    const idToken = authHeader.slice("Bearer ".length).trim();

    let body;
    try {
      body = await request.json();
    } catch {
      return jsonResponse({ error: "Invalid JSON body" }, 400);
    }

    const tripId = typeof body?.tripId === "string" ? body.tripId.trim() : "";
    if (!tripId || tripId.includes("/")) {
      return jsonResponse({ error: "Invalid tripId" }, 400);
    }

    const serviceAccount = JSON.parse(env.FIREBASE_SERVICE_ACCOUNT_JSON);
    const projectId = serviceAccount.project_id;

    // 1. Verifica assinatura RS256 e validade do Firebase ID Token do viajante
    let callerUid;
    try {
      callerUid = await verifyFirebaseIdToken(idToken, projectId);
    } catch (err) {
      return jsonResponse({ error: `Unauthorized: ${err.message}` }, 401);
    }

    // 2. Obtém Access Token OAuth2 da Service Account para ler Firestore e enviar FCM HTTP v1
    const accessToken = await getServiceAccountAccessToken(serviceAccount);

    // 3. Busca e valida o documento trips/{tripId} no Firestore
    const tripDocUrl = `https://firestore.googleapis.com/v1/projects/${projectId}/databases/(default)/documents/trips/${encodeURIComponent(tripId)}`;
    const tripResp = await fetch(tripDocUrl, {
      headers: { Authorization: `Bearer ${accessToken}` },
    });

    if (!tripResp.ok) {
      return jsonResponse({ error: "Trip not found" }, 404);
    }

    const tripDoc = await tripResp.json();
    const fields = tripDoc.fields || {};
    const travelerUid = fields.travelerUid?.stringValue || "";
    const status = fields.status?.stringValue || "";
    const travelerName = fields.travelerName?.stringValue || "Seu contato";
    const destinationName = fields.destinationName?.stringValue || "local designado";
    const recipientValues = fields.recipientUids?.arrayValue?.values || [];
    const recipientUids = recipientValues
      .map((v) => v.stringValue)
      .filter((uid) => typeof uid === "string" && uid.length > 0);

    if (travelerUid !== callerUid) {
      return jsonResponse({ error: "Forbidden: caller is not trip traveler" }, 403);
    }
    if (status !== "ARRIVED") {
      return jsonResponse({ error: "Trip status is not ARRIVED" }, 409);
    }
    if (recipientUids.length === 0) {
      return jsonResponse({ sent: 0 }, 200);
    }

    // 4. Coleta fcmToken de cada destinatário em users/{uid}
    const tokens = [];
    for (const uid of recipientUids.slice(0, 20)) {
      const userUrl = `https://firestore.googleapis.com/v1/projects/${projectId}/databases/(default)/documents/users/${encodeURIComponent(uid)}`;
      const userResp = await fetch(userUrl, {
        headers: { Authorization: `Bearer ${accessToken}` },
      });
      if (userResp.ok) {
        const userDoc = await userResp.json();
        const token = userDoc.fields?.fcmToken?.stringValue;
        if (token) tokens.push(token);
      }
    }

    // 5. Envia Push FCM HTTP v1 de alta prioridade para cada token encontrado
    const fcmEndpoint = `https://fcm.googleapis.com/v1/projects/${projectId}/messages:send`;
    let sentCount = 0;

    for (const token of tokens) {
      const fcmPayload = {
        message: {
          token,
          notification: {
            title: `${travelerName} chegou!`,
            body: `Chegada confirmada em ${destinationName}.`,
          },
          data: {
            type: "ARRIVAL_ALERT",
            tripId,
            travelerName,
            destinationName,
          },
          android: {
            priority: "HIGH",
            notification: {
              channel_id: "arrival_alerts_high",
              notification_priority: "PRIORITY_MAX",
              default_vibrate_timings: true,
              default_sound: true,
            },
          },
        },
      };

      const sendResp = await fetch(fcmEndpoint, {
        method: "POST",
        headers: {
          Authorization: `Bearer ${accessToken}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify(fcmPayload),
      });

      if (sendResp.ok) {
        sentCount += 1;
      }
    }

    return jsonResponse({ sent: sentCount, totalRecipients: recipientUids.length }, 200);
  },
};

function jsonResponse(obj, status = 200) {
  return new Response(JSON.stringify(obj), {
    status,
    headers: { "Content-Type": "application/json; charset=UTF-8" },
  });
}

function base64UrlEncodeBytes(bytes) {
  let binary = "";
  for (let i = 0; i < bytes.length; i++) {
    binary += String.fromCharCode(bytes[i]);
  }
  return btoa(binary).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}

function base64UrlEncodeString(str) {
  return base64UrlEncodeBytes(new TextEncoder().encode(str));
}

function base64UrlDecodeToBytes(b64url) {
  const padded = b64url.replace(/-/g, "+").replace(/_/g, "/");
  const padLen = (4 - (padded.length % 4)) % 4;
  const binary = atob(padded + "=".repeat(padLen));
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes;
}

function pemToArrayBuffer(pem) {
  const clean = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, "")
    .replace(/-----END PRIVATE KEY-----/g, "")
    .replace(/\s+/g, "");
  return base64UrlDecodeToBytes(clean).buffer;
}

async function getServiceAccountAccessToken(sa) {
  const nowSec = Math.floor(Date.now() / 1000);
  const header = { alg: "RS256", typ: "JWT" };
  const claimSet = {
    iss: sa.client_email,
    scope:
      "https://www.googleapis.com/auth/datastore https://www.googleapis.com/auth/firebase.messaging",
    aud: GOOGLE_TOKEN_URL,
    iat: nowSec,
    exp: nowSec + 3600,
  };

  const unsignedJwt = `${base64UrlEncodeString(JSON.stringify(header))}.${base64UrlEncodeString(JSON.stringify(claimSet))}`;
  const cryptoKey = await crypto.subtle.importKey(
    "pkcs8",
    pemToArrayBuffer(sa.private_key),
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["sign"]
  );

  const signature = await crypto.subtle.sign(
    "RSASSA-PKCS1-v1_5",
    cryptoKey,
    new TextEncoder().encode(unsignedJwt)
  );
  const assertion = `${unsignedJwt}.${base64UrlEncodeBytes(new Uint8Array(signature))}`;

  const resp = await fetch(GOOGLE_TOKEN_URL, {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded" },
    body: new URLSearchParams({
      grant_type: "urn:ietf:params:oauth:grant-type:jwt-bearer",
      assertion,
    }),
  });

  if (!resp.ok) {
    throw new Error(`OAuth token exchange failed (${resp.status})`);
  }
  const data = await resp.json();
  return data.access_token;
}

async function verifyFirebaseIdToken(idToken, expectedProjectId) {
  const parts = idToken.split(".");
  if (parts.length !== 3) throw new Error("Malformed JWT");

  const header = JSON.parse(new TextDecoder().decode(base64UrlDecodeToBytes(parts[0])));
  const payload = JSON.parse(new TextDecoder().decode(base64UrlDecodeToBytes(parts[1])));

  if (header.alg !== "RS256" || !header.kid) {
    throw new Error("Invalid JWT header");
  }

  const nowSec = Math.floor(Date.now() / 1000);
  if (payload.aud !== expectedProjectId) throw new Error("Audience mismatch");
  if (payload.iss !== `https://securetoken.google.com/${expectedProjectId}`) {
    throw new Error("Issuer mismatch");
  }
  if (!payload.sub || typeof payload.sub !== "string") throw new Error("Missing subject");
  if (!payload.exp || payload.exp < nowSec) throw new Error("Token expired");

  const jwksResp = await fetch(FIREBASE_JWKS_URL);
  if (!jwksResp.ok) throw new Error("Failed to fetch Google JWKS");
  const { keys } = await jwksResp.json();
  const matchingJwk = (keys || []).find((k) => k.kid === header.kid);
  if (!matchingJwk) throw new Error("Unknown signing key id");

  const publicKey = await crypto.subtle.importKey(
    "jwk",
    matchingJwk,
    { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" },
    false,
    ["verify"]
  );

  const signedData = new TextEncoder().encode(`${parts[0]}.${parts[1]}`);
  const signatureBytes = base64UrlDecodeToBytes(parts[2]);
  const isValid = await crypto.subtle.verify(
    "RSASSA-PKCS1-v1_5",
    publicKey,
    signatureBytes,
    signedData
  );

  if (!isValid) throw new Error("Invalid JWT signature");
  return payload.sub;
}
