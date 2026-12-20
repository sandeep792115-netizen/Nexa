const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE = "alice_uid_001";
const BOB = "bob_uid_002";
const CAROL = "carol_uid_003";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

const pastDate = (ms = 5000) => new Date(Date.now() - ms);
const futureDate = (ms = 60000) => new Date(Date.now() + ms);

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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("publicUsers").doc(ALICE).get());
  await assertFails(db.collection("usernames").doc("alice").get());
  await assertFails(db.collection("users").doc(ALICE).get());
  await assertFails(db.collection("conversations").get());
  await assertFails(db.collection("calls").get());
  await assertFails(
    db.collection("reports").doc("r1").set({
      reporterId: ALICE,
      targetUserId: BOB,
      reason: "spam",
      details: "",
      status: "submitted",
      createdAt: pastDate(),
    })
  );
});

test("Public profile and private profile PII isolation + username uniqueness", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("usernames").doc("alice_dev").set({
      uid: ALICE,
      username: "Alice_Dev",
      usernameLower: "alice_dev",
      displayName: "Alice",
      createdAt: now,
    })
  );

  // Bob cannot hijack Alice's username
  await assertFails(
    bobDb.collection("usernames").doc("alice_dev").set({
      uid: BOB,
      username: "alice_dev",
      usernameLower: "alice_dev",
      displayName: "Bob",
      createdAt: now,
    })
  );

  // Blanket list of usernames denied; direct lookup succeeds
  await assertFails(bobDb.collection("usernames").get());
  await assertSucceeds(bobDb.collection("usernames").doc("alice_dev").get());

  await assertSucceeds(
    aliceDb.collection("publicUsers").doc(ALICE).set({
      uid: ALICE,
      username: "Alice_Dev",
      usernameLower: "alice_dev",
      displayName: "Alice",
      bio: "Hello",
      showOnline: true,
      showLastSeen: true,
      online: true,
      allowUnknownMessages: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Ghost field rejected (no email or role injection on public profile)
  await assertFails(
    aliceDb.collection("publicUsers").doc(ALICE).update({
      email: "leak@example.com",
      updatedAt: pastDate(1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).set({
      uid: ALICE,
      email: "alice@example.com",
      readReceipts: true,
      typingIndicators: true,
      profilePhotoVisibility: "everyone",
      bioVisibility: "everyone",
      aiEnabled: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob can read Alice's public profile by UID, NOT her private PII doc
  await assertSucceeds(bobDb.collection("publicUsers").doc(ALICE).get());
  await assertFails(bobDb.collection("users").doc(ALICE).get());
  await assertFails(bobDb.collection("publicUsers").get());
});

test("Direct conversation, messaging, ordering fields, cross-user denial & edit protections", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();
  const convId = "dm_alice_uid_001_bob_uid_002";
  const members = [ALICE, BOB];
  const now = pastDate(10000);

  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).set({
      type: "direct",
      title: "",
      description: "",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: members,
      adminUids: [ALICE],
      moderatorUids: [],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Filtered query succeeds for member; unfiltered denied
  await assertSucceeds(
    bobDb.collection("conversations").where("memberUids", "array-contains", BOB).get()
  );
  await assertFails(bobDb.collection("conversations").get());

  // Carol cannot read or add herself
  await assertFails(carolDb.collection("conversations").doc(convId).get());
  await assertFails(
    carolDb.collection("conversations").doc(convId).update({
      memberUids: [ALICE, BOB, CAROL],
      updatedAt: pastDate(1000),
    })
  );

  // Alice sends a message
  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").set({
      conversationId: convId,
      senderId: ALICE,
      senderName: "Alice",
      type: "text",
      body: "Hey Bob!",
      forwarded: false,
      edited: false,
      deletedForEveryone: false,
      pinned: false,
      hiddenForUids: [],
      deliveredToUids: [ALICE],
      readByUids: [ALICE],
      reactions: {},
      memberUids: members,
      clientCreatedAtMs: Date.now(),
      clientSeq: 1,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice cannot forge Bob's receipt on message creation
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg-forged-create").set({
      conversationId: convId,
      senderId: ALICE,
      senderName: "Alice",
      type: "text",
      body: "Forged",
      forwarded: false,
      edited: false,
      deletedForEveryone: false,
      pinned: false,
      hiddenForUids: [],
      deliveredToUids: [ALICE, BOB],
      readByUids: [ALICE],
      reactions: {},
      memberUids: members,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Duplicate overwrite of an existing message ID is denied (routes to update rules, edited: false fails)
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").set({
      conversationId: convId,
      senderId: ALICE,
      senderName: "Alice",
      type: "text",
      body: "Duplicate attempt",
      forwarded: false,
      edited: false,
      deletedForEveryone: false,
      pinned: false,
      hiddenForUids: [],
      deliveredToUids: [ALICE],
      readByUids: [ALICE],
      reactions: {},
      memberUids: members,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Future timestamp rejected
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg-future").set({
      conversationId: convId,
      senderId: ALICE,
      senderName: "Alice",
      type: "text",
      body: "Future",
      forwarded: false,
      edited: false,
      deletedForEveryone: false,
      pinned: false,
      hiddenForUids: [],
      deliveredToUids: [ALICE],
      readByUids: [ALICE],
      reactions: {},
      memberUids: members,
      createdAt: futureDate(),
      updatedAt: futureDate(),
    })
  );

  // Bob cannot impersonate Alice or modify Alice's message body
  await assertFails(
    bobDb.collection("conversations").doc(convId).collection("messages").doc("msg-spoof").set({
      conversationId: convId,
      senderId: ALICE,
      senderName: "Alice",
      type: "text",
      body: "Spoofed",
      forwarded: false,
      edited: false,
      deletedForEveryone: false,
      pinned: false,
      hiddenForUids: [],
      deliveredToUids: [],
      readByUids: [],
      reactions: {},
      memberUids: members,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    bobDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").update({
      body: "Tampered",
      edited: true,
      updatedAt: pastDate(1000),
    })
  );

  // Bob CAN mark read receipt and react (separate updates enforced by rules)
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").update({
      readByUids: [ALICE, BOB],
      updatedAt: pastDate(1000),
    })
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").update({
      reactions: { "👍": [BOB] },
      updatedAt: pastDate(950),
    })
  );

  // Bob CANNOT remove Alice's read receipt or forge Carol's delivery receipt
  await assertFails(
    bobDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").update({
      readByUids: [BOB],
      updatedAt: pastDate(900),
    })
  );
  await assertFails(
    bobDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").update({
      deliveredToUids: [ALICE, CAROL],
      updatedAt: pastDate(900),
    })
  );
  // Bob CANNOT tamper with client ordering metadata on update
  await assertFails(
    bobDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").update({
      clientSeq: 999,
      updatedAt: pastDate(900),
    })
  );

  // Alice CAN edit her own message
  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").update({
      body: "Hey Bob, updated!",
      edited: true,
      editedHistory: ["Hey Bob!"],
      editedAt: pastDate(500),
      updatedAt: pastDate(500),
    })
  );

  // Carol cannot list or read messages
  await assertFails(
    carolDb.collection("conversations").doc(convId).collection("messages")
      .where("memberUids", "array-contains", CAROL).get().then(async () => {
        return carolDb.collection("conversations").doc(convId).collection("messages").doc("msg-1").get();
      })
  );
});

test("Private group RBAC: non-admin cannot change roles or self-join; member can leave", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();
  const groupId = "grp_team_1";
  const now = pastDate(10000);

  await assertSucceeds(
    aliceDb.collection("conversations").doc(groupId).set({
      type: "group",
      title: "Core Team",
      description: "Private group",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: [ALICE, BOB],
      adminUids: [ALICE],
      moderatorUids: [],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot promote himself to admin or add Carol
  await assertFails(
    bobDb.collection("conversations").doc(groupId).update({
      adminUids: [ALICE, BOB],
      updatedAt: pastDate(1000),
    })
  );
  await assertFails(
    bobDb.collection("conversations").doc(groupId).update({
      memberUids: [ALICE, BOB, CAROL],
      updatedAt: pastDate(1000),
    })
  );

  // Carol cannot add herself directly to private group
  await assertFails(
    carolDb.collection("conversations").doc(groupId).update({
      memberUids: [ALICE, BOB, CAROL],
      updatedAt: pastDate(1000),
    })
  );

  // Alice creates invite code, Carol creates pending join request
  await assertSucceeds(
    aliceDb.collection("groupInvites").doc("NEXA2026").set({
      conversationId: groupId,
      title: "Core Team",
      createdBy: ALICE,
      adminUids: [ALICE],
      revoked: false,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    carolDb.collection("conversations").doc(groupId).collection("joinRequests").doc(CAROL).set({
      uid: CAROL,
      username: "carol",
      displayName: "Carol",
      inviteCode: "NEXA2026",
      adminUids: [ALICE],
      status: "pending",
      createdAt: now,
      updatedAt: now,
    })
  );
  // Carol cannot self-approve
  await assertFails(
    carolDb.collection("conversations").doc(groupId).collection("joinRequests").doc(CAROL).update({
      status: "approved",
      updatedAt: pastDate(500),
    })
  );
  // Alice approves and adds Carol
  await assertSucceeds(
    aliceDb.collection("conversations").doc(groupId).collection("joinRequests").doc(CAROL).update({
      status: "approved",
      updatedAt: pastDate(500),
    })
  );
  await assertSucceeds(
    aliceDb.collection("conversations").doc(groupId).update({
      memberUids: [ALICE, BOB, CAROL],
      updatedAt: pastDate(400),
    })
  );

  // Bob can leave voluntarily
  await assertSucceeds(
    bobDb.collection("conversations").doc(groupId).update({
      memberUids: [ALICE, CAROL],
      adminUids: [ALICE],
      moderatorUids: [],
      updatedAt: pastDate(200),
    })
  );
});

test("Call signaling transitions and terminal state locking", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const convId = "dm_alice_bob";
  const now = pastDate(10000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("conversations").doc(convId).set({
      type: "direct",
      title: "",
      description: "",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: [ALICE, BOB],
      adminUids: [ALICE],
      moderatorUids: [],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    });
  });

  await assertSucceeds(
    aliceDb.collection("calls").doc("call_1").set({
      conversationId: convId,
      callerId: ALICE,
      callerName: "Alice",
      calleeId: BOB,
      calleeName: "Bob",
      participantUids: [ALICE, BOB],
      callType: "audio",
      status: "ringing",
      durationSeconds: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Caller cannot accept own call
  await assertFails(
    aliceDb.collection("calls").doc("call_1").update({
      status: "signaling_active",
      updatedAt: pastDate(2000),
    })
  );

  // Callee accepts, then ends
  await assertSucceeds(
    bobDb.collection("calls").doc("call_1").update({
      status: "signaling_active",
      updatedAt: pastDate(2000),
    })
  );
  await assertSucceeds(
    aliceDb.collection("calls").doc("call_1").update({
      status: "ended",
      durationSeconds: 12,
      endedAt: pastDate(1000),
      updatedAt: pastDate(1000),
    })
  );

  // Terminal state cannot be reopened
  await assertFails(
    bobDb.collection("calls").doc("call_1").update({
      status: "signaling_active",
      updatedAt: pastDate(500),
    })
  );
});

test("User subcollections (devices, chatPrefs, blocks, bookmarks) isolated to owner", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).collection("blocks").doc(BOB).set({
      blockedUid: BOB,
      blockedUsername: "bob",
      createdAt: now,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).collection("blocks").get());
  await assertFails(bobDb.collection("users").doc(ALICE).collection("blocks").get());
  await assertFails(
    bobDb.collection("users").doc(ALICE).collection("blocks").doc(CAROL).set({
      blockedUid: CAROL,
      blockedUsername: "carol",
      createdAt: now,
    })
  );
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).collection("chatPrefs").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE).collection("devices").get());
});

test("Media messages enforce validated Firebase Storage URLs and size bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const convId = "dm_alice_bob";
  const now = pastDate(5000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("conversations").doc(convId).set({
      type: "direct",
      title: "",
      description: "",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: [ALICE, BOB],
      adminUids: [ALICE],
      moderatorUids: [],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    });
  });

  const baseMsg = {
    conversationId: convId,
    senderId: ALICE,
    senderName: "Alice",
    type: "image",
    body: "Sunset",
    forwarded: false,
    edited: false,
    deletedForEveryone: false,
    pinned: false,
    hiddenForUids: [],
    deliveredToUids: [ALICE],
    readByUids: [ALICE],
    reactions: {},
    memberUids: [ALICE, BOB],
    mediaMimeType: "image/jpeg",
    mediaFileName: "sunset.jpg",
    mediaSizeBytes: 120000,
    createdAt: now,
    updatedAt: now,
  };

  // Valid project Firebase Storage URL passes
  await assertSucceeds(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("img_ok").set({
      ...baseMsg,
      mediaUrl: "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/conversations%2Fdm_alice_bob%2Fmessages%2Falice%2Fimg_ok.jpg?alt=media&token=abc-123",
    })
  );

  // Spoofed external host is rejected
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("img_bad_host").set({
      ...baseMsg,
      mediaUrl: "https://evil.example.com/tracker.jpg",
    })
  );

  // Missing mediaUrl for image type is rejected
  await assertFails(
    aliceDb.collection("conversations").doc(convId).collection("messages").doc("img_missing_url").set(baseMsg)
  );
});

test("WebRTC SDP offer/answer ownership and immutable participant-only ICE candidates", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();
  const convId = "dm_alice_bob";
  const now = pastDate(8000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("conversations").doc(convId).set({
      type: "direct",
      title: "",
      description: "",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: [ALICE, BOB],
      adminUids: [ALICE],
      moderatorUids: [],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    });
  });

  const callRefAlice = aliceDb.collection("calls").doc("rtc_1");
  const callRefBob = bobDb.collection("calls").doc("rtc_1");
  const callRefCarol = carolDb.collection("calls").doc("rtc_1");

  await assertSucceeds(
    callRefAlice.set({
      conversationId: convId,
      callerId: ALICE,
      callerName: "Alice",
      calleeId: BOB,
      calleeName: "Bob",
      participantUids: [ALICE, BOB],
      callType: "video",
      status: "ringing",
      durationSeconds: 0,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Caller publishes offer; callee cannot overwrite offer
  await assertSucceeds(
    callRefAlice.update({
      offerSdp: "v=0\r\no=- 123 2 IN IP4 127.0.0.1\r\n",
      offerType: "offer",
      iceRestartCount: 0,
      offerUpdatedAt: pastDate(4000),
      updatedAt: pastDate(4000),
    })
  );
  await assertFails(
    callRefBob.update({
      offerSdp: "v=0\r\no=- 999 2 IN IP4 127.0.0.1\r\n",
      offerType: "offer",
      updatedAt: pastDate(3500),
    })
  );

  // Callee accepts with answer; caller cannot forge answer
  await assertFails(
    callRefAlice.update({
      answerSdp: "v=0\r\no=- 456 2 IN IP4 127.0.0.1\r\n",
      answerType: "answer",
      updatedAt: pastDate(3000),
    })
  );
  await assertSucceeds(
    callRefBob.update({
      answerSdp: "v=0\r\no=- 456 2 IN IP4 127.0.0.1\r\n",
      answerType: "answer",
      status: "signaling_active",
      answerUpdatedAt: pastDate(3000),
      updatedAt: pastDate(3000),
    })
  );

  // Participants can add immutable ICE candidates; outsider denied
  const cand = {
    senderId: ALICE,
    role: "caller",
    participantUids: [ALICE, BOB],
    sdpMid: "0",
    sdpMLineIndex: 0,
    candidate: "candidate:1 1 udp 2122260223 192.168.1.2 54321 typ host",
    createdAt: pastDate(2000),
  };
  await assertSucceeds(callRefAlice.collection("candidates").doc("c1").set(cand));
  await assertSucceeds(callRefBob.collection("candidates").where("participantUids", "array-contains", BOB).get());
  await assertFails(callRefCarol.collection("candidates").doc("c1").get());
  await assertFails(callRefAlice.collection("candidates").doc("c1").update({ candidate: "tampered" }));
});

test("Public keyBundles enforce ownership, no listing, valid schema, and monotonic rotation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const now = pastDate(5000);
  const fp1 = "a".repeat(64);
  const fp2 = "b".repeat(64);

  const bundle1 = {
    uid: ALICE,
    protocol: "tink-hpke-x25519-ed25519-aes256gcm-v1",
    keyVersion: 1,
    deviceId: "device-alice-1",
    hpkePublicKeyB64: "QUJDREVGR0hJSktMTU5PUFFSU1RVVldYWVo=",
    signingPublicKeyB64: "MTIzNDU2Nzg5MDEyMzQ1Njc4OTAxMjM0NTY=",
    fingerprint: fp1,
    createdAt: now,
    updatedAt: now,
  };

  // Owner can publish; peer can fetch by UID but cannot list or overwrite
  await assertSucceeds(aliceDb.collection("keyBundles").doc(ALICE).set(bundle1));
  await assertSucceeds(bobDb.collection("keyBundles").doc(ALICE).get());
  await assertFails(bobDb.collection("keyBundles").get());
  await assertFails(bobDb.collection("keyBundles").doc(ALICE).set({ ...bundle1, keyVersion: 2, fingerprint: fp2 }));

  // Malformed fingerprint or silent key swap without version bump denied
  await assertFails(aliceDb.collection("keyBundles").doc(ALICE).set({ ...bundle1, fingerprint: "NOT_HEX" }));
  await assertFails(aliceDb.collection("keyBundles").doc(ALICE).set({ ...bundle1, fingerprint: fp2 }));

  // Idempotent republish at same keyVersion and rotation to higher version succeed; downgrade fails
  await assertSucceeds(aliceDb.collection("keyBundles").doc(ALICE).set({ ...bundle1, updatedAt: pastDate(3000) }));
  await assertSucceeds(aliceDb.collection("keyBundles").doc(ALICE).set({ ...bundle1, keyVersion: 2, fingerprint: fp2, updatedAt: pastDate(2000) }));
  await assertFails(aliceDb.collection("keyBundles").doc(ALICE).set({ ...bundle1, keyVersion: 1, fingerprint: fp1, updatedAt: pastDate(1000) }));

  // Only owner can delete
  await assertFails(bobDb.collection("keyBundles").doc(ALICE).delete());
  await assertSucceeds(aliceDb.collection("keyBundles").doc(ALICE).delete());
});

test("PublicUsers username binding, safe HTTPS URLs, and verified private email checks", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE, { email: "alice@example.com", email_verified: true }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const now = pastDate(5000);

  // Unclaimed usernameLower is rejected
  await assertFails(
    aliceDb.collection("publicUsers").doc(ALICE).set({
      uid: ALICE,
      username: "UnclaimedName",
      usernameLower: "unclaimedname",
      displayName: "Alice",
      bio: "",
      showOnline: true,
      showLastSeen: true,
      online: true,
      allowUnknownMessages: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("usernames").doc("alice_ok").set({
      uid: ALICE,
      username: "alice_ok",
      usernameLower: "alice_ok",
      displayName: "Alice",
      createdAt: now,
    })
  );

  // Insecure http:// or @ userinfo in photoUrl rejected
  await assertFails(
    aliceDb.collection("publicUsers").doc(ALICE).set({
      uid: ALICE,
      username: "alice_ok",
      usernameLower: "alice_ok",
      displayName: "Alice",
      bio: "",
      photoUrl: "http://example.com/a.png",
      showOnline: true,
      showLastSeen: true,
      online: true,
      allowUnknownMessages: true,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("publicUsers").doc(ALICE).set({
      uid: ALICE,
      username: "alice_ok",
      usernameLower: "alice_ok",
      displayName: "Alice",
      bio: "",
      photoUrl: "https://trusted.example.com@evil.example.com/a.png",
      showOnline: true,
      showLastSeen: true,
      online: true,
      allowUnknownMessages: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot claim Alice's username on his public profile
  await assertFails(
    bobDb.collection("publicUsers").doc(BOB).set({
      uid: BOB,
      username: "alice_ok",
      usernameLower: "alice_ok",
      displayName: "Bob",
      bio: "",
      showOnline: true,
      showLastSeen: true,
      online: true,
      allowUnknownMessages: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Spoofed email on private profile denied when verified token email differs
  await assertFails(
    aliceDb.collection("users").doc(ALICE).set({
      uid: ALICE,
      email: "victim@example.com",
      readReceipts: true,
      typingIndicators: true,
      profilePhotoVisibility: "everyone",
      bioVisibility: "everyone",
      aiEnabled: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Matching email plus savedBio and safe savedPhotoUrl succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE).set({
      uid: ALICE,
      email: "alice@example.com",
      savedBio: "Hidden bio copy",
      savedPhotoUrl: "https://lh3.googleusercontent.com/a/example=s96-c",
      readReceipts: true,
      typingIndicators: true,
      profilePhotoVisibility: "nobody",
      bioVisibility: "nobody",
      aiEnabled: false,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Conversation creation rejects self-DM, mismatched IDs, blocks, and closed allowUnknownMessages", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();
  const now = pastDate(5000);
  const baseDm = {
    type: "direct",
    title: "",
    description: "",
    disappearingSeconds: 0,
    createdBy: ALICE,
    adminUids: [ALICE],
    moderatorUids: [],
    lastMessageText: "",
    lastMessageSenderId: "",
    createdAt: now,
    updatedAt: now,
  };

  // Self-DM, mismatched deterministic ID, and wrong saved_ ID denied
  await assertFails(aliceDb.collection("conversations").doc(`dm_${ALICE}_${ALICE}`).set({ ...baseDm, memberUids: [ALICE, ALICE] }));
  await assertFails(aliceDb.collection("conversations").doc("dm_wrong_id").set({ ...baseDm, memberUids: [ALICE, BOB] }));
  await assertFails(aliceDb.collection("conversations").doc(`saved_${BOB}`).set({ ...baseDm, type: "saved", memberUids: [ALICE] }));
  await assertSucceeds(aliceDb.collection("conversations").doc(`saved_${ALICE}`).set({ ...baseDm, type: "saved", memberUids: [ALICE] }));

  // Bob disables unknown messages -> Alice cannot create DM
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("publicUsers").doc(BOB).set({
      uid: BOB,
      username: "bob_closed",
      usernameLower: "bob_closed",
      displayName: "Bob",
      bio: "",
      showOnline: false,
      showLastSeen: false,
      online: false,
      allowUnknownMessages: false,
      createdAt: now,
      updatedAt: now,
    });
  });
  await assertFails(aliceDb.collection("conversations").doc(`dm_${ALICE}_${BOB}`).set({ ...baseDm, memberUids: [ALICE, BOB] }));

  // Carol blocks Alice -> Alice cannot create DM with Carol
  await assertSucceeds(
    carolDb.collection("users").doc(CAROL).collection("blocks").doc(ALICE).set({
      blockedUid: ALICE,
      blockedUsername: "alice",
      createdAt: now,
    })
  );
  await assertFails(aliceDb.collection("conversations").doc(`dm_${ALICE}_${CAROL}`).set({ ...baseDm, memberUids: [ALICE, CAROL] }));
});

test("Group/community moderator bounds, leave-without-demoting, and immediate removed-member revocation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();
  const groupId = "grp_sec_1";
  const commId = "comm_sec_1";
  const now = pastDate(8000);

  await assertSucceeds(
    aliceDb.collection("conversations").doc(groupId).set({
      type: "group",
      title: "Security Team",
      description: "",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: [ALICE, BOB, CAROL],
      adminUids: [ALICE],
      moderatorUids: [BOB],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Moderator Bob cannot alter inviteCode or communityId, but can edit title
  await assertFails(bobDb.collection("conversations").doc(groupId).update({ inviteCode: "HIJACKED12345678", updatedAt: pastDate(5000) }));
  await assertFails(bobDb.collection("conversations").doc(groupId).update({ communityId: "comm_evil", updatedAt: pastDate(5000) }));
  await assertSucceeds(bobDb.collection("conversations").doc(groupId).update({ title: "Sec Team", updatedAt: pastDate(5000) }));

  // Leaving member Carol cannot drop moderator Bob from moderatorUids
  await assertFails(
    carolDb.collection("conversations").doc(groupId).update({
      memberUids: [ALICE, BOB],
      adminUids: [ALICE],
      moderatorUids: [],
      updatedAt: pastDate(4500),
    })
  );

  // Same check for communities: leaving member cannot drop another admin
  await assertSucceeds(
    aliceDb.collection("communities").doc(commId).set({
      title: "Nexa Hub",
      description: "",
      createdBy: ALICE,
      adminUids: [ALICE, BOB],
      memberUids: [ALICE, BOB, CAROL],
      groupIds: [],
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    carolDb.collection("communities").doc(commId).update({
      memberUids: [ALICE, BOB],
      adminUids: [ALICE],
      updatedAt: pastDate(4000),
    })
  );

  // Alice sends a message while Carol is still a member, then removes Carol from conversation doc only
  await assertSucceeds(
    aliceDb.collection("conversations").doc(groupId).collection("messages").doc("m_before_kick").set({
      conversationId: groupId,
      senderId: ALICE,
      senderName: "Alice",
      type: "text",
      body: "Secret",
      forwarded: false,
      edited: false,
      deletedForEveryone: false,
      pinned: false,
      hiddenForUids: [],
      deliveredToUids: [ALICE],
      readByUids: [ALICE],
      reactions: {},
      memberUids: [ALICE, BOB, CAROL],
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("conversations").doc(groupId).update({
      memberUids: [ALICE, BOB],
      updatedAt: pastDate(3000),
    })
  );

  // Carol is immediately blocked from reading/listing/updating even before denormalized memberUids is scrubbed
  await assertFails(carolDb.collection("conversations").doc(groupId).collection("messages").doc("m_before_kick").get());
  await assertFails(
    carolDb.collection("conversations").doc(groupId).collection("messages").where("memberUids", "array-contains", CAROL).get()
  );
  await assertFails(
    carolDb.collection("conversations").doc(groupId).collection("messages").doc("m_before_kick").update({
      reactions: { "👍": [CAROL] },
      updatedAt: pastDate(2000),
    })
  );

  // Admin can scrub Carol out of denormalized memberUids
  await assertSucceeds(
    aliceDb.collection("conversations").doc(groupId).collection("messages").doc("m_before_kick").update({
      memberUids: [ALICE, BOB],
      updatedAt: pastDate(1500),
    })
  );
});

test("Message rules enforce E2EE integrity, blocks, RBAC pins/system, reactions, polls, and full delete scrub", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const carolDb = testEnv.authenticatedContext(CAROL).firestore();
  const groupId = "grp_msg_sec";
  const dmId = `dm_${ALICE}_${BOB}`;
  const now = pastDate(10000);
  const fpAlice = "c".repeat(64);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("conversations").doc(groupId).set({
      type: "group",
      title: "Room",
      description: "",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: [ALICE, BOB, CAROL],
      adminUids: [ALICE],
      moderatorUids: [],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    });
    await ctx.firestore().collection("conversations").doc(dmId).set({
      type: "direct",
      title: "",
      description: "",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: [ALICE, BOB],
      adminUids: [ALICE],
      moderatorUids: [],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    });
  });

  const baseGroupMsg = {
    conversationId: groupId,
    senderId: ALICE,
    senderName: "Alice",
    type: "text",
    body: "Hello",
    forwarded: false,
    edited: false,
    deletedForEveryone: false,
    pinned: false,
    hiddenForUids: [],
    deliveredToUids: [ALICE],
    readByUids: [ALICE],
    reactions: {},
    memberUids: [ALICE, BOB, CAROL],
    createdAt: now,
    updatedAt: now,
  };

  const gMsgs = (db) => db.collection("conversations").doc(groupId).collection("messages");

  // Forged initial reaction, forged pin, and non-admin system message denied
  await assertFails(gMsgs(aliceDb).doc("m_bad_react").set({ ...baseGroupMsg, reactions: { "👍": [BOB] } }));
  await assertFails(gMsgs(aliceDb).doc("m_bad_pin").set({ ...baseGroupMsg, pinned: true }));
  await assertFails(
    gMsgs(bobDb).doc("m_bad_sys").set({
      ...baseGroupMsg,
      senderId: BOB,
      senderName: "Bob",
      type: "system",
      deliveredToUids: [BOB],
      readByUids: [BOB],
    })
  );

  // Invalid E2EE (non-empty body or missing signature) denied; valid E2EE passes
  const validE2ee = {
    ...baseGroupMsg,
    body: "",
    e2eeVersion: 1,
    e2eeCiphertext: "Y2lwaGVydGV4dF9wYXlsb2Fk",
    e2eeRecipients: { [ALICE]: "d3JhcF9h", [BOB]: "d3JhcF9i", [CAROL]: "d3JhcF9j" },
    e2eeSignature: "c2lnbmF0dXJl",
    e2eeSenderKeyVersion: 1,
    e2eeSenderFingerprint: fpAlice,
  };
  await assertFails(gMsgs(aliceDb).doc("m_e2ee_leak").set({ ...validE2ee, body: "plaintext leak" }));
  await assertFails(gMsgs(aliceDb).doc("m_e2ee_nosig").set({ ...validE2ee, e2eeSignature: null }));
  await assertSucceeds(gMsgs(aliceDb).doc("m_e2ee_ok").set(validE2ee));

  // Encrypted edit passes; downgrading to plaintext fails
  await assertSucceeds(
    gMsgs(aliceDb).doc("m_e2ee_ok").update({
      body: "",
      edited: true,
      e2eeCiphertext: "dXBkYXRlZF9jaXBoZXJ0ZXh0",
      e2eeSignature: "dXBkYXRlZF9zaWc=",
      editedAt: pastDate(6000),
      updatedAt: pastDate(6000),
    })
  );
  await assertFails(
    gMsgs(aliceDb).doc("m_e2ee_ok").update({
      e2eeVersion: 0,
      body: "downgraded",
      edited: true,
      updatedAt: pastDate(5500),
    })
  );

  // Reaction protections: forging another user, disallowed emoji, removing another user's reaction denied
  await assertFails(gMsgs(bobDb).doc("m_e2ee_ok").update({ reactions: { "👍": [CAROL] }, updatedAt: pastDate(5000) }));
  await assertFails(gMsgs(bobDb).doc("m_e2ee_ok").update({ reactions: { "🤡": [BOB] }, updatedAt: pastDate(5000) }));
  await assertSucceeds(gMsgs(aliceDb).doc("m_e2ee_ok").update({ reactions: { "👍": [ALICE] }, updatedAt: pastDate(4800) }));
  await assertFails(gMsgs(bobDb).doc("m_e2ee_ok").update({ reactions: { "👍": [BOB] }, updatedAt: pastDate(4700) }));
  await assertSucceeds(gMsgs(bobDb).doc("m_e2ee_ok").update({ reactions: { "👍": [ALICE, BOB] }, updatedAt: pastDate(4600) }));
  await assertSucceeds(gMsgs(bobDb).doc("m_e2ee_ok").update({ reactions: { "👍": [ALICE] }, updatedAt: pastDate(4500) }));

  // Non-admin cannot pin in group; admin can
  await assertFails(gMsgs(bobDb).doc("m_e2ee_ok").update({ pinned: true, updatedAt: pastDate(4400) }));
  await assertSucceeds(gMsgs(aliceDb).doc("m_e2ee_ok").update({ pinned: true, updatedAt: pastDate(4300) }));

  // Partial deleteForEveryone leaving e2eeCiphertext or reactions denied; full scrub passes (client uses FieldValue.delete())
  await assertFails(
    gMsgs(aliceDb).doc("m_e2ee_ok").update({
      deletedForEveryone: true,
      body: "",
      updatedAt: pastDate(4000),
    })
  );
  await assertSucceeds(
    gMsgs(aliceDb).doc("m_e2ee_ok").update({
      body: "",
      deletedForEveryone: true,
      pinned: false,
      reactions: {},
      e2eeCiphertext: null,
      e2eeRecipients: null,
      e2eeSignature: null,
      e2eeSenderFingerprint: null,
      updatedAt: pastDate(3800),
    })
  );
  // Editing a deleted message or an image message is denied
  await assertFails(gMsgs(aliceDb).doc("m_e2ee_ok").update({ edited: true, body: "", updatedAt: pastDate(3500) }));
  await assertSucceeds(
    gMsgs(aliceDb).doc("m_img").set({
      ...baseGroupMsg,
      type: "image",
      mediaUrl: "https://firebasestorage.googleapis.com/v0/b/gen-lang-client-0545965077.firebasestorage.app/o/x.jpg?alt=media",
    })
  );
  await assertFails(gMsgs(aliceDb).doc("m_img").update({ edited: true, body: "nope", updatedAt: pastDate(3400) }));

  // Poll voting: forging another user's vote or out-of-range index denied
  await assertSucceeds(
    gMsgs(aliceDb).doc("m_poll").set({
      ...baseGroupMsg,
      type: "poll",
      body: "Lunch?",
      pollQuestion: "Lunch?",
      pollOptions: ["Pizza", "Tacos"],
      pollVotes: {},
    })
  );
  await assertFails(gMsgs(bobDb).doc("m_poll").update({ pollVotes: { [CAROL]: 0 }, updatedAt: pastDate(3200) }));
  await assertFails(gMsgs(bobDb).doc("m_poll").update({ pollVotes: { [BOB]: 5 }, updatedAt: pastDate(3200) }));
  await assertSucceeds(gMsgs(bobDb).doc("m_poll").update({ pollVotes: { [BOB]: 1 }, updatedAt: pastDate(3100) }));

  // Blocked DM messaging is denied
  await assertSucceeds(
    bobDb.collection("users").doc(BOB).collection("blocks").doc(ALICE).set({
      blockedUid: ALICE,
      blockedUsername: "alice",
      createdAt: pastDate(2000),
    })
  );
  await assertFails(
    aliceDb.collection("conversations").doc(dmId).collection("messages").doc("m_blocked").set({
      ...baseGroupMsg,
      conversationId: dmId,
      memberUids: [ALICE, BOB],
      createdAt: pastDate(1000),
      updatedAt: pastDate(1000),
    })
  );
});

test("Calls enforce direct-only conversations, blocks, no endedAt on create/active, zero rejected/cancelled duration, and monotonic iceRestartCount", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const bobDb = testEnv.authenticatedContext(BOB).firestore();
  const groupId = "grp_call_deny";
  const dmId = `dm_${ALICE}_${BOB}`;
  const now = pastDate(10000);

  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("conversations").doc(groupId).set({
      type: "group",
      title: "Group",
      description: "",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: [ALICE, BOB],
      adminUids: [ALICE],
      moderatorUids: [],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    });
    await ctx.firestore().collection("conversations").doc(dmId).set({
      type: "direct",
      title: "",
      description: "",
      disappearingSeconds: 0,
      createdBy: ALICE,
      memberUids: [ALICE, BOB],
      adminUids: [ALICE],
      moderatorUids: [],
      lastMessageText: "",
      lastMessageSenderId: "",
      createdAt: now,
      updatedAt: now,
    });
  });

  const baseCall = {
    conversationId: dmId,
    callerId: ALICE,
    callerName: "Alice",
    calleeId: BOB,
    calleeName: "Bob",
    participantUids: [ALICE, BOB],
    callType: "audio",
    status: "ringing",
    durationSeconds: 0,
    createdAt: now,
    updatedAt: now,
  };

  // Group call and endedAt on create denied
  await assertFails(aliceDb.collection("calls").doc("c_grp").set({ ...baseCall, conversationId: groupId }));
  await assertFails(aliceDb.collection("calls").doc("c_ended").set({ ...baseCall, endedAt: now }));

  await assertSucceeds(aliceDb.collection("calls").doc("c_ok").set(baseCall));
  // iceRestartCount cannot downgrade
  await assertSucceeds(
    aliceDb.collection("calls").doc("c_ok").update({
      offerSdp: "v=0\r\no=- 1 2 IN IP4 127.0.0.1\r\n",
      offerType: "offer",
      iceRestartCount: 1,
      updatedAt: pastDate(5000),
    })
  );
  await assertFails(
    aliceDb.collection("calls").doc("c_ok").update({
      offerSdp: "v=0\r\no=- 2 2 IN IP4 127.0.0.1\r\n",
      offerType: "offer",
      iceRestartCount: 0,
      updatedAt: pastDate(4500),
    })
  );
  // endedAt on signaling_active and non-zero duration on rejected denied
  await assertFails(
    bobDb.collection("calls").doc("c_ok").update({
      status: "signaling_active",
      endedAt: pastDate(4000),
      updatedAt: pastDate(4000),
    })
  );
  await assertFails(
    bobDb.collection("calls").doc("c_ok").update({
      status: "rejected",
      durationSeconds: 5,
      endedAt: pastDate(4000),
      updatedAt: pastDate(4000),
    })
  );
  await assertSucceeds(
    bobDb.collection("calls").doc("c_ok").update({
      status: "rejected",
      durationSeconds: 0,
      endedAt: pastDate(3500),
      updatedAt: pastDate(3500),
    })
  );

  // Blocked caller cannot initiate a call
  await assertSucceeds(
    bobDb.collection("users").doc(BOB).collection("blocks").doc(ALICE).set({
      blockedUid: ALICE,
      blockedUsername: "alice",
      createdAt: pastDate(2000),
    })
  );
  await assertFails(aliceDb.collection("calls").doc("c_blocked").set({ ...baseCall, createdAt: pastDate(1000), updatedAt: pastDate(1000) }));
});

test("Reports reject self-reporting", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE).firestore();
  const now = pastDate(1000);
  await assertFails(
    aliceDb.collection("reports").doc("r_self").set({
      reporterId: ALICE,
      targetUserId: ALICE,
      reason: "spam",
      details: "self",
      status: "submitted",
      createdAt: now,
    })
  );
  await assertSucceeds(
    aliceDb.collection("reports").doc("r_valid").set({
      reporterId: ALICE,
      targetUserId: BOB,
      reason: "spam",
      details: "unsolicited links",
      status: "submitted",
      createdAt: now,
    })
  );
});
