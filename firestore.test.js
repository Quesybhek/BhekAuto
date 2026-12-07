const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");
const serverTimestamp = () => new Date(Date.now() - 1000);

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validWorkflowPayload(uid) {
  return {
    userId: uid,
    name: "Meeting Notes Summarizer",
    description: "Turns raw meeting transcripts into action items and follow-up emails.",
    category: "Productivity",
    sampleInput: "Alice will send Q4 roadmap by Friday. Bob to review API spec.",
    steps: [
      {
        stepId: "step_1",
        title: "Extract Action Items",
        stepType: "AI_SUMMARIZE",
        promptTemplate: "Extract bulleted action items from:\n{{input}}",
        systemInstruction: "Be concise.",
        configParam: "bullets",
      },
    ],
    runCount: 0,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
  };
}

function validRunPayload(uid, workflowId, status = "completed") {
  return {
    userId: uid,
    workflowId,
    workflowName: "Meeting Notes Summarizer",
    status,
    inputText: "Raw notes...",
    finalOutput: "- Alice: Q4 roadmap by Friday",
    durationMs: 1240,
    stepCount: 1,
    stepResults: [
      {
        stepId: "step_1",
        stepTitle: "Extract Action Items",
        status: "completed",
        output: "- Alice: Q4 roadmap by Friday",
        durationMs: 1240,
      },
    ],
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp(),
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

test("Unauthenticated user: cannot list or read workflows", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/workflows`).get());
  await assertFails(unauthDb.doc(`users/${ALICE_UID}/workflows/wf_1`).get());
});

test("Owner: can create, read, list, update, and delete own workflow", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const wfRef = aliceDb.doc(`users/${ALICE_UID}/workflows/wf_1`);

  await assertSucceeds(wfRef.set(validWorkflowPayload(ALICE_UID)));
  await assertSucceeds(wfRef.get());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/workflows`).get());

  // Action 1: Edit workflow config
  await assertSucceeds(
    wfRef.update({
      name: "Meeting Action Engine",
      updatedAt: serverTimestamp(),
    })
  );

  // Action 2: Record run stats
  await assertSucceeds(
    wfRef.update({
      runCount: 1,
      lastRunStatus: "completed",
      lastRunAt: serverTimestamp(),
      updatedAt: serverTimestamp(),
    })
  );

  await assertSucceeds(wfRef.delete());
});

test("Cross-user isolation: Bob cannot read, write, or delete Alice's workflow", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/workflows/wf_1`).set(validWorkflowPayload(ALICE_UID))
  );

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.doc(`users/${ALICE_UID}/workflows/wf_1`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/workflows`).get());
  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/workflows/wf_1`).update({ name: "Hacked", updatedAt: serverTimestamp() })
  );
  await assertFails(bobDb.doc(`users/${ALICE_UID}/workflows/wf_1`).delete());
});

test("Shadow update & schema validation: rejects ghost fields, invalid category, empty steps, and spoofed userId", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();

  // Ghost field on create
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/workflows/wf_ghost`).set({
      ...validWorkflowPayload(ALICE_UID),
      isAdmin: true,
    })
  );

  // Invalid category
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/workflows/wf_cat`).set({
      ...validWorkflowPayload(ALICE_UID),
      category: "InvalidCat",
    })
  );

  // Empty steps
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/workflows/wf_empty`).set({
      ...validWorkflowPayload(ALICE_UID),
      steps: [],
    })
  );

  // Spoofed userId
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/workflows/wf_spoof`).set(validWorkflowPayload(BOB_UID))
  );

  // Valid create followed by invalid shadow update
  const wfRef = aliceDb.doc(`users/${ALICE_UID}/workflows/wf_valid`);
  await assertSucceeds(wfRef.set(validWorkflowPayload(ALICE_UID)));
  await assertFails(
    wfRef.update({
      name: "Updated",
      isVerified: true,
      updatedAt: serverTimestamp(),
    })
  );
  // Cannot mutate userId
  await assertFails(
    wfRef.update({
      userId: BOB_UID,
      updatedAt: serverTimestamp(),
    })
  );
});

test("WorkflowRun: terminal state locking prevents modifying completed runs", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const runningRef = aliceDb.doc(`users/${ALICE_UID}/runs/run_1`);
  await assertSucceeds(runningRef.set(validRunPayload(ALICE_UID, "wf_1", "running")));

  // Transition running -> completed succeeds
  await assertSucceeds(
    runningRef.update({
      status: "completed",
      finalOutput: "Done!",
      durationMs: 1500,
      updatedAt: serverTimestamp(),
    })
  );

  // Subsequent update after terminal state 'completed' fails
  await assertFails(
    runningRef.update({
      status: "failed",
      finalOutput: "Tampered",
      updatedAt: serverTimestamp(),
    })
  );

  // Owner can delete their own run
  await assertSucceeds(runningRef.delete());
});

test("WorkflowRun: unauthenticated and cross-user access denied", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/runs/run_2`).set(validRunPayload(ALICE_UID, "wf_1", "completed"))
  );

  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/runs`).get());

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.doc(`users/${ALICE_UID}/runs/run_2`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/runs`).get());
});
