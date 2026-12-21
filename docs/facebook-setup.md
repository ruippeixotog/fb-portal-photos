# Facebook setup

FB Photos needs a Meta app of your own to log in with. The app stays in Development mode, so it
needs no review by Meta, but only people with a role on it (you, plus anyone you add as a Tester) can
connect.

Labels below are the ones Meta's developer docs use. Where the live dashboard differs, the closest
matching item is the right one.

## Part A: register as a Meta developer (once per Facebook account)

1. Log in to facebook.com with the account whose photos you want to show.
2. Open https://developers.facebook.com/async/registration
   (or https://developers.facebook.com and click **Get Started**).
3. Click **Next** to accept the Platform Terms and Developer Policies.
4. Enter a phone number and email address and type in the confirmation codes Meta sends to each.
5. Choose the occupation closest to yours and finish.

## Part B: create the app

1. Open https://developers.facebook.com/apps/creation/
2. **App details**: enter an app name (for example `FB Photos`) and your contact email. Click **Next**.
3. **Use cases**: select **Authenticate and request data from users with Facebook Login**.
   Click **Next**.
4. **Business**: select **I don't want to connect a business portfolio yet.** Click **Next**.
5. **Requirements**: this page explains App Review, which only applies when an app goes Live.
   Click **Next**.
6. **Overview**: click **Go to dashboard**. Facebook may ask for your password again.

The app starts in **Development** mode. The toolbar at the top of the dashboard shows the mode and the
**App ID**. Leave it in Development: switching to Live would require App Review for photos.

## Part C: allow access to photos

1. In the left-hand menu, click **Use cases**.
2. Click the Facebook Login use case (**Authenticate and request data from users with Facebook
   Login**) to open its permissions and features.
3. Find **user_photos** (Meta groups it under "Use additional Facebook user data for personalization")
   and click **Add** next to it.
4. Check that **public_profile** is also listed as added. It is by default.

The note that these permissions "require App Review" is about going Live. It doesn't apply in
Development mode.

## Part D: turn on login with a code

FB Photos uses Facebook's device login, where the Portal shows a code that you type on your phone.

1. Still inside the Facebook Login use case, open its **Settings**.
   (Older dashboards: **Products → Facebook Login → Settings**.)
2. Set **Login from Devices** to **Yes**.
3. Click **Save changes** at the bottom of the page.

If this is off, connecting from the Portal fails with Facebook error 3, "Invalid API method".

## Part E: copy the two values FB Photos needs

1. **App ID**: shown in the toolbar at the top of the dashboard, and under
   **App settings → Basic**.
2. **Client token**: **App settings → Advanced**, section **Security**, field **Client token**.
   Meta embeds client tokens in apps and doesn't treat them as secret.
3. Put both in `facebook.properties` at the root of this project:

   ```
   fb.appId=123456789012345
   fb.clientToken=0123456789abcdef0123456789abcdef
   ```

Don't use or share the **App secret** (also under App settings → Basic). FB Photos doesn't need it.

## Part F (optional): let other people connect their accounts

Skip this if only you will use it. Each extra person needs a Facebook account, a free Meta developer
account, and has to accept an invitation. The dashboard refuses to add anyone without a developer
account ("A Facebook Developer Account is required to be added to an app").

1. The other person registers as a Meta developer, logged in to Facebook as themselves (a computer or a
   phone's web browser):
   1. Open https://developers.facebook.com and click **Get Started** (or **Log in**, then **Register**).
   2. Accept Meta's Platform Terms and Developer Policies.
   3. Verify the account when asked, usually with a code sent by SMS to their phone number, and confirm
      their email address.
   4. When asked what describes them best, pick any option (for example **Other**) and finish.
2. In your dashboard's left-hand menu, open **App roles → Roles**.
3. Click **Add People**, choose **Tester**, and enter their name or Facebook username.
   Most apps can have up to 50 Testers.
4. The invited person accepts, logged in as themselves:
   1. Open https://developers.facebook.com/requests/, or
      https://www.facebook.com/settings/?tab=applications (**Settings → Apps and Websites → Requests**).
   2. Find the tester invitation for your Meta app and click **Accept**. Meta asks them to agree to its
      Platform Terms and to confirm they are working on your behalf.

Meta's terms say Testers should be people working with you on the app, so this suits family members
helping you test it, not a public release.

## Part G: connect on the Portal

1. Rebuild and install the app (see the README).
2. On the Portal, open **FB Photos** and tap **Connect Facebook**.
3. On your phone, go to **facebook.com/device** (or scan the QR code) and enter the code shown.
4. Tap **Continue**. On the permissions screen, leave access to **photos** switched on.
5. The Portal moves on by itself and starts loading your photos.
6. Tap **Show photos when idle** so the slideshow becomes the Portal's screensaver.

## If something goes wrong

| What you see | What to check |
| --- | --- |
| "This copy of the app has no Facebook App ID" | `facebook.properties` is missing or empty; rebuild after filling it in. |
| Facebook error 3, "Invalid API method" | Part D: **Login from Devices** isn't set to **Yes** and saved. |
| facebook.com/device won't let someone log in | The person logging in has no role on the app. Use your own account, or Part F. |
| "FB Photos wasn't allowed to see your photos" | Photos was switched off during login, or `user_photos` wasn't added in Part C. |
| Red "Reconnect" banner on the slideshow | The login expired; tap it and repeat Part G steps 2–4. |
