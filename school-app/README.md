# BG Scholar School (Android App)

Native Android app in Kotlin + Jetpack Compose for B.G. Scholar Program
schools. Same Supabase backend and same School ID / password as the
website school panel, so data stays in sync.

## What is inside (v1.0)
- Login with School ID + password (website server login + db-proxy,
  direct fallback only until the database lock). Login stays saved
  until Logout. Closed school account cannot work.
- Home: total forms, panel forms, referral forms, pending commission,
  approval-pending card with payment baki line ("1 form × ₹200 = ₹200
  baki"), referral link copy/share, big menu buttons.
- Fill Form: category first, then only that category's class; photo
  from gallery (app compresses to about 90 KB); DOB is the student
  login password; duplicate check (mobile + DOB + name) with warning;
  registration open/last-date and category fees from settings; roll
  number BG + year + category code + 6 digits; form stays Approval
  Pending (no per-form fee). Receipt with BG ID, 6-digit OMR roll,
  print/PDF and share.
- My Students: total / pending / approved / payment baki cards, fee
  counts, category fees + UPI, search, filter chips (All / Pending /
  Approved / Correction / Payment Baki / Paid), per-student
  "Payment Received ₹<fee> — Approve", and one-click
  "All Payment Approve" (pending + approved-but-unpaid; rejected form
  never approves, already paid never changes, double-tap safe).
  Commission freezes on paid forms exactly like the website.
- Commission: rate per paid form, total / received / pending
  (pending never minus, extra paid shown separately), statement with
  print/PDF and share, entries list. Duplicate double-tap entries
  count once, same rule as website.
- Result: total students, present in exam, average marks, best
  overall rank, merit (Overall Top 15), students with results, and
  my students' marks list. Marks show only for categories whose
  result switch is open (common switch is master).
- Help / Guide: simple guide, helpdesk ticket send, my tickets with
  admin reply.

## Build
Needs JDK 17 and Android SDK (platform 34, build-tools 34).

```
export JAVA_HOME=<jdk17>
export ANDROID_HOME=<android-sdk>
./gradlew assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`.

GitHub Actions workflow `.github/workflows/build-school-app.yml`
(in the admin app repo) builds this folder and publishes
`BG-Scholar-School.apk` on release `school-v1.0`.

## Install on phone
Download the APK link, tap it, allow "Install unknown apps" for the
browser/file manager when Android asks, then log in with the School
ID and password given by the admin.

## Notes
- No school password is stored in the app.
- Debug-signed APK is for school/team testing. Before Play Store or
  final distribution, sign with a release keystore and keep that
  keystore safe separately — never upload it to GitHub.
- The Supabase anon (public) key in `Api.kt` is only the pre-lock
  transition fallback, same as the website; after the database lock
  only the server proxy route works.
