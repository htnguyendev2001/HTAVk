# Firebase Identity & Firestore Security Test Matrix

Run against the Firebase Emulator Suite or a non-production Firebase project before deploying production Rules.

| Actor | Operation | Expected |
|---|---|---|
| Anonymous student A | Read `HTVAData/{uidA}/LEARNING_ATTEMPTS` | Allow |
| Anonymous student A | Read `HTVAData/{uidB}/LEARNING_ATTEMPTS` | Deny |
| Anonymous student A | Create attempt under `uidA` with `owner_uid=uidA` | Allow |
| Anonymous student A | Create attempt under `uidB` | Deny |
| Anonymous student A | Create attempt with mismatched `owner_uid` | Deny |
| Anonymous student A | Update own attempt from `IN_PROGRESS` to `SUBMITTED` | Allow |
| Anonymous student A | Change submitted attempt again | Deny |
| Anonymous student A | Modify answer after attempt is submitted | Deny |
| Anonymous student A | Change essay score or teacher feedback | Deny |
| Anonymous student A | Read own essay grading result | Allow |
| Active teacher | Read collection group `ESSAY_SUBMISSIONS` | Allow |
| Active teacher | Grade pending essay within maximum score | Allow |
| Active teacher | Grade essay above maximum score | Deny |
| Active teacher | Change student answer text | Deny |
| Active teacher | Update teacher registry from app | Deny |
| Signed-out client | Read or write student submissions | Deny |
| Email/password user without active registry | Read teacher inbox | Deny |
| Inactive teacher registry | Read teacher inbox | Deny |

## Client integration checks

- New attempt, answer, and essay submission documents all contain `owner_uid == FirebaseAuth.currentUser.uid`.
- `device_id` remains present as device metadata and is never used in Rules authorization.
- Student app calls `ensureStudentSession()` before creating a new attempt.
- Student history sync reads only the authenticated UID document.
- Teacher app verifies `HTVATeachers/{uid}` before loading the inbox.
- Teacher grading writes only grading fields and server timestamp.
- After grading, App Vk refreshes cloud history and displays essay score and feedback.
- Existing Device ID-keyed records remain untouched and inaccessible to the new student client until a verified migration exists.

## Known limitations to validate

- Anonymous UID is not recoverable after app data is cleared/reinstall unless a future account-linking/recovery flow is implemented.
- Objective scores calculated on the student device are not tamper-proof.
- Rules have not been deployed by this branch; production rollout requires coordinated app versions and explicit deployment.
