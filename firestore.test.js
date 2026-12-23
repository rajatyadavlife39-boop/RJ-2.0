const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated users are denied all reads and writes", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("reminders").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("memories").doc("m1").set({
      userId: ALICE_UID,
      category: "NAAM",
      title: "Name",
      content: "Rajat",
      source: "MANUAL",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner can create and partially update profile, memories, reminders, and messages", async () => {
  const db = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  await assertSucceeds(
    db.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Rajat",
      preferredLanguage: "HINGLISH",
      voiceEnabled: true,
      themeMode: "DARK",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    db.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "HINDI",
      themeMode: "LIGHT",
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    db.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      category: "PASAND",
      title: "Chai",
      content: "Subah adrak wali chai pasand hai",
      source: "AUTO",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    db.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_1").set({
      userId: ALICE_UID,
      title: "Call Mom",
      details: "Evening check-in",
      dueText: "Today 7 PM",
      completed: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    db.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_1").update({
      completed: true,
      updatedAt: updated,
    })
  );

  await assertSucceeds(
    db.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").set({
      userId: ALICE_UID,
      role: "ASSISTANT",
      text: "Namaste! Mausam saaf hai.",
      language: "HINGLISH",
      actionSummary: "Web search done",
      attachmentName: "",
      attachmentType: "",
      webSources: [{ title: "IMD", url: "https://mausam.imd.gov.in" }],
      safetyFlag: false,
      safetyReason: "",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    db.collection("users").doc(ALICE_UID).collection("messages").orderBy("createdAt", "asc").get()
  );
});

test("Cross-user isolation, ghost fields, future timestamps, and immutable mutations fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const future = new Date(Date.now() + 60000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      category: "NAAM",
      title: "User",
      content: "Alice",
      source: "MANUAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").delete());

  // Extra @DocumentId `id` or ghost field denied
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_2").set({
      id: "mem_2",
      userId: ALICE_UID,
      category: "NAAM",
      title: "Ghost",
      content: "Bad",
      source: "MANUAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Future timestamp denied
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_bad").set({
      userId: ALICE_UID,
      title: "Future",
      details: "",
      dueText: "",
      completed: false,
      createdAt: future,
      updatedAt: future,
    })
  );

  // Immutable createdAt mutation denied
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").update({
      createdAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});
