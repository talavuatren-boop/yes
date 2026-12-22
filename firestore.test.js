import test from 'node:test';
import fs from 'node:fs';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
let rulesTesting;
try {
  rulesTesting = require('@firebase/rules-unit-testing');
} catch {
  rulesTesting = require('/usr/local/lib/node_modules/@firebase/rules-unit-testing');
}
const { initializeTestEnvironment, assertFails, assertSucceeds } = rulesTesting;

const PROJECT_ID = 'demo-no-project';
const DATABASE_ID = 'ai-studio-android-yes-f35aae5f-26ab-4ded-a981-fc6d6acf11da';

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

function dbFor(uid, claims = {}) {
  if (!uid) return testEnv.unauthenticatedContext().firestore(DATABASE_ID);
  return testEnv.authenticatedContext(uid, { email: `${uid}@example.com`, ...claims }).firestore(DATABASE_ID);
}

function nowPast() {
  return new Date(Date.now() - 1000);
}

function baseProfile(uid, extra = {}) {
  return {
    userId: uid,
    email: `${uid}@example.com`,
    displayName: uid,
    subscriptionTier: 'FREE',
    subscriptionStatus: 'ACTIVE',
    subscriptionExpiryMs: 0,
    isLifetime: false,
    monthlyAiTranscriptions: 0,
    preferredGuiMode: 'LUXURY_NOIR',
    preferredHandSkin: 'STUDIO_3D',
    createdAt: nowPast(),
    updatedAt: nowPast(),
    ...extra
  };
}

test('USER can create own FREE profile, cannot self-upgrade tier or list other users', async () => {
  const aliceDb = dbFor('alice');
  const bobDb = dbFor('bob');
  const guestDb = dbFor(null);

  await assertSucceeds(aliceDb.collection('users').doc('alice').set(baseProfile('alice')));
  await assertSucceeds(aliceDb.collection('users').doc('alice').get());

  // Self-creating ULTRA or updating own tier MUST FAIL
  await assertFails(bobDb.collection('users').doc('bob').set(baseProfile('bob', { subscriptionTier: 'ULTRA' })));
  await assertFails(aliceDb.collection('users').doc('alice').update({ subscriptionTier: 'PRO', updatedAt: nowPast() }));
  await assertFails(aliceDb.collection('users').doc('alice').update({ isLifetime: true, updatedAt: nowPast() }));

  // Normal profile preference edit succeeds
  await assertSucceeds(aliceDb.collection('users').doc('alice').update({
    displayName: 'Alice Pianist',
    monthlyAiTranscriptions: 1,
    updatedAt: nowPast()
  }));

  // Cross-user and unauthenticated reads/list MUST FAIL
  await assertFails(guestDb.collection('users').doc('alice').get());
  await assertFails(bobDb.collection('users').doc('alice').get());
  await assertFails(aliceDb.collection('users').get());
});

test('system_roles is strictly server-only; no client (even OWNER) can write it', async () => {
  const ownerDb = dbFor('owner_uid', { role: 'OWNER' });
  const aliceDb = dbFor('alice');

  await assertFails(aliceDb.collection('system_roles').doc('alice').set({ userId: 'alice', role: 'OWNER' }));
  await assertFails(ownerDb.collection('system_roles').doc('bob').set({ userId: 'bob', role: 'OWNER' }));
});

test('OWNER > ADMIN > USER hierarchy: OWNER manages admins & grants subs; ADMIN cannot touch OWNER or create OWNER', async () => {
  // Seed OWNER marker directly using disabled security rules context (simulating Admin SDK)
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore(DATABASE_ID);
    await adminDb.collection('system_roles').doc('owner_1').set({ userId: 'owner_1', role: 'OWNER' });
    await adminDb.collection('users').doc('owner_1').set(baseProfile('owner_1'));
    await adminDb.collection('users').doc('alice').set(baseProfile('alice'));
  });

  const ownerDb = dbFor('owner_1', { role: 'OWNER' });
  const adminDb = dbFor('admin_1', { role: 'ADMIN' });
  const aliceDb = dbFor('alice');

  // OWNER can promote ADMIN (role == 'ADMIN' only, NEVER 'OWNER')
  await assertSucceeds(ownerDb.collection('admin_accounts').doc('admin_1').set({
    userId: 'admin_1',
    email: 'admin@example.com',
    displayName: 'Studio Admin',
    role: 'ADMIN',
    permissions: ['MANAGE_USERS', 'MANAGE_SUBSCRIPTIONS'],
    grantedBy: 'owner_1',
    grantedAt: nowPast()
  }));
  await assertFails(ownerDb.collection('admin_accounts').doc('other').set({
    userId: 'other',
    email: 'other@example.com',
    displayName: 'Illegal Owner',
    role: 'OWNER',
    grantedBy: 'owner_1',
    grantedAt: nowPast()
  }));

  // Regular USER cannot promote anyone to ADMIN
  await assertFails(aliceDb.collection('admin_accounts').doc('alice').set({
    userId: 'alice',
    email: 'alice@example.com',
    displayName: 'Alice',
    role: 'ADMIN',
    grantedBy: 'alice',
    grantedAt: nowPast()
  }));

  // OWNER can grant lifetime ULTRA subscription to Alice and log audit event
  await assertSucceeds(ownerDb.collection('users').doc('alice').update({
    subscriptionTier: 'ULTRA',
    subscriptionStatus: 'ACTIVE',
    isLifetime: true,
    subscriptionExpiryMs: 0,
    updatedAt: nowPast()
  }));
  await assertSucceeds(ownerDb.collection('audit_logs').doc('log_1').set({
    actorUid: 'owner_1',
    actorRole: 'OWNER',
    action: 'GRANT_SUBSCRIPTION',
    targetUid: 'alice',
    detail: 'Granted lifetime ULTRA',
    timestamp: nowPast()
  }));

  // Audit logs are strictly immutable (no update or delete)
  await assertFails(ownerDb.collection('audit_logs').doc('log_1').update({ detail: 'tampered' }));
  await assertFails(ownerDb.collection('audit_logs').doc('log_1').delete());

  // ADMIN can manage Alice's subscription, CANNOT modify OWNER, CANNOT edit system_config
  await assertSucceeds(adminDb.collection('users').doc('alice').update({
    subscriptionTier: 'PRO',
    subscriptionStatus: 'ACTIVE',
    updatedAt: nowPast()
  }));
  await assertFails(adminDb.collection('users').doc('owner_1').update({
    subscriptionStatus: 'SUSPENDED',
    updatedAt: nowPast()
  }));
  await assertFails(adminDb.collection('system_config').doc('global').set({
    allowNewRegistrations: true,
    maintenanceMode: false,
    enable3dPerformanceStudio: true,
    enableExternalOmr: true,
    updatedBy: 'admin_1',
    updatedAt: nowPast()
  }));

  // OWNER can update system_config & record complimentary grant payment
  await assertSucceeds(ownerDb.collection('system_config').doc('global').set({
    allowNewRegistrations: true,
    maintenanceMode: false,
    enable3dPerformanceStudio: true,
    enableExternalOmr: true,
    updatedBy: 'owner_1',
    updatedAt: nowPast()
  }));
  await assertSucceeds(ownerDb.collection('payments').doc('pay_1').set({
    userId: 'alice',
    userEmail: 'alice@example.com',
    tier: 'ULTRA',
    amountCents: 0,
    currency: 'USD',
    source: 'OWNER_GRANT',
    status: 'GRANTED',
    note: 'VIP lifetime access',
    grantedBy: 'owner_1',
    createdAt: nowPast()
  }));
  await assertFails(aliceDb.collection('payments').doc('pay_fake').set({
    userId: 'alice',
    tier: 'ULTRA',
    amountCents: 0,
    currency: 'USD',
    source: 'OWNER_GRANT',
    status: 'GRANTED',
    createdAt: nowPast()
  }));
});

test('owner can sync and list own UserCloudScore; cross-user denied', async () => {
  const aliceDb = dbFor('alice');
  const bobDb = dbFor('bob');
  const ref = aliceDb.collection('users').doc('alice').collection('scores').doc('score_1');

  await assertSucceeds(ref.set({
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
    createdAt: nowPast(),
    updatedAt: nowPast()
  }));

  await assertSucceeds(aliceDb.collection('users').doc('alice').collection('scores').get());
  await assertFails(bobDb.collection('users').doc('alice').collection('scores').get());
});

test('owner can CRUD own studio_projects with valid BPM; cross-user and invalid BPM denied', async () => {
  const aliceDb = dbFor('alice');
  const bobDb = dbFor('bob');
  const ref = aliceDb.collection('users').doc('alice').collection('studio_projects').doc('proj_1');

  await assertSucceeds(ref.set({
    userId: 'alice',
    projectId: 'proj_1',
    title: 'Midnight Sketch',
    bpm: 120,
    trackCount: 4,
    projectJson: '{"id":"proj_1","title":"Midnight Sketch","bpm":120,"tracks":[]}',
    updatedAt: nowPast()
  }));

  await assertSucceeds(aliceDb.collection('users').doc('alice').collection('studio_projects').get());
  await assertFails(bobDb.collection('users').doc('alice').collection('studio_projects').get());
  await assertFails(bobDb.collection('users').doc('alice').collection('studio_projects').doc('proj_1').delete());

  // Out-of-range BPM must fail
  await assertFails(aliceDb.collection('users').doc('alice').collection('studio_projects').doc('proj_bad').set({
    userId: 'alice',
    projectId: 'proj_bad',
    title: 'Too Fast',
    bpm: 999,
    trackCount: 1,
    projectJson: '{}',
    updatedAt: nowPast()
  }));

  await assertSucceeds(ref.delete());
});
