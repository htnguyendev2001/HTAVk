# Firebase setup — HTVA Vk student submissions

Firebase project: `nike-fbbd4`  
Android package: `com.htanh.appvk`

## 1. Android Firebase configuration

The repository includes `app/google-services.json` for HTVA Vk. The Google Services Gradle plugin is applied by `app/build.gradle`; do not replace this file with the HTVA Ck configuration.

HTVA Vk uses Cloud Firestore and Firebase Anonymous Authentication. Anonymous sign-in is automatic and invisible to the learner; there is no login or registration screen.

## 2. Identity and Firestore data model

Two identifiers are kept separate:

- `owner_uid`: Firebase Anonymous Auth UID. This is the security identity.
- `device_id`: existing installation UUID stored in private app preferences. This remains operational metadata only and is never an authorization credential.

New student records are stored under the anonymous UID:

```text
HTVAData/{anonymousUid}/
  LEARNING_ATTEMPTS/{attemptId}
    ANSWERS/{questionId}
  ESSAY_ATTEMPTS/{attemptId}
  ESSAY_SUBMISSIONS/{attemptId_questionId}
    GRADING_HISTORY/{historyId}
```

Every new student-owned document includes `owner_uid` and `device_id`. The Firestore Rules require the document ID for new attempts to equal the authenticated anonymous UID and require `owner_uid` to equal `request.auth.uid`.

### Existing data compatibility

- Existing Device ID-keyed documents are not moved, renamed, or deleted.
- Records written by the transitional anonymous-auth version that already contain a trusted `owner_uid` remain discoverable through owner-filtered history queries for that same UID.
- Older records without `owner_uid` are not automatically assigned to a new anonymous UID. They remain teacher-readable only.
- A cleared app or reinstall may create a new anonymous UID. Anonymous Authentication is not account recovery; do not claim old records based only on Device ID.

## 3. Firestore authorization

The deployed Rules must enforce:

- Anonymous student can read only documents with their own `owner_uid`.
- New attempt creation is allowed only under `HTVAData/{request.auth.uid}`.
- Student can update own in-progress attempt and draft answers only within the permitted field set.
- Student cannot change `awarded_score`, `graded_by`, `graded_at`, or `teacher_feedback`.
- Active teacher can read submitted attempts and answers and can grade pending essay submissions.
- Teacher access requires a verified Email/Password Firebase user and an active Teacher Registry document.
- Neither student nor teacher mobile client can create or modify Teacher Registry records.
- Client deletion of attempts and submissions is denied.

Teacher registry path:

```text
HTVAData/_SYSTEM/TEACHERS/{firebaseTeacherUid}
  role: "TEACHER"
  status: "ACTIVE"
  email
  displayName
  createdAt
  updatedAt
```

An administrator provisions the Firebase Auth account and matching registry document. To revoke access, disable the Auth account and set registry status to `DISABLED`.

## 4. Firebase Console setup

1. Open Firebase Console for project `nike-fbbd4`.
2. In Authentication > Sign-in method, enable **Anonymous** for HTVA Vk.
3. Enable **Email/Password** for HTVA Ck teachers.
4. Create teacher accounts manually; there is no public teacher registration.
5. Create each matching `HTVAData/_SYSTEM/TEACHERS/{uid}` document using the Firebase Auth UID as the document ID.
6. Register App Vk in App Check. Debug builds use the Debug provider; release builds use Play Integrity. Register local debug tokens in Firebase Console and verify valid requests in App Check metrics before enabling enforcement.
7. Run the Firestore Emulator security tests before deploying Rules.

App Check is defense in depth. It does not replace Firebase Authentication or Firestore Rules.

## 5. Submission lifecycle

- A local history record is created when a learning attempt starts.
- The student app creates the cloud attempt under the current anonymous UID.
- Answers and essay drafts are saved under that UID-owned attempt.
- Final submission updates the attempt and essay submissions atomically.
- Local history is retained if a cloud write fails; UI sync state must not claim the cloud copy exists until Firestore acknowledges the write.
- Essay responses use `PENDING_REVIEW`; unanswered essay questions use `NOT_SUBMITTED`.
- App Vk history loads owner-filtered cloud attempts and teacher grading results, including score and feedback.

## 6. Trust limitations and deployment safety

- MCQ scores are calculated on the Android client. They are suitable for learning feedback, not tamper-proof high-stakes grading.
- Anonymous UID may be lost after app data is cleared or the app is reinstalled. A recovery/linking design is a separate future decision.
- The Firestore Rules file in this repository does not deploy itself. Do not deploy production Rules until both apps are compatible with the UID-scoped schema and Emulator Suite tests pass.
- Keep legacy Apps Script and Realtime Database data intact until a separately approved migration plan is completed.
