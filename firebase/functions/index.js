const { onDocumentUpdated } = require("firebase-functions/v2/firestore");
const { initializeApp } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");

initializeApp();

/**
 * Disparada automaticamente quando um documento em `trips/{tripId}` muda de status
 * para `ARRIVED`, enviando push FCM de alta prioridade para todos os destinatários.
 */
exports.notifyArrivalOnTripUpdate = onDocumentUpdated(
  {
    document: "trips/{tripId}",
    region: "southamerica-east1",
  },
  async (event) => {
  const before = event.data?.before?.data();
  const after = event.data?.after?.data();

  if (!before || !after) return;
  if (before.status === "ARRIVED" || after.status !== "ARRIVED") return;

  const recipientUids = Array.isArray(after.recipientUids) ? after.recipientUids : [];
  if (recipientUids.length === 0) return;

  const db = getFirestore();
  const tokens = [];

  for (const uid of recipientUids) {
    const userSnap = await db.collection("users").document(uid).get();
    const token = userSnap.data()?.fcmToken;
    if (token) {
      tokens.push(token);
    }
  }

  if (tokens.length === 0) return;

  const travelerName = after.travelerName || "Seu contato";
  const destinationName = after.destinationName || "local designado";

  const message = {
    tokens,
    notification: {
      title: `${travelerName} chegou!`,
      body: `Chegada confirmada em ${destinationName}.`,
    },
    data: {
      type: "ARRIVAL_ALERT",
      tripId: event.params.tripId,
      travelerName,
      destinationName,
    },
    android: {
      priority: "high",
      notification: {
        channelId: "arrival_alerts_high",
        priority: "MAX",
        defaultVibrateTimings: true,
        defaultSound: true,
      },
    },
  };

  await getMessaging().sendEachForMulticast(message);
  }
);
