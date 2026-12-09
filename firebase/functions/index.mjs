import { initializeApp } from 'firebase-admin/app';
import { getAuth } from 'firebase-admin/auth';
import { FieldValue, getFirestore } from 'firebase-admin/firestore';
import { HttpsError, onCall } from 'firebase-functions/v2/https';

initializeApp();

export const deleteCoachLariAccount = onCall({ region: 'us-central1', timeoutSeconds: 120 }, async (request) => {
  if (!request.auth) throw new HttpsError('unauthenticated', 'Masuk sebelum menghapus akun.');
  const freshness = Date.now() / 1000 - Number(request.auth.token.auth_time);
  if (!Number.isFinite(freshness) || freshness > 300 || freshness < -30) {
    throw new HttpsError('failed-precondition', 'Masuk ulang untuk mengonfirmasi penghapusan.');
  }

  const uid = request.auth.uid;
  const db = getFirestore();
  const marker = db.collection('accountDeletions').doc(uid);
  await db.runTransaction(async (transaction) => {
    const existing = await transaction.get(marker);
    if (!existing.exists) {
      transaction.create(marker, { status: 'pending', requestedAt: FieldValue.serverTimestamp() });
    }
  });

  // Tombstone remains to reject queued stale writes even after Auth has removed the user.
  await db.recursiveDelete(db.collection('users').doc(uid));
  try {
    await getAuth().deleteUser(uid);
  } catch (error) {
    if (error.code !== 'auth/user-not-found') throw error;
  }
  await marker.set({ status: 'completed', completedAt: FieldValue.serverTimestamp() }, { merge: true });
  return { deleted: true };
});
