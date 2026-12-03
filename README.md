# portfolio-card

Android business card in the style of [inm1nd.vercel.app](https://inm1nd.vercel.app): QR codes (portfolio / LinkedIn / contact),
tap-to-share over NFC, share sheet, CV as a PDF attachment, links. Works offline. Updates itself from this repo's releases.

**Install:** on the phone, open
[releases/latest/download/portfolio-card.apk](https://github.com/InM1nd/portfolio-card/releases/latest/download/portfolio-card.apk),
allow "install unknown apps" for the browser, install. Play Protect may warn once (the app is not from Play) — "Install anyway".

**Update:** push to `main`. CI builds a signed APK as release `v<run number>`. In the app: *Check for updates* → *Install vN*.

## Layout

| Path | What |
|---|---|
| `app/src/main/assets/www/index.html` | the whole card UI (HTML/CSS/JS, fonts bundled) |
| `app/src/main/assets/cv.pdf` | copy of the portfolio CV |
| `app/src/main/java/.../MainActivity.java` | WebView + share, brightness, update download/install |
| `app/src/main/java/.../NdefCardService.java` | NFC: while *Tap to share* is on, the phone answers as a Type 4 NDEF tag carrying the selected tab (link or vCard). Readable by Android phones; iPhones are hit-and-miss with phone-emulated tags. |
| `tools/qr.cjs` | regenerates `qr-*.svg` after a contact change: `npm i qrcode@1.5.4 && node tools/qr.cjs app/src/main/assets/www` |

Content must match `portfolio/src/content/profile.ts` — facts only.

## Signing

Every release is signed with the same key, otherwise Android refuses the update. The key lives only in
GitHub secrets (`KEYSTORE_B64`, `KEYSTORE_PASSWORD`; alias `card`) and in `~/.android-keys/` on the owner's Mac.
**Back up `~/.android-keys/`** — lose it and the next version can only be installed after uninstalling the app.
