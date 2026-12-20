# Ramble website

This folder contains a static homepage and a draft privacy policy for Ramble 1.5.2. It includes no APK, backups, feeds, or credentials.

## Before publishing

1. Edit `privacy.html` and replace both instances of `REPLACE_WITH_PUBLIC_SUPPORT_EMAIL` with the public email you want to use.
2. Open `index.html` and follow its privacy link. Check that the policy accurately describes the release you are offering.

## GitHub Pages

1. If your account has no existing GitHub Pages user site, create a **public** repository named exactly `YOUR-USERNAME.github.io`.
2. Upload `index.html`, `privacy.html`, and `style.css` to the root. Do not upload personal backups, signing keys, OAuth credentials, or private RSS links.
3. In repository **Settings → Pages**, choose **Deploy from a branch**, select **main** and **/(root)**, and save.
4. Once Pages gives you a URL, open it in a signed-out window. Test both the homepage and the policy.
5. In Google Auth Platform **Branding → App domain**, use the observed public homepage URL and the URL ending in `/privacy.html`. Follow any additional authorized-domain and ownership requirements shown by Google. If Google requires a verified domain and does not accept the hosted GitHub Pages hostname, connect a custom domain you control to the same site, verify it in Search Console, and use that domain for both URLs.

GitHub Pages: https://docs.github.com/en/pages/quickstart
Google OAuth verification requirements: https://support.google.com/cloud/answer/13464321
