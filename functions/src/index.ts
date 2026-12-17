import { onCall, HttpsError } from "firebase-functions/v2/https";
import * as admin from "firebase-admin";
import { getFirestore } from "firebase-admin/firestore";

if (!admin.apps.length) {
  admin.initializeApp();
}

const LR_FIRESTORE_DATABASE_ID =
  process.env.LR_FIRESTORE_DATABASE_ID ||
  "ai-studio-android-lr-817b442a-fef0-47ef-acc1-e9dc0bd794ad";

const MAX_REAUTH_AGE_SECONDS = 300; // Require authentication within 5 minutes for irreversible account wipe

/**
 * Privileged idempotent account-deletion callable function.
 *
 * Deletes:
 * 1. Firestore user root document and all nested subcollections (`analyses`, `preferences`,
 *    `trustedContacts`, `safetyChecklists`, `consents`, `reports`, `notifications`)
 * 2. Cloud Storage objects under `users/{uid}/`
 * 3. Firebase Authentication user record and revokes refresh tokens
 *
 * Deployment requires Firebase Blaze plan and `firebase deploy --only functions`.
 */
export const deleteUserAccountData = onCall(
  { enforceAppCheck: true },
  async (request) => {
    const auth = request.auth;
    if (!auth || !auth.uid) {
      throw new HttpsError(
        "unauthenticated",
        "Authentication is required to delete your LR account."
      );
    }

    const uid = auth.uid;
    const authTime = auth.token?.auth_time;
    const nowSeconds = Math.floor(Date.now() / 1000);
    if (
      typeof authTime === "number" &&
      nowSeconds - authTime > MAX_REAUTH_AGE_SECONDS
    ) {
      throw new HttpsError(
        "failed-precondition",
        "Recent reauthentication is required before permanently deleting this account."
      );
    }

    const db = getFirestore(admin.app(), LR_FIRESTORE_DATABASE_ID);
    const userDocRef = db.collection("users").doc(uid);

    // 1. Recursive Firestore delete of users/{uid} and every subcollection
    await db.recursiveDelete(userDocRef);

    // 2. Delete user Storage prefix safely (tolerate empty/unconfigured bucket only if 404/no files)
    let storageCleared = true;
    try {
      const bucket = admin.storage().bucket();
      await bucket.deleteFiles({ prefix: `users/${uid}/` });
    } catch (err: unknown) {
      const code = (err as { code?: number | string })?.code;
      if (code !== 404) {
        storageCleared = false;
      }
    }

    // 3. Revoke tokens and delete Firebase Auth user record idempotently
    try {
      await admin.auth().revokeRefreshTokens(uid);
      await admin.auth().deleteUser(uid);
    } catch (err: unknown) {
      const code = (err as { code?: string })?.code;
      if (code !== "auth/user-not-found") {
        throw new HttpsError(
          "internal",
          "Account data cleanup partially completed; Auth deletion failed."
        );
      }
    }

    return {
      status: "DELETED",
      firestoreCleared: true,
      storageCleared,
      authDeleted: true,
    };
  }
);
