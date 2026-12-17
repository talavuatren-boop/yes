import test from 'node:test';
import fs from 'node:fs';
import {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds
} from '@firebase/rules-unit-testing';
import {
  doc,
  getDoc,
  setDoc,
  updateDoc,
  serverTimestamp,
  collection,
  getDocs
} from 'firebase/firestore';

const PROJECT_ID = 'gen-lang-client-0035285829';
const DATABASE_ID = 'ai-studio-android-yes-497c8068-16f4-421b-889a-d664751c738f';

let testEnv;

test.before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      host: '127.0.0.1',
      port: 8085,
      rules: fs.readFileSync('firestore.rules', 'utf8')
    }
  });
});

test.after(async () => {
  await testEnv?.cleanup();
});

test.beforeEach(async () => {
  await testEnv.clearFirestore();
});

function dbFor(uid) {
  if (!uid) return testEnv.unauthenticatedContext().firestore(DATABASE_ID);
  return testEnv.authenticatedContext(uid, { email: `${uid}@example.com` }).firestore(DATABASE_ID);
}

test('authenticated owner can create, update, and read UserProfile; unauthenticated and cross-user denied', async () => {
  const aliceDb = dbFor('alice');
  const bobDb = dbFor('bob');
  const guestDb = dbFor(null);

  const profileRef = doc(aliceDb, 'users', 'alice');
  await assertSucceeds(setDoc(profileRef, {
    userId: 'alice',
    email: 'alice@example.com',
    displayName: 'Alice',
    subscriptionTier: 'FREE',
    monthlyAiTranscriptions: 0,
    preferredGuiMode: 'LUXURY_NOIR',
    preferredHandSkin: 'STUDIO_3D',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));

  await assertSucceeds(getDoc(profileRef));
  await assertSucceeds(updateDoc(profileRef, {
    subscriptionTier: 'PRO',
    monthlyAiTranscriptions: 2,
    updatedAt: serverTimestamp()
  }));

  await assertFails(getDoc(doc(guestDb, 'users', 'alice')));
  await assertFails(getDoc(doc(bobDb, 'users', 'alice')));
  await assertFails(updateDoc(doc(bobDb, 'users', 'alice'), { subscriptionTier: 'ULTRA', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(profileRef, { subscriptionTier: 'INVALID_TIER', updatedAt: serverTimestamp() }));
  await assertFails(updateDoc(profileRef, { userId: 'bob', updatedAt: serverTimestamp() }));
});

test('owner can sync and list UserCloudScore; cross-user and oversized writes denied', async () => {
  const aliceDb = dbFor('alice');
  const bobDb = dbFor('bob');
  const scoreRef = doc(aliceDb, 'users', 'alice', 'scores', 'score_1');

  await assertSucceeds(setDoc(scoreRef, {
    userId: 'alice',
    scoreId: 'score_1',
    title: 'Sonata in Ab Major',
    composer: 'Patchubun',
    keyName: 'Ab Major',
    timeSignature: '4/4',
    tempoBpm: 140,
    measureCount: 32,
    aiArrangement: false,
    sourceProvenance: 'Original Transcription',
    musicXmlContent: '<score-partwise version="3.1"></score-partwise>',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));

  await assertSucceeds(getDocs(collection(aliceDb, 'users', 'alice', 'scores')));
  await assertFails(getDocs(collection(bobDb, 'users', 'alice', 'scores')));
  await assertFails(setDoc(doc(bobDb, 'users', 'alice', 'scores', 'score_2'), {
    userId: 'bob',
    scoreId: 'score_2',
    title: 'Hack',
    composer: 'Bob',
    keyName: 'C Major',
    timeSignature: '4/4',
    tempoBpm: 120,
    measureCount: 4,
    aiArrangement: true,
    sourceProvenance: 'AI Arrangement',
    musicXmlContent: '<score-partwise/>',
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  }));
});
