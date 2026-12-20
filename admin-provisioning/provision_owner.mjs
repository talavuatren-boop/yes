/**
 * Secure Initial OWNER Provisioning Script (Firebase Admin SDK)
 *
 * Security invariants:
 * - Zero hardcoded emails, passwords, or service account keys.
 * - Requires a real, verified Firebase Auth UID passed explicitly via --uid.
 * - Sets Firebase Auth Custom Claim { role: "OWNER" } AND writes the locked
 *   server-only /system_roles/{uid} record in the named Firestore database.
 * - Never auto-promotes the first registered user.
 *
 * Usage:
 *   export GOOGLE_APPLICATION_CREDENTIALS="/path/outside/repo/serviceAccount.json"
 *   node admin-provisioning/provision_owner.mjs --uid <VERIFIED_FIREBASE_UID> --db <FIRESTORE_DATABASE_ID>
 */
import admin from 'firebase-admin';
import { getFirestore, FieldValue } from 'firebase-admin/firestore';

function parseArgs(argv) {
  const out = {};
  for (let i = 2; i < argv.length; i++) {
    if (argv[i].startsWith('--') && i + 1 < argv.length) {
      out[argv[i].slice(2)] = argv[i + 1];
      i++;
    }
  }
  return out;
}

async function main() {
  const args = parseArgs(process.argv);
  const uid = (args.uid || process.env.INITIAL_OWNER_UID || '').trim();
  const databaseId = (args.db || process.env.FIRESTORE_DATABASE_ID || '').trim();

  if (!uid || uid.length < 6) {
    console.error('Error: Provide a verified Firebase Auth UID via --uid <UID>');
    process.exit(1);
  }
  if (!databaseId) {
    console.error('Error: Provide your named Firestore database ID via --db <DATABASE_ID> (from firebase_applet_config.xml)');
    process.exit(1);
  }

  admin.initializeApp({
    credential: admin.credential.applicationDefault()
  });

  // Verify the UID actually exists in Firebase Authentication
  const userRecord = await admin.auth().getUser(uid);
  if (!userRecord || !userRecord.uid) {
    console.error(`Error: Firebase Auth user not found for UID: ${uid}`);
    process.exit(1);
  }

  const db = getFirestore(databaseId);
  const existingOwners = await db.collection('system_roles').where('role', '==', 'OWNER').limit(1).get();
  if (!existingOwners.empty && existingOwners.docs[0].id !== uid && args.force !== 'true') {
    console.error(`Refusing overwrite: an OWNER (${existingOwners.docs[0].id}) is already provisioned. Pass --force true to explicitly add another OWNER.`);
    process.exit(1);
  }

  // 1. Set trusted Firebase Auth Custom Claim
  const existingClaims = userRecord.customClaims || {};
  await admin.auth().setCustomUserClaims(uid, { ...existingClaims, role: 'OWNER' });

  // 2. Write server-only /system_roles/{uid} truth record (clients have zero write access)
  await db.collection('system_roles').doc(uid).set({
    userId: uid,
    email: userRecord.email || '',
    role: 'OWNER',
    provisionedAt: FieldValue.serverTimestamp(),
    provisionedBy: 'secure-admin-sdk-cli'
  }, { merge: true });

  // 3. Record immutable audit log entry
  await db.collection('audit_logs').add({
    actorUid: uid,
    actorRole: 'OWNER',
    action: 'PROVISION_INITIAL_OWNER',
    targetUid: uid,
    detail: `Initial OWNER provisioned via Admin SDK CLI for verified UID ${uid}`,
    timestamp: FieldValue.serverTimestamp()
  });

  console.log(`SUCCESS: Provisioned OWNER for verified UID ${uid} (${userRecord.email || 'no email'}).`);
  console.log('Next step: Sign out and sign back in inside Piano Studio to refresh the ID token custom claim.');
}

main().catch((err) => {
  console.error('Provisioning failed:', err?.message || err);
  process.exit(1);
});
