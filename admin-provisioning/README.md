# Secure Initial OWNER Provisioning

Piano Studio does **not** hardcode any email/password, does **not** auto-promote the first registered user, and does **not** allow selecting `OWNER` or `ADMIN` roles during normal signup.

## How to Provision the Initial `OWNER`

1. Sign in to Piano Studio using your own **Google Account**.
2. Copy your verified **Firebase Auth UID** from Firebase Console → Authentication → Users (or from the **Owner Access** status card in Account & Plans).
3. On your trusted local machine (never inside this repo or committed to git), download a **Firebase Service Account JSON key** from Firebase Console → Project Settings → Service Accounts.
4. Install `firebase-admin` in an isolated local folder:
   ```bash
   npm install --prefix /tmp/ps-admin firebase-admin
   ```
5. Run the provisioning script targeting the named Firestore database ID from `app/src/main/res/values/firebase_applet_config.xml`:
   ```bash
   export GOOGLE_APPLICATION_CREDENTIALS="/path/outside/repo/serviceAccount.json"
   NODE_PATH=/tmp/ps-admin/node_modules node admin-provisioning/provision_owner.mjs \
     --uid "<YOUR_VERIFIED_FIREBASE_UID>" \
     --db "ai-studio-android-yes-f35aae5f-26ab-4ded-a981-fc6d6acf11da"
   ```
6. Delete the temporary service account JSON file once done, then **Sign Out and Sign In** in Piano Studio so your ID token refreshes with `{ role: "OWNER" }`.

## Security Enforcement
- `/system_roles/{uid}` is strictly **server-only** (`allow write: if false` for all clients).
- `/admin_accounts/{uid}` can only be created/modified/deleted by a verified `OWNER` and strictly enforces `role == 'ADMIN'`.
- Users cannot escalate `subscriptionTier`, `subscriptionStatus`, `isLifetime`, or `role` from the app.
- Every administrative action writes an immutable append-only record to `/audit_logs/{logId}`.
