import assert from 'node:assert/strict';
import { after, before, beforeEach, test } from 'node:test';
import { readFile } from 'node:fs/promises';
import { assertFails, assertSucceeds, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { Timestamp, collection, disableNetwork, doc, enableNetwork, getDoc, getDocFromServer, getDocs, setDoc, updateDoc, writeBatch } from 'firebase/firestore';

const projectId = 'demo-coach-lari';
const runId = '1f67e3b7-6e60-4e1d-b4e2-1b0a3a723b31';
const parts = { schemaVersion: 1, encodedSegments: ['??AA', 'CCCC'] };
let env;

const validRun = () => ({
  schemaVersion: 1,
  startedAtUtc: Timestamp.fromDate(new Date('2026-12-09T15:59:30Z')),
  endedAtUtc: Timestamp.fromDate(new Date('2026-12-09T16:19:30Z')),
  zoneId: 'Asia/Makassar',
  localDate: '2026-12-09',
  activeDurationMs: 1_200_000,
  distanceM: 1260.8,
  source: 'WATCH',
  mode: 'OUTDOOR',
  templateId: 'STANDARD',
  status: 'COMPLETE',
  routeStatus: 'COMPLETE',
  effort: 'HARD',
});

function save(db, owner, result = validRun(), route = parts) {
  const batch = writeBatch(db);
  batch.set(doc(db, 'users', owner, 'runs', runId), result);
  if (route) batch.set(doc(db, 'users', owner, 'routes', runId), route);
  return batch.commit();
}

before(async () => {
  env = await initializeTestEnvironment({
    projectId,
    firestore: { rules: await readFile(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});
beforeEach(async () => { await env.clearFirestore(); });
after(async () => { await env?.cleanup(); });

test('pemilik dapat melakukan batch dan retry identik menghasilkan tepat satu sesi dan rute', async () => {
  const db = env.authenticatedContext('pelari-a').firestore();
  await assertSucceeds(save(db, 'pelari-a'));
  await disableNetwork(db);
  const pending = save(db, 'pelari-a');
  await enableNetwork(db);
  await assertSucceeds(pending);
  const secondDevice = env.authenticatedContext('pelari-a').firestore();
  const recovered = await getDocFromServer(doc(secondDevice, 'users/pelari-a/runs', runId));
  assert.equal(recovered.data().startedAtUtc.toMillis(), validRun().startedAtUtc.toMillis());
  assert.equal((await getDocs(collection(db, 'users/pelari-a/runs'))).size, 1);
  const saved = await assertSucceeds(getDoc(doc(db, 'users/pelari-a/routes', runId)));
  assert.deepEqual(saved.data().encodedSegments, parts.encodedSegments);
  const run = await getDoc(doc(db, 'users/pelari-a/runs', runId));
  assert.equal(run.data().localDate, '2026-12-09');
  await assertFails(updateDoc(run.ref, { effort: 'EASY' }));
  await assertFails(updateDoc(saved.ref, { encodedSegments: ['??BB'] }));
  await assertFails(getDocs(collection(db, 'users/pelari-a/routes')));
});

test('pengguna lain dan pengguna anonim ditolak untuk baca, list, dan unggah', async () => {
  const owner = env.authenticatedContext('pelari-a').firestore();
  await save(owner, 'pelari-a');
  for (const db of [env.authenticatedContext('pelari-b').firestore(), env.unauthenticatedContext().firestore()]) {
    await assertFails(getDoc(doc(db, 'users/pelari-a/runs', runId)));
    await assertFails(getDoc(doc(db, 'users/pelari-a/routes', runId)));
    await assertFails(getDocs(collection(db, 'users/pelari-a/runs')));
    await assertFails(save(db, 'pelari-a'));
  }
  const other = env.authenticatedContext('pelari-b').firestore();
  await assertSucceeds(save(other, 'pelari-b'));
});

test('menolak struktur invalid, segmen berlebih, ukuran string, dan pasangan yang tidak lengkap', async () => {
  const db = env.authenticatedContext('pelari-a').firestore();
  for (const invalid of [
    { ...validRun(), activeDurationMs: -1 },
    { ...validRun(), status: 'STOPPED' },
    { ...validRun(), syncStatus: 'client' },
    { ...validRun(), localDate: '2026-14-09' },
    { ...validRun(), zoneId: 8 },
    { ...validRun(), mode: 'INDOOR' },
    { ...validRun(), distanceM: 40001 },
  ]) await assertFails(save(db, 'pelari-a', invalid));
  for (const encodedSegments of [Array(17).fill('??AA'), ['?'.repeat(8001)], ['??AA', 12], ['éabc']]) {
    await assertFails(save(db, 'pelari-a', validRun(), { schemaVersion: 1, encodedSegments }));
  }
  await assertFails(save(db, 'pelari-a', validRun(), null));
  await assertFails(setDoc(doc(db, 'users/pelari-a/routes', runId), parts));
  const { distanceM: _, ...indoor } = { ...validRun(), mode: 'INDOOR', routeStatus: 'NONE' };
  await assertSucceeds(save(db, 'pelari-a', indoor, null));
});

test('tombstone mencegah baca dan retry tetapi status hanya bisa dibaca pemilik', async () => {
  const owner = env.authenticatedContext('pelari-a').firestore();
  const other = env.authenticatedContext('pelari-b').firestore();
  await assertSucceeds(save(owner, 'pelari-a'));
  const marker = doc(owner, 'accountDeletions/pelari-a');
  await assertFails(setDoc(marker, { status: 'pending' }));
  await env.withSecurityRulesDisabled(async (admin) => {
    await setDoc(doc(admin.firestore(), 'accountDeletions/pelari-a'), { status: 'pending' });
  });
  await assertSucceeds(getDoc(marker));
  await assertFails(getDoc(doc(other, 'accountDeletions/pelari-a')));
  await assertFails(save(owner, 'pelari-a'));
  await assertFails(getDoc(doc(owner, 'users/pelari-a/runs', runId)));
});
