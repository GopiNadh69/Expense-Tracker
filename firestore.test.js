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

test("Unauthenticated user: cannot read expenses", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("expenses").get());
});

test("Authenticated user: Alice can create valid expense in her collection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const expenseRef = aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp1");
  await assertSucceeds(
    expenseRef.set({
      userId: ALICE_UID,
      amount: 45.50,
      category: "Food & Dining",
      merchant: "Starbucks",
      type: "EXPENSE",
      paymentMethod: "Credit Card",
      source: "MANUAL",
      confidence: 1.0,
      notes: "Morning coffee",
      createdAt: new Date(),
    })
  );
});

test("Cross-user access: Bob cannot read Alice's expenses", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(ALICE_UID).collection("expenses").doc("exp1").set({
      userId: ALICE_UID,
      amount: 45.50,
      category: "Food & Dining",
      merchant: "Starbucks",
      type: "EXPENSE",
      createdAt: new Date(),
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp1").get());
});

test("Cross-user write: Bob cannot write to Alice's expenses", async () => {
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const aliceExpenseRef = bobDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_hack");
  await assertFails(
    aliceExpenseRef.set({
      userId: ALICE_UID,
      amount: 100.0,
      category: "Shopping",
      merchant: "Hacker Store",
      type: "EXPENSE",
      createdAt: new Date(),
    })
  );
});
