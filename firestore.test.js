const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function safePastDate(msAgo = 5000) {
  return new Date(Date.now() - msAgo);
}

function validProfile(uid, ts = safePastDate(5000)) {
  return {
    uid,
    firstName: "Asha",
    lastName: "Reddy",
    age: 26,
    ageEligible: true,
    country: "India",
    stateOrRegion: "Telangana",
    cityOrTown: "Hyderabad",
    preferredLanguage: "en",
    profession: "Educator",
    discoverySource: "Friend",
    linkedProviders: ["google.com"],
    onboardingCompleted: true,
    privacyAcknowledged: true,
    aiConsentGranted: true,
    accountStatus: "ACTIVE",
    schemaVersion: 1,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validPreferences(ts = safePastDate(5000)) {
  return {
    themeMode: "DARK",
    language: "te",
    localOnlyProcessing: false,
    aiAssistedAnalysis: true,
    externalAiConsentGranted: true,
    saveAnalysisHistory: true,
    redactSensitiveInfo: true,
    dataRetentionDays: 30,
    notificationsEnabled: true,
    safetyRemindersEnabled: true,
    analysisNotificationsEnabled: true,
    schemaVersion: 1,
    updatedAt: ts,
  };
}

function validAnalysis(ts = safePastDate(5000)) {
  return {
    contentType: "MESSAGE",
    sanitizedTitle: "Urgent KYC verification alert",
    assessment: "HIGH_RISK",
    threatCategories: ["Phishing"],
    summary: "Suspicious message urging OTP sharing.",
    whyItMatters: "Attackers use fake KYC deadlines to hijack accounts.",
    observedIndicators: ["Urgency language"],
    inferredIndicators: ["Impersonation pattern"],
    recommendedActions: ["Do not click the link"],
    verificationSteps: ["Check official bank app"],
    limitations: ["Offline deterministic check"],
    evidenceSources: ["LR local heuristic engine"],
    extractedArtifacts: ["https://example.invalid/[REDACTED]"],
    technicalDetails: "Redacted technical metadata",
    processingMode: "LOCAL_ONLY",
    analysisTimestamp: Date.now() - 5000,
    saved: false,
    syncStatus: "SYNCED",
    schemaVersion: 1,
    createdAt: ts,
    updatedAt: ts,
  };
}

function validContact(ts = safePastDate(5000)) {
  return {
    name: "Meera",
    phoneOrHandle: "+91 9000000001",
    relationship: "Sister",
    addedAt: 1000,
    schemaVersion: 1,
    createdAt: ts,
    updatedAt: ts,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

// Case 01
test("01. Unauthenticated reads are rejected across user profiles, subcollections, and unknown paths", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("users").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("analyses").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("trustedContacts").get());
  await assertFails(unauth.collection("unknownRoot").get());
});

// Case 02
test("02. Unauthenticated writes are rejected across user profiles and subcollections", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  const ts = safePastDate();
  await assertFails(unauth.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID, ts)));
  await assertFails(
    unauth.collection("users").doc(ALICE_UID).collection("analyses").doc("a1").set(validAnalysis(ts))
  );
  await assertFails(
    unauth.collection("users").doc(ALICE_UID).collection("trustedContacts").doc("c1").set(validContact(ts))
  );
});

// Case 03
test("03. Authenticated owner can create and read own profile", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = alice.collection("users").doc(ALICE_UID);
  await assertSucceeds(ref.set(validProfile(ALICE_UID, safePastDate(5000))));
  await assertSucceeds(ref.get());
});

// Case 04
test("04. Authenticated owner cannot list /users root collection (anti-enumeration)", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(alice.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID)));
  await assertFails(alice.collection("users").get());
});

// Case 05
test("05. Cross-user read denial prevents Bob from reading Alice's profile and subcollections", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID));
    await db.collection("users").doc(ALICE_UID).collection("analyses").doc("a1").set(validAnalysis());
    await db.collection("users").doc(ALICE_UID).collection("preferences").doc("main").set(validPreferences());
  });

  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("analyses").get());
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("analyses").doc("a1").get());
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("preferences").doc("main").get());
});

// Case 06
test("06. Cross-user write, update, and delete denial protects Alice from Bob", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID));
    await db.collection("users").doc(ALICE_UID).collection("analyses").doc("a1").set(validAnalysis());
    await db.collection("users").doc(ALICE_UID).collection("trustedContacts").doc("c1").set(validContact());
  });

  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bob.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID)));
  await assertFails(
    bob.collection("users").doc(ALICE_UID).collection("analyses").doc("a1").update({
      saved: true,
      updatedAt: safePastDate(1000),
    })
  );
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("trustedContacts").doc("c1").delete());
  await assertFails(bob.collection("users").doc(ALICE_UID).delete());
});

// Case 07
test("07. Temporary Dev Policy allows own unverified password user access while enforcing UID isolation & schema rules", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID));
    await db.collection("users").doc(BOB_UID).set(validProfile(BOB_UID));
  });

  const unverifiedPasswordAlice = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: false,
    firebase: { sign_in_provider: "password" },
  }).firestore();

  // Temporary Dev Policy: owner with unverified email CAN read and write strictly within own /users/{uid}
  await assertSucceeds(unverifiedPasswordAlice.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(
    unverifiedPasswordAlice.collection("users").doc(ALICE_UID).collection("analyses").doc("a1").set(validAnalysis())
  );
  await assertSucceeds(
    unverifiedPasswordAlice.collection("users").doc(ALICE_UID).update({
      profession: "Analyst",
      updatedAt: safePastDate(1000),
    })
  );

  // Strict UID isolation still blocks cross-user reads/writes even under Temporary Dev Policy
  await assertFails(unverifiedPasswordAlice.collection("users").doc(BOB_UID).get());
  await assertFails(
    unverifiedPasswordAlice.collection("users").doc(BOB_UID).update({
      profession: "Hijacked",
      updatedAt: safePastDate(1000),
    })
  );
  await assertFails(
    unverifiedPasswordAlice.collection("users").doc(BOB_UID).collection("analyses").doc("b1").set(validAnalysis())
  );
});

// Case 08
test("08. Password-provider user with email_verified=true succeeds on own documents", async () => {
  const verifiedPasswordUser = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
    firebase: { sign_in_provider: "password" },
  }).firestore();

  const ref = verifiedPasswordUser.collection("users").doc(ALICE_UID);
  await assertSucceeds(ref.set(validProfile(ALICE_UID)));
  await assertSucceeds(ref.get());
  await assertSucceeds(ref.collection("analyses").doc("a1").set(validAnalysis()));
});

// Case 09
test("09. Owner analysis create, partial update, @DocumentId 'id' rejection, and delete succeed", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  await assertSucceeds(userRoot.set(validProfile(ALICE_UID, safePastDate(5000))));
  const analyses = userRoot.collection("analyses");

  await assertSucceeds(analyses.doc("a1").set(validAnalysis(safePastDate(5000))));
  await assertSucceeds(analyses.doc("a1").update({ saved: true, updatedAt: safePastDate(1000) }));
  await assertFails(
    analyses.doc("a1").update({ createdAt: safePastDate(500), updatedAt: safePastDate(500) })
  );
  await assertFails(
    analyses.doc("a2").set({
      ...validAnalysis(safePastDate(5000)),
      id: "a2",
    })
  );
  await assertSucceeds(analyses.doc("a1").delete());
});

// Case 10
test("10. Profile rejects forged uid and immutable uid/createdAt mutation on update", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = alice.collection("users").doc(ALICE_UID);

  // Forged uid on create
  await assertFails(ref.set(validProfile(BOB_UID)));

  // Valid create
  await assertSucceeds(ref.set(validProfile(ALICE_UID, safePastDate(10000))));

  // Mutate uid
  await assertFails(ref.update({ uid: BOB_UID, updatedAt: safePastDate(1000) }));

  // Mutate createdAt
  await assertFails(ref.update({ createdAt: safePastDate(500), updatedAt: safePastDate(500) }));
});

// Case 11
test("11. Reject forged admin/role privilege fields and raw secret keys", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ref = alice.collection("users").doc(ALICE_UID);
  await assertSucceeds(ref.set(validProfile(ALICE_UID)));

  await assertFails(ref.update({ role: "admin", updatedAt: safePastDate(1000) }));
  await assertFails(ref.update({ isAdmin: true, updatedAt: safePastDate(1000) }));
  await assertFails(ref.update({ subscriptionTier: "PRO", updatedAt: safePastDate(1000) }));
  await assertFails(ref.update({ password: "secret", updatedAt: safePastDate(1000) }));
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("analyses").doc("a_secret").set({
      ...validAnalysis(),
      rawSms: "OTP is 123456",
    })
  );
});

// Case 12
test("12. Reject invalid field types and out-of-range numeric/boolean constraints", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRef = alice.collection("users").doc(ALICE_UID);

  // Underage ageEligible=false and underage age < 18 or > 120
  await assertFails(userRef.set({ ...validProfile(ALICE_UID), ageEligible: false }));
  await assertFails(userRef.set({ ...validProfile(ALICE_UID), age: 17 }));
  await assertFails(userRef.set({ ...validProfile(ALICE_UID), age: 121 }));
  await assertFails(userRef.set({ ...validProfile(ALICE_UID), age: "25" }));

  // Unsupported language code
  await assertFails(userRef.set({ ...validProfile(ALICE_UID), preferredLanguage: "xx" }));

  // Establish active parent doc for subcollection field-validation checks
  await assertSucceeds(userRef.set(validProfile(ALICE_UID)));

  // Invalid dataRetentionDays bounds
  await assertFails(
    userRef.collection("preferences").doc("main").set({ ...validPreferences(), dataRetentionDays: 0 })
  );
  await assertFails(
    userRef.collection("preferences").doc("main").set({ ...validPreferences(), dataRetentionDays: 999 })
  );

  // Wrong type for threatCategories (string instead of list)
  await assertFails(
    userRef.collection("analyses").doc("bad_type").set({
      ...validAnalysis(),
      threatCategories: "Phishing",
    })
  );
});

// Case 13
test("13. Reject oversized strings and arrays exceeding bounded schema constraints", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRef = alice.collection("users").doc(ALICE_UID);

  await assertFails(
    userRef.set({
      ...validProfile(ALICE_UID),
      firstName: "A".repeat(81),
    })
  );
  await assertFails(
    userRef.set({
      ...validProfile(ALICE_UID),
      linkedProviders: ["p1", "p2", "p3", "p4", "p5", "p6"],
    })
  );
  await assertFails(
    userRef.collection("analyses").doc("long_sum").set({
      ...validAnalysis(),
      summary: "X".repeat(801),
    })
  );
});

// Case 14
test("14. Reject tampered future timestamps exceeding request.time", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const futureDate = new Date(Date.now() + 60_000);
  await assertFails(alice.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID, futureDate)));
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("analyses").doc("future_a").set(validAnalysis(futureDate))
  );
});

// Case 15
test("15. Preferences subcollection permits doc 'main' and denies arbitrary doc IDs", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  await assertSucceeds(userRoot.set(validProfile(ALICE_UID)));
  const prefs = userRoot.collection("preferences");

  await assertSucceeds(prefs.doc("main").set(validPreferences()));
  await assertFails(prefs.doc("other").set(validPreferences()));
});

// Case 16
test("16. Owner trustedContacts, checklists, consents, reports, and notifications CRUD succeed", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  await assertSucceeds(userRoot.set(validProfile(ALICE_UID)));
  const ts = safePastDate(5000);

  await assertSucceeds(userRoot.collection("trustedContacts").doc("c1").set(validContact(ts)));
  await assertSucceeds(
    userRoot.collection("trustedContacts").doc("c1").update({ relationship: "Brother", updatedAt: safePastDate(1000) })
  );
  await assertFails(
    userRoot.collection("trustedContacts").doc("c1").update({ createdAt: safePastDate(500), updatedAt: safePastDate(500) })
  );

  await assertSucceeds(
    userRoot.collection("safetyChecklists").doc("wa_2fa").set({
      checklistId: "whatsapp",
      itemId: "wa_2fa",
      checked: true,
      schemaVersion: 1,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    userRoot.collection("consents").doc("c1").set({
      consentType: "EXTERNAL_GEMINI_AI",
      granted: true,
      policyVersion: "2.0",
      recordedAt: Date.now() - 5000,
      schemaVersion: 1,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    userRoot.collection("reports").doc("r1").set({
      title: "Suspicious UPI scam draft",
      category: "Financial Fraud",
      sanitizedSummary: "Redacted incident summary",
      status: "DRAFT",
      schemaVersion: 1,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    userRoot.collection("notifications").doc("n1").set({
      title: "Cloud sync enabled",
      body: "Your safety records are synced.",
      category: "SYNC",
      read: false,
      schemaVersion: 1,
      createdAt: ts,
    })
  );
});

// Case 17
test("17. Kotlin-mirrored subcollection list queries succeed cleanly even on empty collections", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);

  await assertSucceeds(userRoot.collection("analyses").orderBy("analysisTimestamp", "desc").limit(100).get());
  await assertSucceeds(userRoot.collection("trustedContacts").orderBy("addedAt", "asc").limit(50).get());
  await assertSucceeds(userRoot.collection("safetyChecklists").limit(100).get());
  await assertSucceeds(userRoot.collection("consents").orderBy("recordedAt", "desc").limit(100).get());
  await assertSucceeds(userRoot.collection("reports").orderBy("updatedAt", "desc").limit(50).get());
  await assertSucceeds(userRoot.collection("notifications").orderBy("createdAt", "desc").limit(30).get());
});

// Case 18
test("18. Account in DELETING status blocks new subcollection writes and profile edits while allowing ordered cleanup delete", async () => {
  const recentAuthTime = Math.floor(Date.now() / 1000);
  const alice = testEnv.authenticatedContext(ALICE_UID, { auth_time: recentAuthTime }).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);

  await assertSucceeds(userRoot.set(validProfile(ALICE_UID, safePastDate(10000))));
  await assertSucceeds(userRoot.collection("analyses").doc("a1").set(validAnalysis(safePastDate(10000))));

  // Direct delete of ACTIVE /users/{uid} without DELETING + tombstone must fail
  await assertFails(userRoot.delete());

  // Creating a user profile directly in DELETING status is blocked
  const bob = testEnv.authenticatedContext(BOB_UID, { auth_time: recentAuthTime }).firestore();
  await assertFails(
    bob.collection("users").doc(BOB_UID).set({
      ...validProfile(BOB_UID, safePastDate(10000)),
      accountStatus: "DELETING",
    })
  );

  // Transition ACTIVE -> DELETING with recent auth
  await assertSucceeds(
    userRoot.update({
      accountStatus: "DELETING",
      updatedAt: safePastDate(2000),
    })
  );

  // Cannot revert DELETING -> ACTIVE or edit profile fields once DELETING
  await assertFails(
    userRoot.update({
      accountStatus: "ACTIVE",
      updatedAt: safePastDate(1000),
    })
  );

  // Subcollection creates/updates are blocked while DELETING
  await assertFails(userRoot.collection("analyses").doc("a2").set(validAnalysis(safePastDate(1000))));
  await assertFails(
    userRoot.collection("analyses").doc("a1").update({ saved: true, updatedAt: safePastDate(1000) })
  );

  // Delete without tombstone still fails even in DELETING
  await assertFails(userRoot.delete());

  // Owner recursive delete across subcollections, tombstone creation, and user root delete succeed
  await assertSucceeds(userRoot.collection("analyses").doc("a1").delete());
  await assertSucceeds(
    alice.collection("deletionTombstones").doc(ALICE_UID).set({
      status: "DELETED",
      schemaVersion: 1,
      createdAt: safePastDate(1000),
    })
  );
  await assertSucceeds(userRoot.delete());
});

// Case 19
test("19. Undefined root collections (/admin, /public, /config) fail default-deny", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(alice.collection("admin").doc("settings").get());
  await assertFails(alice.collection("admin").doc("settings").set({ admin: true }));
  await assertFails(alice.collection("public").doc("feed").get());
  await assertFails(alice.collection("config").doc("keys").set({ apiKey: "none" }));
});

// Case 20
test("20. Arbitrary unmodeled subcollections under /users/{uid} fail default-deny", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  await assertFails(userRoot.collection("privateVault").doc("v1").set({ secret: "x" }));
  await assertFails(userRoot.collection("privateVault").get());
});

// Case 21
test("21. Orphaned subcollection writes fail when /users/{uid} does not exist yet", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  const ts = safePastDate(5000);

  await assertFails(userRoot.collection("analyses").doc("orphan").set(validAnalysis(ts)));
  await assertFails(userRoot.collection("preferences").doc("main").set(validPreferences(ts)));
  await assertFails(userRoot.collection("trustedContacts").doc("c1").set(validContact(ts)));
});

// Case 22
test("22. Atomic onboarding batch creates profile, preferences, consents, and welcome notification together", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  const ts = safePastDate(5000);

  const batch = alice.batch();
  batch.set(userRoot, validProfile(ALICE_UID, ts));
  batch.set(userRoot.collection("preferences").doc("main"), validPreferences(ts));
  batch.set(userRoot.collection("consents").doc("privacy_1"), {
    consentType: "PRIVACY_DISCLOSURE",
    granted: true,
    policyVersion: "2.0",
    recordedAt: Date.now() - 5000,
    schemaVersion: 1,
    updatedAt: ts,
  });
  batch.set(userRoot.collection("notifications").doc("welcome_1"), {
    title: "LR Account Configured",
    body: "Cloud profile and UID-isolated security sync are active.",
    category: "ACCOUNT",
    read: false,
    schemaVersion: 1,
    createdAt: ts,
  });
  await assertSucceeds(batch.commit());
});

// Case 23
test("23. Deletion tombstones allow owner create/get, block listing, cross-user access, and mutation/deletion", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauth = testEnv.unauthenticatedContext().firestore();
  const ts = safePastDate(5000);

  // Unauthenticated and cross-user denied
  await assertFails(unauth.collection("deletionTombstones").doc(ALICE_UID).get());
  await assertFails(
    unauth.collection("deletionTombstones").doc(ALICE_UID).set({
      status: "DELETED",
      schemaVersion: 1,
      createdAt: ts,
    })
  );
  await assertFails(alice.collection("deletionTombstones").get());

  // Valid owner tombstone create & read
  await assertSucceeds(
    alice.collection("deletionTombstones").doc(ALICE_UID).set({
      status: "DELETED",
      schemaVersion: 1,
      createdAt: ts,
    })
  );
  await assertSucceeds(alice.collection("deletionTombstones").doc(ALICE_UID).get());

  // Cross-user read or write denied
  await assertFails(bob.collection("deletionTombstones").doc(ALICE_UID).get());
  await assertFails(
    bob.collection("deletionTombstones").doc(ALICE_UID).set({
      status: "DELETED",
      schemaVersion: 1,
      createdAt: ts,
    })
  );

  // Tombstone is immutable: owner cannot update or delete it
  await assertFails(
    alice.collection("deletionTombstones").doc(ALICE_UID).update({
      status: "ACTIVE",
    })
  );
  await assertFails(alice.collection("deletionTombstones").doc(ALICE_UID).delete());
});

// Case 24
test("24. Deletion tombstones reject PII fields, invalid status, or future timestamps", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = safePastDate(5000);

  await assertFails(
    alice.collection("deletionTombstones").doc(ALICE_UID).set({
      status: "DELETED",
      email: "alice@example.com",
      schemaVersion: 1,
      createdAt: ts,
    })
  );
  await assertFails(
    alice.collection("deletionTombstones").doc(ALICE_UID).set({
      status: "ACTIVE",
      schemaVersion: 1,
      createdAt: ts,
    })
  );
  await assertFails(
    alice.collection("deletionTombstones").doc(ALICE_UID).set({
      status: "DELETED",
      schemaVersion: 1,
      createdAt: new Date(Date.now() + 60_000),
    })
  );
});

// Case 25
test("25. Tombstoned UID cannot recreate /users/{uid} profile", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const ts = safePastDate(5000);

  await assertSucceeds(
    alice.collection("deletionTombstones").doc(ALICE_UID).set({
      status: "DELETED",
      schemaVersion: 1,
      createdAt: ts,
    })
  );

  // Stale session or re-auth attempt under tombstoned UID must fail
  await assertFails(alice.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID, safePastDate(1000))));
});

// Case 26
test("26. Partial updates across profile, preferences, reports, and notifications enforce immutability", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  const ts = safePastDate(10000);

  await assertSucceeds(userRoot.set(validProfile(ALICE_UID, ts)));
  await assertSucceeds(userRoot.collection("preferences").doc("main").set(validPreferences(ts)));
  await assertSucceeds(
    userRoot.collection("reports").doc("r1").set({
      title: "Initial draft",
      category: "Financial / UPI Fraud",
      sanitizedSummary: "Redacted incident summary",
      status: "DRAFT",
      schemaVersion: 1,
      createdAt: ts,
      updatedAt: ts,
    })
  );
  await assertSucceeds(
    userRoot.collection("notifications").doc("n1").set({
      title: "Security alert",
      body: "Original alert text.",
      category: "SECURITY",
      read: false,
      schemaVersion: 1,
      createdAt: ts,
    })
  );

  // Partial profile & preference updates succeed
  await assertSucceeds(
    userRoot.update({
      firstName: "Asha Updated",
      profession: "Security Trainer",
      updatedAt: safePastDate(1000),
    })
  );
  await assertSucceeds(
    userRoot.collection("preferences").doc("main").update({
      saveAnalysisHistory: false,
      dataRetentionDays: 14,
      updatedAt: safePastDate(1000),
    })
  );

  // Partial report update succeeds; invalid status, oversized summary, and createdAt mutation fail
  await assertSucceeds(
    userRoot.collection("reports").doc("r1").update({
      title: "Updated draft title",
      referenceNumber: "REF-1930-99",
      updatedAt: safePastDate(1000),
    })
  );
  await assertFails(
    userRoot.collection("reports").doc("r1").update({
      status: "PUBLISHED",
      updatedAt: safePastDate(500),
    })
  );
  await assertFails(
    userRoot.collection("reports").doc("r1").update({
      sanitizedSummary: "S".repeat(1201),
      updatedAt: safePastDate(500),
    })
  );
  await assertFails(
    userRoot.collection("reports").doc("r1").update({
      createdAt: safePastDate(500),
      updatedAt: safePastDate(500),
    })
  );

  // Notification update permits read toggle only; mutating title/body/category fails
  await assertSucceeds(userRoot.collection("notifications").doc("n1").update({ read: true }));
  await assertFails(
    userRoot.collection("notifications").doc("n1").update({
      title: "Tampered alert title",
      read: true,
    })
  );
});

// Case 27
test("27. Saved-only analyses query, immutable analysisTimestamp, enum allowlists, and list type guards", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  const ts = safePastDate(10000);

  await assertSucceeds(userRoot.set(validProfile(ALICE_UID, ts)));
  await assertSucceeds(userRoot.collection("analyses").doc("a1").set({ ...validAnalysis(ts), saved: true }));

  // Kotlin-mirrored saved-only ordered query succeeds for owner, fails for Bob
  await assertSucceeds(
    userRoot
      .collection("analyses")
      .where("saved", "==", true)
      .orderBy("analysisTimestamp", "desc")
      .limit(50)
      .get()
  );
  await assertFails(
    bob
      .collection("users")
      .doc(ALICE_UID)
      .collection("analyses")
      .where("saved", "==", true)
      .orderBy("analysisTimestamp", "desc")
      .limit(50)
      .get()
  );

  // Mutating analysisTimestamp on update is blocked
  await assertFails(
    userRoot.collection("analyses").doc("a1").update({
      analysisTimestamp: Date.now() - 1000,
      updatedAt: safePastDate(1000),
    })
  );

  // Invalid enums or non-string list entries are rejected
  await assertFails(
    userRoot.collection("analyses").doc("bad_enum").set({
      ...validAnalysis(ts),
      syncStatus: "UNKNOWN_STATUS",
    })
  );
  await assertFails(
    userRoot.collection("analyses").doc("bad_list").set({
      ...validAnalysis(ts),
      threatCategories: [12345],
    })
  );
});

// Case 28
test("28. Atomic consent + preference + profile batch update succeeds and oversized IDs are rejected", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  const ts = safePastDate(10000);

  await assertSucceeds(userRoot.set(validProfile(ALICE_UID, ts)));
  await assertSucceeds(userRoot.collection("preferences").doc("main").set(validPreferences(ts)));

  const batch = alice.batch();
  batch.update(userRoot.collection("preferences").doc("main"), {
    externalAiConsentGranted: false,
    aiAssistedAnalysis: false,
    updatedAt: safePastDate(1000),
  });
  batch.update(userRoot, {
    aiConsentGranted: false,
    updatedAt: safePastDate(1000),
  });
  batch.set(userRoot.collection("consents").doc("ai_revoke_1"), {
    consentType: "EXTERNAL_GEMINI_AI",
    granted: false,
    policyVersion: "2.0",
    recordedAt: Date.now() - 1000,
    schemaVersion: 1,
    updatedAt: safePastDate(1000),
  });
  await assertSucceeds(batch.commit());

  // Oversized doc ID (> 128 chars) is blocked by isValidId
  await assertFails(
    userRoot.collection("analyses").doc("x".repeat(129)).set(validAnalysis(safePastDate(1000)))
  );
});

// Case 29
test("29. Analysis toUpdateMap-style full update preserves immutable timestamps and retention prune query succeeds", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  const createdTs = safePastDate(60_000);
  const cutoffMs = Date.now() - 10_000;

  await assertSucceeds(userRoot.set(validProfile(ALICE_UID, createdTs)));
  await assertSucceeds(
    userRoot.collection("analyses").doc("a_old_unsaved").set({
      ...validAnalysis(createdTs),
      analysisTimestamp: cutoffMs - 5_000,
      saved: false,
    })
  );
  await assertSucceeds(
    userRoot.collection("analyses").doc("a_old_saved").set({
      ...validAnalysis(createdTs),
      analysisTimestamp: cutoffMs - 5_000,
      saved: true,
    })
  );

  // Full toUpdateMap()-style update omits createdAt and analysisTimestamp and preserves immutability
  await assertSucceeds(
    userRoot.collection("analyses").doc("a_old_unsaved").update({
      contentType: "MESSAGE",
      sanitizedTitle: "Updated KYC alert title",
      assessment: "HIGH_RISK",
      threatCategories: ["Phishing"],
      summary: "Updated sanitized summary after re-analysis.",
      whyItMatters: "Account takeover prevention.",
      observedIndicators: ["Urgency language"],
      inferredIndicators: ["Impersonation pattern"],
      recommendedActions: ["Ignore and report"],
      verificationSteps: ["Verify via official app"],
      limitations: ["Offline deterministic check"],
      evidenceSources: ["LR local heuristic engine"],
      extractedArtifacts: ["https://example.invalid/[REDACTED]"],
      technicalDetails: "Redacted metadata",
      processingMode: "LOCAL_ONLY",
      saved: true,
      syncStatus: "SYNCED",
      schemaVersion: 1,
      updatedAt: safePastDate(1000),
    })
  );

  // Prune-mirrored compound query (saved == false && analysisTimestamp < cutoff) succeeds for owner and fails for Bob
  await assertSucceeds(
    userRoot
      .collection("analyses")
      .where("saved", "==", false)
      .where("analysisTimestamp", "<", cutoffMs)
      .orderBy("analysisTimestamp", "desc")
      .limit(100)
      .get()
  );
  await assertFails(
    bob
      .collection("users")
      .doc(ALICE_UID)
      .collection("analyses")
      .where("saved", "==", false)
      .where("analysisTimestamp", "<", cutoffMs)
      .orderBy("analysisTimestamp", "desc")
      .limit(100)
      .get()
  );
});

// Case 30
test("30. Element-wise string list validation rejects invalid elements beyond index 0 and disallowed providers", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const userRoot = alice.collection("users").doc(ALICE_UID);
  const ts = safePastDate(5000);

  // Disallowed linkedProviders entry rejected
  await assertFails(
    userRoot.set({
      ...validProfile(ALICE_UID, ts),
      linkedProviders: ["google.com", "github.com"],
    })
  );

  await assertSucceeds(userRoot.set(validProfile(ALICE_UID, ts)));

  // Non-string element at index > 0 is rejected
  await assertFails(
    userRoot.collection("analyses").doc("bad_idx1").set({
      ...validAnalysis(ts),
      observedIndicators: ["Valid indicator", 999],
    })
  );

  // Oversized list item at index > 0 is rejected
  await assertFails(
    userRoot.collection("analyses").doc("oversized_item").set({
      ...validAnalysis(ts),
      observedIndicators: ["Valid indicator", "A".repeat(401)],
    })
  );

  // Valid multi-element list succeeds
  await assertSucceeds(
    userRoot.collection("analyses").doc("good_multi").set({
      ...validAnalysis(ts),
      observedIndicators: ["Indicator 1", "Indicator 2", "Indicator 3"],
    })
  );
});

// Case 31
test("31. Stale auth_time (>300s) blocks DELETING transition and /users/{uid} deletion", async () => {
  const staleAuthTime = Math.floor(Date.now() / 1000) - 600;
  const recentAuthTime = Math.floor(Date.now() / 1000);

  const staleAlice = testEnv.authenticatedContext(ALICE_UID, { auth_time: staleAuthTime }).firestore();
  const recentAlice = testEnv.authenticatedContext(ALICE_UID, { auth_time: recentAuthTime }).firestore();
  const ts = safePastDate(10000);

  await assertSucceeds(recentAlice.collection("users").doc(ALICE_UID).set(validProfile(ALICE_UID, ts)));

  // Stale session cannot set DELETING
  await assertFails(
    staleAlice.collection("users").doc(ALICE_UID).update({
      accountStatus: "DELETING",
      updatedAt: safePastDate(1000),
    })
  );

  // Recent session transitions to DELETING and writes tombstone
  await assertSucceeds(
    recentAlice.collection("users").doc(ALICE_UID).update({
      accountStatus: "DELETING",
      updatedAt: safePastDate(1000),
    })
  );
  await assertSucceeds(
    recentAlice.collection("deletionTombstones").doc(ALICE_UID).set({
      status: "DELETED",
      schemaVersion: 1,
      createdAt: safePastDate(500),
    })
  );

  // Stale session still cannot delete /users/{uid}, whereas recent session succeeds
  await assertFails(staleAlice.collection("users").doc(ALICE_UID).delete());
  await assertSucceeds(recentAlice.collection("users").doc(ALICE_UID).delete());
});
