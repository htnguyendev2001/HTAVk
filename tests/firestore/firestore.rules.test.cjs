const fs = require("node:fs");
const path = require("node:path");
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails
} = require("@firebase/rules-unit-testing");
const {
  doc,
  getDoc,
  setDoc,
  updateDoc,
  serverTimestamp,
  collectionGroup,
  where,
  query,
  getDocs
} = require("firebase/firestore");

const PROJECT_ID = "demo-htva-auth";
let testEnv;

const paths = {
  attempt: "HTVAData/student-a/LEARNING_ATTEMPTS/attempt-a",
  answer: "HTVAData/student-a/LEARNING_ATTEMPTS/attempt-a/ANSWERS/q1",
  essay: "HTVAData/student-a/ESSAY_SUBMISSIONS/attempt-a_qEssay",
  legacyEssay: "HTVAData/legacy-device/ESSAY_SUBMISSIONS/legacy-attempt_qEssay",
  teacher: "HTVAData/_SYSTEM/TEACHERS/teacher-active",
  inactiveTeacher: "HTVAData/_SYSTEM/TEACHERS/teacher-disabled"
};

before(async () => {
  const rules = fs.readFileSync(path.resolve(__dirname, "../../firestore.rules"), "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules }
  });
});

beforeEach(async () => {
  await testEnv.clearFirestore();
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await setDoc(doc(db, paths.attempt), {
      attempt_id: "attempt-a",
      owner_uid: "student-a",
      device_id: "device-a",
      exam_id: "exam-a",
      exam_name: "Exam A",
      status: "SUBMITTED",
      grading_status: "PENDING_REVIEW",
      earned_automatic_score: 4,
      maximum_score: 10
    });
    await setDoc(doc(db, paths.answer), {
      question_id: "q1",
      owner_uid: "student-a",
      device_id: "device-a",
      question_type: "MCQ",
      selected_option_id: "option-a"
    });
    await setDoc(doc(db, paths.essay), {
      submission_id: "attempt-a_qEssay",
      attempt_id: "attempt-a",
      owner_uid: "student-a",
      device_id: "device-a",
      exam_id: "exam-a",
      question_id: "qEssay",
      answer_text: "Student essay",
      maximum_score: 6,
      awarded_score: null,
      status: "PENDING_REVIEW",
      graded_at: null,
      teacher_feedback: null
    });
    await setDoc(doc(db, "HTVAData/student-b/LEARNING_ATTEMPTS/attempt-b"), {
      attempt_id: "attempt-b",
      owner_uid: "student-b",
      device_id: "device-b",
      status: "SUBMITTED"
    });
    await setDoc(doc(db, "HTVAData/device-a/LEARNING_ATTEMPTS/owned-legacy-attempt"), {
      attempt_id: "owned-legacy-attempt",
      owner_uid: "student-a",
      device_id: "device-a",
      status: "SUBMITTED"
    });
    await setDoc(doc(db, "HTVAData/legacy-device/LEARNING_ATTEMPTS/legacy-attempt"), {
      attempt_id: "legacy-attempt",
      device_id: "legacy-device",
      status: "SUBMITTED"
    });
    await setDoc(doc(db, paths.legacyEssay), {
      submission_id: "legacy-attempt_qEssay",
      attempt_id: "legacy-attempt",
      device_id: "legacy-device",
      question_id: "qEssay",
      answer_text: "Legacy student essay",
      maximum_score: 4,
      awarded_score: null,
      status: "PENDING_REVIEW",
      graded_at: null,
      teacher_feedback: null
    });
    await setDoc(doc(db, paths.teacher), {
      role: "TEACHER",
      status: "ACTIVE",
      email: "teacher@example.com"
    });
    await setDoc(doc(db, paths.inactiveTeacher), {
      role: "TEACHER",
      status: "DISABLED"
    });
    await setDoc(doc(db, "HTVAData/student-a/STUDY_DAYS/2026-12-01"), {
      owner_uid: "student-a",
      date: "2026-12-01",
      active_seconds: 10800,
      goal_seconds: 10800
    });
    await setDoc(doc(db, "HTVAData/student-b/STUDY_DAYS/2026-12-01"), {
      owner_uid: "student-b",
      date: "2026-12-01",
      active_seconds: 3600,
      goal_seconds: 10800
    });
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

function studentDb(uid) {
  return testEnv.authenticatedContext(uid, {
    firebase: { sign_in_provider: "anonymous" }
  }).firestore();
}

function teacherDb(uid = "teacher-active") {
  return testEnv.authenticatedContext(uid, { email_verified: true }).firestore();
}

describe("HTVA Firestore ownership and teacher authorization", () => {
  it("allows a student to read only their own attempt, answers and essay", async () => {
    const db = studentDb("student-a");
    await assertSucceeds(getDoc(doc(db, paths.attempt)));
    await assertSucceeds(getDoc(doc(db, paths.answer)));
    await assertSucceeds(getDoc(doc(db, paths.essay)));
    await assertFails(getDoc(doc(db, "HTVAData/student-b/LEARNING_ATTEMPTS/attempt-b")));
    await assertSucceeds(getDoc(doc(db, "HTVAData/device-a/LEARNING_ATTEMPTS/owned-legacy-attempt")));
  });

  it("allows an anonymous student to create an in-progress owned attempt but rejects client grading fields", async () => {
    const db = studentDb("student-c");
    const ownAttempt = doc(db, "HTVAData/student-c/LEARNING_ATTEMPTS/attempt-c");
    await assertSucceeds(setDoc(ownAttempt, {
      attempt_id: "attempt-c",
      owner_uid: "student-c",
      device_id: "device-c",
      status: "IN_PROGRESS",
      grading_status: "PENDING_REVIEW"
    }));
    await assertFails(setDoc(doc(db, "HTVAData/student-c/LEARNING_ATTEMPTS/attempt-fake"), {
      attempt_id: "attempt-fake",
      owner_uid: "student-c",
      device_id: "device-c",
      status: "IN_PROGRESS",
      earned_automatic_score: 99
    }));
    await assertFails(setDoc(doc(db, "HTVAData/device-c/LEARNING_ATTEMPTS/attempt-device-path"), {
      attempt_id: "attempt-device-path",
      owner_uid: "student-c",
      device_id: "device-c",
      status: "IN_PROGRESS"
    }));
  });

  it("allows a student to submit an attempt including the auto_submitted field", async () => {
    const db = studentDb("student-c");
    const ownAttempt = doc(db, "HTVAData/student-c/LEARNING_ATTEMPTS/attempt-submit");
    await setDoc(ownAttempt, {
      attempt_id: "attempt-submit",
      owner_uid: "student-c",
      device_id: "device-c",
      status: "IN_PROGRESS",
      grading_status: "NOT_REQUIRED"
    });
    await assertSucceeds(updateDoc(ownAttempt, {
      status: "SUBMITTED",
      submitted_at: serverTimestamp(),
      auto_submitted: false,
      earned_automatic_score: 8,
      correct_count: 8,
      incorrect_count: 1,
      unanswered_count: 1,
      pending_essay_count: 0,
      updated_at: serverTimestamp()
    }));
  });

  it("requires essay submissions to belong to an owned in-progress attempt", async () => {
    const db = studentDb("student-c");
    await setDoc(doc(db, "HTVAData/student-c/LEARNING_ATTEMPTS/attempt-c"), {
      attempt_id: "attempt-c", owner_uid: "student-c", device_id: "device-c", status: "IN_PROGRESS"
    });
    await assertSucceeds(setDoc(doc(db, "HTVAData/student-c/ESSAY_SUBMISSIONS/attempt-c_q1"), {
      submission_id: "attempt-c_q1", attempt_id: "attempt-c", owner_uid: "student-c",
      device_id: "device-c", question_id: "q1", answer_text: "My answer",
      maximum_score: 5, awarded_score: null, status: "PENDING_REVIEW",
      graded_at: null, teacher_feedback: null
    }));
    await assertFails(setDoc(doc(db, "HTVAData/student-c/ESSAY_SUBMISSIONS/orphan_q1"), {
      submission_id: "orphan_q1", attempt_id: "orphan", owner_uid: "student-c",
      device_id: "device-c", question_id: "q1", answer_text: "Orphan answer",
      maximum_score: 5, awarded_score: null, status: "PENDING_REVIEW",
      graded_at: null, teacher_feedback: null
    }));
  });

  it("denies unauthenticated and legacy device-ID-only reads", async () => {
    const anonymousDb = testEnv.unauthenticatedContext().firestore();
    await assertFails(getDoc(doc(anonymousDb, paths.attempt)));
    await assertFails(getDoc(doc(studentDb("student-a"), "HTVAData/legacy-device/LEARNING_ATTEMPTS/legacy-attempt")));
    await assertFails(getDoc(doc(studentDb("student-a"), paths.legacyEssay)));
  });

  it("allows teacher collection-group inbox queries and requires owner filters for student queries", async () => {
    const teacher = teacherDb();
    const teacherQuery = query(collectionGroup(teacher, "LEARNING_ATTEMPTS"), where("status", "==", "SUBMITTED"));
    const teacherResults = await assertSucceeds(getDocs(teacherQuery));
    if (teacherResults.empty) throw new Error("Expected submitted attempts in teacher inbox.");

    const student = studentDb("student-a");
    const ownQuery = query(collectionGroup(student, "LEARNING_ATTEMPTS"), where("owner_uid", "==", "student-a"));
    await assertSucceeds(getDocs(ownQuery));
    await assertFails(getDocs(query(collectionGroup(student, "LEARNING_ATTEMPTS"), where("status", "==", "SUBMITTED"))));
  });

  it("allows active teachers to query study days while students remain owner-scoped", async () => {
    const teacher = teacherDb();
    const teacherQuery = query(collectionGroup(teacher, "STUDY_DAYS"));
    const teacherResults = await assertSucceeds(getDocs(teacherQuery));
    if (teacherResults.size !== 2) throw new Error("Expected study-day records for both students.");

    const student = studentDb("student-a");
    const ownQuery = query(collectionGroup(student, "STUDY_DAYS"), where("owner_uid", "==", "student-a"));
    const ownResults = await assertSucceeds(getDocs(ownQuery));
    if (ownResults.size !== 1) throw new Error("Expected only the student's own study-day record.");
    await assertFails(getDocs(query(collectionGroup(student, "STUDY_DAYS"))));
  });

  it("does not allow students to edit grading fields or self-provision as teachers", async () => {
    const db = studentDb("student-a");
    await assertFails(updateDoc(doc(db, paths.essay), {
      awarded_score: 6,
      status: "GRADED",
      graded_by: "student-a",
      graded_at: serverTimestamp(),
      teacher_feedback: "Fake grade"
    }));
    await assertFails(setDoc(doc(db, "HTVAData/_SYSTEM/TEACHERS/student-a"), {
      role: "TEACHER",
      status: "ACTIVE"
    }));
  });

  it("allows an active teacher to read submissions and grade a pending essay", async () => {
    const db = teacherDb();
    await assertSucceeds(getDoc(doc(db, paths.attempt)));
    await assertSucceeds(getDoc(doc(db, paths.answer)));
    await assertSucceeds(updateDoc(doc(db, paths.essay), {
      awarded_score: 5,
      status: "GRADED",
      graded_by: "teacher-active",
      graded_at: serverTimestamp(),
      teacher_feedback: "Good explanation",
      updated_at: serverTimestamp()
    }));
    await assertSucceeds(setDoc(doc(db, paths.essay + "/GRADING_HISTORY/history-1"), {
      submission_id: "attempt-a_qEssay",
      attempt_id: "attempt-a",
      owner_uid: "student-a",
      awarded_score: 5,
      maximum_score: 6,
      graded_by: "teacher-active",
      graded_at: serverTimestamp(),
      teacher_feedback: "Good explanation"
    }));
  });

  it("denies access to signed-in users without an active teacher registry entry", async () => {
    const db = teacherDb("teacher-disabled");
    await assertFails(getDoc(doc(db, paths.attempt)));
    await assertFails(getDoc(doc(db, paths.essay)));
  });

  it("allows active teachers to grade legacy Firestore submissions without claiming student ownership", async () => {
    const db = teacherDb();
    await assertSucceeds(updateDoc(doc(db, paths.legacyEssay), {
      awarded_score: 3,
      status: "GRADED",
      graded_by: "teacher-active",
      graded_at: serverTimestamp(),
      teacher_feedback: "Reviewed legacy response"
    }));
    await assertSucceeds(setDoc(doc(db, paths.legacyEssay + "/GRADING_HISTORY/history-legacy"), {
      submission_id: "legacy-attempt_qEssay",
      attempt_id: "legacy-attempt",
      owner_uid: null,
      awarded_score: 3,
      maximum_score: 4,
      graded_by: "teacher-active",
      graded_at: serverTimestamp(),
      teacher_feedback: "Reviewed legacy response"
    }));
  });

  it("denies teachers whose Firebase email is not verified", async () => {
    const db = testEnv.authenticatedContext("teacher-active", { email_verified: false }).firestore();
    await assertFails(getDoc(doc(db, paths.attempt)));
  });

  it("does not allow teachers to modify student answer content", async () => {
    const db = teacherDb();
    await assertFails(updateDoc(doc(db, paths.essay), {
      answer_text: "Tampered answer"
    }));
  });
});
