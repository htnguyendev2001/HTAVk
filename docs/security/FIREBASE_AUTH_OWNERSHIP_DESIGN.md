# Firebase Authentication & Firestore Ownership Design

Status: UID-scoped student data implementation on `feature/firebase-anonymous-student-security-20261129`.

## Approved decisions

- HTVA Vk and HTVA Ck use the same Firebase project: `nike-fbbd4`.
- HTVA Vk uses Firebase Anonymous Authentication (`firebase-auth:22.3.1`, retained for minSdk 21 compatibility). The learner does not see a login or registration screen.
- HTVA Ck uses Firebase Authentication Email/Password for teachers.
- Firestore is accessed directly by both Android applications.
- Teacher authorization is enforced by a teacher registry document and Firestore Security Rules.
- No custom backend or Cloud Functions are introduced.

## Identity model

Two identifiers are deliberately kept separate:

- `owner_uid`: Firebase Authentication UID. This is the authorization identity and is written by the app from the authenticated Firebase session.
- `device_id`: the existing installation UUID. This is retained for operational grouping and compatibility only. It is not a credential and must never authorize reads.

Anonymous authentication persists a Firebase user across normal app launches. Clearing app data or reinstalling may create a new anonymous UID. No automatic claim of old records is allowed based only on a device ID.

## Compatible Firestore data contract

New student records are UID-scoped. Firebase UID is the document ID for all new student data; Device ID remains metadata only. Previously created Device ID-keyed paths remain untouched and are never reassigned to a different UID.

```
HTVAData/
  {anonymousUid}/
    LEARNING_ATTEMPTS/{attemptId}
      owner_uid
      device_id
      status
      ...
      ANSWERS/{questionId}
        owner_uid
        device_id
        ...
    ESSAY_ATTEMPTS/{attemptId}
      owner_uid
      device_id
      ...
    ESSAY_SUBMISSIONS/{attemptId}_{questionId}
      owner_uid
      device_id
      answer_text
      maximum_score
      awarded_score
      status
      graded_by
      graded_at
      teacher_feedback
      GRADING_HISTORY/{historyId}
  _SYSTEM/
    TEACHERS/{firebaseUid}
      role: TEACHER
      status: ACTIVE | DISABLED
      email
      displayName
```

Every new student-owned document includes `owner_uid == request.auth.uid`. Security Rules validate this against the authenticated anonymous UID. Teacher records are provisioned by a trusted administrator in Firebase Console; mobile clients cannot create or modify them.

## Access policy

### Anonymous student

- Create own attempt, answer and essay submission documents.
- Read only documents whose `owner_uid` equals the current anonymous UID.
- Update own in-progress attempt/answer drafts under field-level restrictions.
- Cannot update grading fields, create teacher records, delete submissions or read another UID's records.

### Active teacher

- Must be signed in with Firebase Authentication.
- Must have `HTVAData/_SYSTEM/TEACHERS/{uid}` with `role == TEACHER` and `status == ACTIVE`.
- Can read submitted attempts, answers and essay submissions across all devices.
- Can update only grading fields on essay submissions and append immutable grading history.
- Cannot change student answers, owner UID, device ID or teacher registry.

### Legacy records

Documents created before Anonymous Authentication do not contain a trusted `owner_uid`. They are not automatically assigned to a new UID and remain unavailable to student client reads, but can be reviewed by authorized teachers. Records created during the transitional anonymous-auth release already contain `owner_uid`; the owner-filtered history query continues to expose those records only to the matching UID even though their old document path used Device ID. No record is copied or claimed based on Device ID alone.

## Teacher registry provisioning

Create a Firebase Authentication Email/Password account for each teacher, then create:

Path: `HTVAData/_SYSTEM/TEACHERS/{firebaseUid}`

Fields:
- `email`: verified teacher email
- `displayName`: teacher display name
- `role`: `TEACHER`
- `status`: `ACTIVE`
- `createdAt`: Firestore server timestamp
- `updatedAt`: Firestore server timestamp

To revoke access, set `status = DISABLED` and disable the Firebase Authentication account. Do not expose teacher provisioning in the mobile client.

## Required Firebase Console actions

1. Enable Authentication > Sign-in method > Anonymous.
2. Enable Authentication > Sign-in method > Email/Password.
3. Register the Android app IDs for both packages in the same Firebase project.
4. Register Play Integrity for App Check and configure the debug provider only for development.
5. Review and deploy `firestore.rules` only after Emulator Suite tests pass.
6. Provision at least one teacher Auth user and matching teacher registry document before teacher inbox testing.

## Validation gates

- Anonymous first launch creates a Firebase UID without a visible login screen.
- App restart reuses the same anonymous UID.
- A second anonymous UID cannot read the first UID's attempt, answer or essay documents even when it knows the device ID/path.
- An unauthenticated client cannot read student data.
- An authenticated user without an active teacher registry document cannot read the teacher inbox or grade.
- An active teacher can read submissions and grade an essay within `0..maximum_score`.
- Teacher cannot modify `answer_text`, `owner_uid` or `device_id`.
- Student cannot modify `awarded_score`, `graded_by`, `graded_at` or `teacher_feedback`.
- Existing legacy documents without `owner_uid` are not exposed to student clients.

## Deployment safety

The repository rules file is not automatically deployed to the Firebase project. Do not deploy production rules until the test matrix above passes in Firebase Emulator Suite. No production data is migrated or deleted by this implementation.

## Trust limitations

- `question_content`, question scores and automatic MCQ scores are supplied by the student client from its cached Google Sheets catalog. They are useful snapshots for teacher review, but are not server-authenticated source-of-truth values.
- Firestore Rules protect cross-student confidentiality and prevent students from writing teacher grading fields. They do not prove that a client-calculated MCQ score or prompt snapshot is genuine.
- Do not describe this design as anti-cheat or use client-calculated scores as authoritative for high-stakes examinations without an independently trusted grading source.
