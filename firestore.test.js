const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_creator_1";
const BOB_UID = "bob_creator_2";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function makeProfilePayload(uid, ts) {
  return {
    userId: uid,
    instagramHandle: "@aria.creates",
    niche: "Minimalist Home Desk Setup & Productivity",
    targetAudience: "Remote creatives and software engineers ages 22-35",
    brandVoice: "Crisp, practical, energetic",
    contentGoal: "Daily follower growth and saves",
    bioSummary: "Sharing clean desk builds and 30s workflow tips",
    auditSummary: "Strong visual consistency; hook pacing in first 2 seconds can be tightened.",
    contentPillars: ["Desk Tours", "30s Workflow Hacks", "Gear Reviews", "Behind the Scenes"],
    growthOpportunities: ["Open with bold visual contrast", "Add saveable checklist captions"],
    bestPostingTime: "6:30 PM",
    recommendedFormat: "Fast B-Roll + Voiceover",
    createdAt: ts,
    updatedAt: ts,
  };
}

function makeReelPayload(uid, profileId, ts) {
  return {
    userId: uid,
    profileId: profileId,
    scheduledDate: "2026-12-11",
    title: "3 Lighting Tweaks That Instantly Upgrade Your Desk Reels",
    pillar: "Desk Tours",
    formatType: "B-Roll + Teleprompter Voiceover",
    durationSeconds: 26,
    bestPostTime: "6:30 PM",
    audioVibe: "Warm lo-fi beat at 15% volume under crisp voiceover",
    hookLine: "Stop filming your desk under overhead room lights — try this 10-second setup instead.",
    onScreenHookText: "3 Lighting Tweaks for Better Reels",
    voiceScript: "Stop filming under harsh ceiling lights. [PAUSE] Angle one warm key light at 45 degrees...",
    sceneSteps: [
      "0:00-0:03 | Close-up | On-screen: 3 Lighting Tweaks | Turn off ceiling light and flip on desk key light",
      "0:03-0:12 | Over-the-shoulder | On-screen: 45-degree warm key | Show monitor glow and warm lamp contrast",
      "0:12-0:26 | Wide desk reveal | On-screen: Save for your next shoot | Final graded shot + CTA"
    ],
    caption: "Your camera isn't the problem — your overhead light is. Save this 3-step desk lighting setup for tonight's shoot.",
    hashtags: ["#deskinspiration", "#reelscreator", "#filmmakingtips", "#contentstudio"],
    callToAction: "Comment LIGHTS for my exact bulb specs.",
    stage: "READY",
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

test("Unauthenticated users cannot read or write creator_profiles or reel_packs", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = new Date(Date.now() - 1000);

  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("creator_profiles").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("creator_profiles")
      .doc("profile_1")
      .set(makeProfilePayload(ALICE_UID, ts))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("reel_packs").get()
  );
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("reel_packs")
      .doc("reel_1")
      .set(makeReelPayload(ALICE_UID, "profile_1", ts))
  );
});

test("Authenticated owner can list empty and populated subcollections; cross-user access fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = new Date(Date.now() - 2000);

  // Empty collection list must succeed for owner
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("creator_profiles").get()
  );
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reel_packs").get()
  );

  // Create profile & reel as Alice
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("creator_profiles")
      .doc("profile_1")
      .set(makeProfilePayload(ALICE_UID, ts))
  );
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("reel_packs")
      .doc("reel_1")
      .set(makeReelPayload(ALICE_UID, "profile_1", ts))
  );

  // Bob cannot list, get, update, or delete Alice's documents
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("creator_profiles").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("creator_profiles")
      .doc("profile_1")
      .get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("reel_packs").get()
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("reel_packs")
      .doc("reel_1")
      .update({ stage: "POSTED", updatedAt: new Date(Date.now() - 500) })
  );
  await assertFails(
    bobDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("reel_packs")
      .doc("reel_1")
      .delete()
  );
});

test("ReelPack partial updates, stage transitions, and negative security bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);

  const reelRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("reel_packs")
    .doc("reel_1");

  await assertSucceeds(reelRef.set(makeReelPayload(ALICE_UID, "profile_1", created)));

  // Action 1: Stage toggle & reschedule
  await assertSucceeds(
    reelRef.update({
      stage: "POSTED",
      scheduledDate: "2026-12-12",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Action 2: Refine hook and voice script
  await assertSucceeds(
    reelRef.update({
      hookLine: "Delete that overhead light before filming your next Reel.",
      voiceScript: "Delete that overhead light before filming...",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field / shadow update
  await assertFails(
    reelRef.update({
      isVerified: true,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject immutable createdAt or profileId modification
  await assertFails(
    reelRef.update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    reelRef.update({
      profileId: "profile_other",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid stage enum
  await assertFails(
    reelRef.update({
      stage: "ARCHIVED",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject @DocumentId 'id' field in create payload
  const badPayload = makeReelPayload(ALICE_UID, "profile_1", created);
  badPayload.id = "reel_2";
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("reel_packs")
      .doc("reel_2")
      .set(badPayload)
  );

  // Reject future timestamp
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("reel_packs")
      .doc("reel_3")
      .set(makeReelPayload(ALICE_UID, "profile_1", new Date(Date.now() + 60000)))
  );
});
