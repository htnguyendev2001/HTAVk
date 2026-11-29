# Firebase Identity & Data Migration — HTAVk / HTACk

Status: implementation baseline on feature branches; not deployed to Firebase.

## Approved decisions

- App Vk uses Firebase Anonymous Authentication automatically and invisibly.
- Anonymous Firebase UID is the security principal.
- Existing Device ID UUID remains a business/device identifier and is not an authorization credential.
- App Ck uses Firebase Authentication Email/Password for teachers and Cloud Firestore directly.
- Teacher accounts are provisioned by an administrator; no public teacher registration.
- No separate backend project is introduced.
- Existing Apps Script and Realtime Database data are retained during migration.

## Canonical student data path

New records use the existing Firestore collection with Firebase UID as the document ID:

```
HTVAData/{anonymousUid}/
  LEARNING_ATTEMPTS/{attemptId}/
    ANSWERS/{questionId}
  ESSAY_ATTEMPTS/{attemptId}
  ESSAY_SUBMISSIONS/{submissionId}

HTVATeachers/{teacherUid}
```

This is a valid Firestore document/collection path and keeps the existing collection/subcollection shape. Firebase UID document IDs are distinct from the existing UUID Device ID document IDs. Every new student-owned document includes immutable `owner_uid` and `device_id`; UID is the security principal, Device ID is metadata only.

Existing records at `HTVAData/{deviceId}/...` remain legacy records. They must not be copied into a UID account based only on a client-provided Device ID. A migration must prove ownership or require an administrator-approved recovery process. Until then, legacy records remain untouched and are not exposed through the new student client rules.

## Teacher registry

Create teacher registry documents manually through Firebase Console or a trusted administrative process:

```
HTVATeachers/{firebaseAuthUid}
  email: string
  display_name: string
  role: "TEACHER"
  status: "ACTIVE"
  created_at: timestamp
  updated_at: timestamp
```

The document ID must exactly equal the Firebase Auth UID. Client-side teacher registration and registry writes are denied.

## Permissions

- Anonymous student: read own root, attempts, answers, essay attempts, and essay submissions; create own attempt data; update own drafts and submit an in-progress attempt.
- Active teacher: read student submissions and update only grading fields on essay submissions.
- Teacher grading fields: `awarded_score`, `status`, `graded_at`, `teacher_feedback`, `graded_by`.
- Neither client can delete submissions.
- Student-calculated automatic scores remain client-originated values and must not be treated as tamper-proof. If high-integrity objective grading is required, trusted server-side grading is needed; this project currently has no backend.

## Anonymous account continuity

Anonymous UID normally persists across app restarts while app data remains. Clearing app data or reinstalling can lose the anonymous credential and therefore the link to prior UID-owned records. Anonymous auth is not account recovery. A recovery/linking policy must be decided before production rollout if cross-installation history continuity is required.

## Deployment and migration checklist

1. Enable Anonymous provider for App Vk and Email/Password provider for App Ck in Firebase Authentication.
2. Add the App Ck Android app to the same Firebase project and place its matching `google-services.json` in `HTACk/app/` (do not commit local-only config).
3. Create teacher registry documents for each approved teacher UID.
4. Deploy Firestore Rules only after both app clients are compatible with the UID-based schema.
5. Create required collection-group indexes for teacher inbox queries after query implementation is finalized.
6. Keep Apps Script and Realtime Database online during the transition; export/verify legacy data before any retirement.
7. Test owner isolation, teacher authorization, grading immutability, reinstall behavior, offline submission, and duplicate retry behavior.

## Current implementation boundary

Rules define the target authorization model. Client code must write UID-keyed documents and include `owner_uid` before these rules are deployed. Do not deploy the Rules while the old Device ID-path client remains the active production build.
