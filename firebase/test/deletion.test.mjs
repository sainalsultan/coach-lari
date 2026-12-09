import assert from 'node:assert/strict';
import { test } from 'node:test';
import { randomUUID } from 'node:crypto';
import { deleteApp, initializeApp } from 'firebase/app';
import { connectAuthEmulator, createUserWithEmailAndPassword, getAuth } from 'firebase/auth';
import { connectFirestoreEmulator, doc, getDocFromServer, getFirestore, Timestamp, writeBatch } from 'firebase/firestore';
import { connectFunctionsEmulator, getFunctions, httpsCallable } from 'firebase/functions';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';

const projectId = 'demo-coach-lari';
function client(name) {
  const app = initializeApp({ projectId, apiKey: 'emulator-only', appId: 'emulator-test' }, name);
  const auth = getAuth(app);
  const store = getFirestore(app);
  const functions = getFunctions(app, 'us-central1');
  connectAuthEmulator(auth, 'http://127.0.0.1:9099', { disableWarnings: true });
  connectFirestoreEmulator(store, '127.0.0.1', 8787);
  connectFunctionsEmulator(functions, '127.0.0.1', 5001);
  return { app, auth, store, remove: httpsCallable(functions, 'deleteCoachLariAccount') };
}

test('Auth dan Functions emulator menghapus akun pemilik, rute, dan ringkasan tanpa menyentuh akun lain', async () => {
  const a = client('delete-a');
  const b = client('delete-b');
  const guest = client('delete-guest');
  const env = await initializeTestEnvironment({ projectId });
  try {
    await assert.rejects(guest.remove({}), (error) => error.code === 'functions/unauthenticated');
    const uidA = (await createUserWithEmailAndPassword(a.auth, `a-${randomUUID()}@example.test`, randomUUID())).user.uid;
    const uidB = (await createUserWithEmailAndPassword(b.auth, `b-${randomUUID()}@example.test`, randomUUID())).user.uid;
    const runId = randomUUID();
    for (const [c, uid] of [[a, uidA], [b, uidB]]) {
      const batch = writeBatch(c.store);
      batch.set(doc(c.store, 'users', uid, 'runs', runId), {
        schemaVersion: 1, startedAtUtc: Timestamp.fromMillis(1_765_000_000_000),
        endedAtUtc: Timestamp.fromMillis(1_765_000_015_000),
        zoneId: 'Etc/UTC', localDate: '2025-12-06', activeDurationMs: 15000,
        distanceM: 15.0, source: 'PHONE', mode: 'OUTDOOR', templateId: 'STANDARD',
        status: 'STOPPED', routeStatus: 'PARTIAL', effort: 'OK',
      });
      batch.set(doc(c.store, 'users', uid, 'routes', runId), { schemaVersion: 1, encodedSegments: ['??AA'] });
      await batch.commit();
    }
    assert.deepEqual((await a.remove({})).data, { deleted: true });
    await assert.rejects(a.auth.currentUser.getIdToken(true));
    assert.equal((await getDocFromServer(doc(b.store, 'users', uidB, 'runs', runId))).exists(), true);
    await env.withSecurityRulesDisabled(async (admin) => {
      const db = admin.firestore();
      assert.equal((await getDocFromServer(doc(db, 'users', uidA, 'runs', runId))).exists(), false);
      assert.equal((await getDocFromServer(doc(db, 'users', uidA, 'routes', runId))).exists(), false);
      const marker = await getDocFromServer(doc(db, 'accountDeletions', uidA));
      assert.equal(marker.data().status, 'completed');
    });
  } finally {
    await Promise.all([env.cleanup(), deleteApp(a.app), deleteApp(b.app), deleteApp(guest.app)]);
  }
});
