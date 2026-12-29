# BG Scholar Admin (Android App)

Native Android app in Kotlin + Jetpack Compose for the B.G. Scholar Program admin team.
It uses the same Supabase backend as the website, so data stays in sync.

## What is inside
- Login with the same Admin ID and password as the website panel. Login stays saved until Logout.
- The panel opens by role, like the website:
  - Super Admin: everything below.
  - Attendance Admin: only the assigned centre — mark Present/Absent, present/absent count.
  - OMR Check Admin: answer key status, results, recheck list, manual marks entry.
    OMR photo scan stays on the website panel.
  - School Management Admin: schools, students, commission account.
    School-wise hisaab har school card par: forms filled, fee payment
    received, payment baki, commission total/received/pending. School tap
    = alag full page (4 bade card, School Details / Forms / Fee Payment /
    Commission, students list, commission history) aur bada
    "All Payment Approve" button (rejected form approve nahi, pehle se
    paid nahi badlega, dobara tap par kuch nahi hoga). School page se
    per-student "Payment Received ₹<fee>" aur Paid par Undo (confirm ke
    saath, commission hat jata hai) bhi hai. Students list clearly
    separates Direct forms (direct approved) from School Panel / School
    Referral forms (approval pending until school payment). Version 2.2.
- Offline attendance (v2.0, Attendance Admin): internet na ho to bhi
  "Mark Present" (list tap, roll number, ya gallery QR photo) phone ke
  SharedPreferences queue mein save ho jata hai aur Present count mein turant
  jud jata hai ("Present ✓ Offline"). Screen par "Offline pending sync: N"
  count aur "Sync Now (N)" button hamesha dikhta hai. Internet aane par
  attendance screen dobara khulte hi queue apne aap sync ho jati hai, ya
  Sync Now dabakar haath se bhi kar sakte ho. Galat offline mark par dobara
  tap karne se wo queue se hat jata hai. Centre ki student list ki halki
  copy bhi cache rehti hai (mobile/father name nahi), taaki app band karke
  bina internet kholne par bhi list dikhe. Dhyaan: Chrome se Scan Attendance
  ke liye internet chahiye hi chahiye; offline marking app ki list / roll /
  gallery QR se hoti hai. Sync se pehle app uninstall ya data clear mat karo,
  warna pending queue mit jayegi.
- Super Admin Dashboard: students, centres, answer keys (x/12), results, class-wise counts, quick work tiles.
- Students: class tabs (3-5, 6-8, 9-10, 11-12), search, Add Student, tap a student for full detail.
- Exam Plan: per class exam day (date picker), shift, time, Admit ON/OFF, Result ON/OFF,
  admit/result release dates, Save per class, Release All Admit Cards / Release All Results.
- All Work (grouped like the website menu): Exam Settings summary, Notices (add/on-off),
  Fees (mark Paid), Schools & Commission, Centres (add/edit), Rooms & Seating (add room),
  Admit Card release, Attendance overview, Answer Keys (fill/save), OMR & Recheck,
  Results merit + publish, Admins list. Seat allotment and OMR scan stay on the website.

- v2.2: website ke 2026-12-29 wale school hisaab ka mirror — School Admin
  aur Super Admin dono ko school-wise forms/fee received/payment baki/
  commission (total/received/pending); commission duplicate entry
  (double-tap wali, 15 second ke andar ek hi school/type/amount/note/
  entry-by) ek hi gini jayegi, pending kabhi minus nahi, zyada payment
  par "Extra paid ₹X" alag dikhega; 100 school ke liye search
  (name/ID/mobile/owner), filter chips counts ke saath (All / Pending
  Approval / Pending Fee / Pending Commission / No Forms Yet / Disabled)
  aur sort (default baki wale upar); school tap = alag full page dialog
  nahi, 4 bade card aur "1 form × ₹200 = ₹200 baki" jaisi saaf line;
  per-student Payment Received + Undo; "All Payment Approve" naam har
  jagah; Commission tab easy list (school naam, forms, pending
  commission, tap = school page; payout form app mein nahi hai);
  Exam Settings mein "Last Date for Form Correction" dikhta/set hota hai
  (khaali = correction band).
- v2.1: duplicate room ek hi dikhega (Room 1 / room  1 ek), Admit/Result
  switch website jaisa master niyam (common OFF = sab OFF, category OPEN
  par common ON aur baaki khaali category band), Notice list mein sponsor
  marker ka lamba code nahi dikhega (Notification / Sponsor Banner label).
  Kaam website menu jaise 5 group mein arranged: 1 Preparation, 2 Exam Day,
  3 Result, 4 Money & Schools, 5 More. Har role ko sirf apna panel.

## Build
Needs JDK 17 and Android SDK (platform 34, build-tools 34).

```
export JAVA_HOME=<jdk17>
export ANDROID_HOME=<android-sdk>
./gradlew assembleDebug
```

APK comes at `app/build/outputs/apk/debug/app-debug.apk`.

## Signed release build

Release signing `keystore.properties` se hoti hai (project root mein).
File ho aur uski keystore file maujood ho to:

```
./gradlew assembleRelease
```

APK `app/build/outputs/apk/release/app-release.apk` par aayega, release
key se signed. `keystore.properties` ka format (apni asli values daalo):

```
storeFile=release.keystore
storePassword=<keystore password>
keyAlias=<key alias>
keyPassword=<key password>
```

`storeFile` project root ke hisaab se hai (ya poora absolute path bhi chalega).

Agar `keystore.properties` na ho ya adhuri ho, to build fail nahi hoga —
release APK debug key se sign ho jayega. Debug-signed APK sirf team testing
ke liye hai: Play Store par nahi chalega, aur baad mein release-signed APK
se update bhi nahi hoga (signature alag hone par phone purana app hatane ko
kahega). Final APK hamesha ek hi release key se banao.

### Secrets — kabhi share mat karo

- `keystore.properties`, `*.keystore` aur `*.jks` mein app ki signing key aur
  uske password hain. Ye kabhi GitHub, source zip, WhatsApp ya kisi ko mat bhejo.
  `.gitignore` mein ye pehle se band hain; source zip banate waqt bhi inhe
  bahar rakho.
- Keystore file aur password ka ek safe backup apne paas alag se rakho
  (pen drive / apna private cloud). Key kho gayi to usi signature se app ka
  update kabhi nahi ban payega — sabko purana app hata kar naya lagana padega.

## Install on phone
Copy the APK to the phone, tap it, and allow "Install unknown apps" for the
file manager / browser when Android asks. Then log in with the admin ID.

## Notes
- No admin password is stored in the app.
- v2.0 database lock: login website server `/api/auth/login` se hota hai,
  Bearer token phone mein save rehta hai (logout par mit jata hai), aur
  har database request `/api/db-proxy` se jaati hai — offline attendance
  sync aur Chrome scan handoff bhi isi token se chalte hain. Server proxy
  configured na ho (503) to lock se pehle ke transition ke liye purana
  direct anon tarika chalega; `database-lock-phase1.sql` chalne ke baad
  sirf proxy chalega, isliye lock se pehle v2.0 update + ek baar
  logout-login karke token banana zaroori hai.
- The Supabase anon (public) key is in `Api.kt` sirf usi transition
  fallback ke liye hai; lock ke baad usse database nahi khulega.
- Debug APK team testing ke liye hai; final/Play Store ke liye upar wala signed release build banao.

## School app
`school-app/` folder mein alag **BG Scholar School** app hai (school
panel ka app: Fill Form, My Students, All Payment Approve, Commission,
Result, Helpdesk). Uska build workflow
`.github/workflows/build-school-app.yml` hai aur APK release
`school-v1.0` par `BG-Scholar-School.apk` naam se aata hai. Detail
`school-app/README.md` mein hai.
