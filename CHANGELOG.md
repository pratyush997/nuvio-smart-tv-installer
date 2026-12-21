# Changelog

All notable changes to this project are listed here. Versions follow [Semantic Versioning](https://semver.org/).

## [1.6.4] - 2026-12-21

### Changed
- The app's author has a new GitHub username, `zprat`. The update check, the **About** links and **Report a problem** now use the new address, `github.com/zprat/nuvio-smart-tv-installer`. Nothing else changes, and older versions still find updates.

## [1.6.3] - 2026-12-21

### Fixed
- Nuvio TV 1.6.2 and newer would not install or update. Every attempt stopped with "Samsung WGT is missing the local Tizen Plugin Web Service contract: PluginService canonical relative plugin-http loader, PluginService fixed port 2711." Since 1.6.2, Nuvio TV keeps its background services in new files (`plugin-service.cjs`, `enginefs-service.cjs`, run through `loader.cjs`), and the app was still checking the old ones. It now checks the new files, as the desktop installer does (#34, #35, #36, #37, #38, #40, #41, #42, #43, #44).
- An install could end with three "Software caused connection abort" errors even though it had worked: the TV closed the connection during the install. The app now connects again and waits for the new version to show up on the TV. When it can't tell, for example on a reinstall of the same version, it says so instead of reporting success. It also no longer retries on a connection that is already closed (#37).
- A TV that had just woken up could fail the app's first request and get the advice to unplug it, while a refresh a few seconds later worked. The app now connects a second time before giving up (#44).

### Changed
- When the TV can't be reached, the activity log now also shows the error itself, not only the advice. Before, "The settings are right, but the TV has not applied them yet" hid it.
- The app download is smaller: 2.5 MB, down from 11.3 MB.

## [1.6.2] - 2026-12-02

### Fixed
- Installing failed with `118, -12` on some TVs (seen on the Samsung F6000F): the TV prints a message before its ID, and the app made the certificate for that message. The app now reads the ID itself and makes a new certificate on the next install. The TV's ID is also hidden in bug reports on those TVs again (#24, #26).
- "Not listed on the TV" after an install that finished: the app stopped reading the TV's app list after half a second of silence, which can cut it short on older TVs. It now waits longer and checks up to 3 times, and the activity says how many apps the TV listed (#22).
- "An automatic Nuvio update is running on the TV" when none was: an install left at the Samsung sign-in kept waiting for up to 5 minutes after the app was closed. Closing the app now ends the sign-in, and the message says whether an automatic update or another install is running (#26).
- Samsung sign-in could end with the browser saying the page "took too long to respond", probably because Android paused the app while the browser was in front. The app now keeps running during the sign-in, with a "Waiting for Samsung sign-in" notification (#25).
- Every install failed with `118012` on some TVs from 2018 (Tizen 4.0): those TVs want the certificate registered on them first, which the app never did. It now gets the registration file from Samsung with the certificate and sends it before each install. A certificate saved earlier is renewed, with the same author key, when such a TV rejects it; that can ask you to sign in again (NuvioMedia/NuvioTVSmart#1817).
- Copying the activity log now hides TV IDs, sign-in tokens and e-mail addresses, as **Report a problem** already did.

### Changed
- The activity log says more when something fails: the time of each line, what the TV's certificate covers, whether the browser came back from the Samsung sign-in, and whether Android paused the app meanwhile. The TV's install progress takes two lines, so it no longer pushes the rest out of a bug report.

## [1.6.1] - 2026-11-19

### Fixed
- **Nuvio Legacy** wouldn't install on some TVs: it said "Connect to the TV first, so the app can pick the right Nuvio Legacy file for it." even when the TV was connected. The app couldn't read the TV's Tizen version, because the command it used returns nothing on newer TVs (seen on Tizen 9). It now asks the TV's connection service directly (the way `sdb capability` does) and falls back to the old command. The TV card shows the Tizen version again, and the install-time Tizen check works.

## [1.6.0] - 2026-11-15

### Added
- **Another app**: a new card under the Nuvio cards installs any Samsung TV app file (`.wgt` or `.tpk`) from the phone. **Choose a file** reads it right away and shows its name, version and size, or says why it can't be used. **Install on TV** runs the same 7 checks as Nuvio, then signs, uploads and installs it. Once it is on the TV: **Open on TV**, **Reinstall** and **Uninstall**. The first time, a notice says the app doesn't check what the file does. A Nuvio TV or Nuvio Legacy file goes to its own card. The picked app is not updated automatically.
- CLI: `inspect <file>` and `install <ip> <file> any`.

### Changed
- The Nuvio TV and Nuvio Legacy cards only accept their own files. Another app's file gets "This file is not Nuvio Legacy. To install another app, use the Another app card."
- Signing and uploading read the file in pieces instead of all at once, so large apps don't run the phone out of memory.

### Fixed
- Package ids, app ids and versions are now checked for every file, not only Nuvio TV's. They go into commands run on the TV, so a file with unusual ones is refused.
- Signing a file that was already signed by someone else left its `signature2.xml` (and later ones) in the package, which the TV would reject. All old signatures are now removed.
- The signed file's name no longer comes from the package, so a crafted version can't point outside the app's work folder.

## [1.5.5] - 2026-11-13

### Added
- **The app updates itself**: tap **Update** on the "new version" banner, in its **What's new** popup or on the notification. The app downloads the new APK, checks it against the SHA-256 GitHub lists, and Android asks you to confirm. The first time, Android also asks to allow installs from this app. If it fails, **Try again** or **Get it on GitHub**.
- **Check that Samsung sign-in works**: a link on the Signing certificate card. It works without a TV: you sign in, then the app asks Samsung for a test certificate (thrown away) to check that Samsung accepts the sign-in. If it works, the sign-in is kept, as after a normal sign-in. If not, the message says whether the sign-in did not finish or Samsung refused it.
- Downloads show how far along they are and how long is left ("12.3 of 44.1 MB · 410 KB/s · about 2 min left"), in every job, not only installs.
- **Show details** in the activity now also lists each network request (address, reply, size, time taken). It never shows sign-in tokens. When a job has nothing extra to show, the button is hidden.

### Changed
- **Automatic updates wait for the TV**: before installing, the app checks that the TV is on. A TV that is off no longer uses up one of the 3 tries; the notification says "the TV was off. It will try again later". With automatic updates on, Nuvio is checked every 3 hours instead of every 12, so a check lands while the TV is on more often.
- Notifications are split into three kinds: **Nuvio updates**, **TV Installer updates** and **Certificate reminders**. Each can be turned off on its own in the phone's settings. The app's own update notification now shows what's new.
- When the Samsung sign-in times out, the message now says "Try again" instead of "Start the install again", since it can also happen outside an install.
- While a Samsung sign-in is saved, the certificate card says who is signed in, explains that no sign-in is needed, and its button reads **Create certificate** instead of **Sign in with Samsung**.
- Before downloading Samsung's certificate files for the first time, the activity says the package is large (about 45 MB) and that this only happens once.

## [1.5.0] - 2026-11-12

### Added
- **Wi-Fi check**: the app now watches the phone's Wi-Fi. When the phone is not on Wi-Fi, the main screen, the install checks and the setup guide (What you need, Developer Mode, Find your TV) show "This phone is not on Wi-Fi" with one button, **Open Wi-Fi settings** (the quick Wi-Fi panel on Android 10 and newer). The guide waits on those steps until the phone is on Wi-Fi. When the phone joins Wi-Fi (or gets a new address), the app checks the TV again, or looks for TVs if none is picked yet.
- **Keep the phone's IP the same**: the Developer Mode step of the setup guide now suggests making the phone's IP address static, so Host IP on the TV never has to be typed again. **Show me how** opens the steps for the phone's Wi-Fi settings in a popup, filled in with this phone's IP address, gateway and prefix length (DNS 1.1.1.1 and 8.8.8.8), each one tap to copy, with **Open Wi-Fi settings**. Reserving the IP on the router's page is offered as an alternative.

### Changed
- The app now says "Host IP" instead of "Host PC IP", since the IP to type there is this phone's. Where the app meant an IP address, it now says "IP" instead of "number" or "address". It says "phone" instead of "device", "Samsung sign-in" everywhere instead of a mix of "login" and "sign-in", and "the desktop Nuvio installer" instead of "the computer installer".

### Fixed
- On mobile data, the phone's mobile address could be taken for a Wi-Fi address, so the app said "On Wi-Fi" and showed the wrong IP to type in Host IP.

## [1.4.0] - 2026-11-11

### Added
- **Nuvio Legacy**: besides **Nuvio TV** (the official app, recommended), the app can install **Nuvio Legacy**, an unofficial native rewrite by a community developer ([iqui27/nuvio-native-legacy](https://github.com/iqui27/nuvio-native-legacy)) that tends to run smoother on older TVs. Each has its own card. The first time you install Legacy, a note says who makes it, that TV Installer downloads it straight from that developer's GitHub releases without checking or testing them, and that it updates itself on the TV. The two apps install side by side; Legacy does not replace Nuvio TV. The app picks the right Legacy file for your TV's Tizen version (native `.tpk` for Tizen 4 and later; the `.wgt` build only when a release has no `.tpk` for your TV) and signs it with the same Samsung certificate, so no new sign-in. Legacy updates itself on the TV, so the app shows it as "Installed" without a version, and automatic updates and notifications stay for Nuvio TV only. You can also install a `.tpk` file you choose.
- **Find my TV**: scans the phone's Wi-Fi for Samsung TVs and lists each one with its name, model and whether it is ready (Developer Mode on, Host PC IP set to this phone). Tap a TV to use it. On first start, a single TV found is selected automatically.
- The app remembers your TV. When the router gives the TV a new IP, the check finds it again on the network and switches to the new address by itself.
- When the phone's IP no longer matches Host PC IP on the TV, "How to fix it" now also suggests reserving the phone's IP in the router, with a link to the router's page, so it does not happen again.
- The certificate card shows how long your TV's certificate is valid. From 30 days before it expires, the card and a notification warn you and explain what it means for Nuvio updates.
- Backups can be protected with a password (certificate card › **Add password**). Protected backups are encrypted (AES-256-GCM) and saved as `nuvio-tizen-certificates.nuviobackup`; importing one asks for the password.
- Before uploading, the app checks the saved certificate. Expired certificates are skipped. If Nuvio is on the TV and the only certificate for it has expired, the app says so and explains the fix (uninstall, then install again) instead of failing on the TV. If the certificate has never installed Nuvio on this TV, the activity log warns that the TV may refuse the update.
- When the TV refuses an update because Nuvio was installed with a different certificate, the app now offers **Import certificate** and **Uninstall from TV** instead of a generic error.
- **Several TVs, one sign-in**: after you sign in with Samsung, certificates for other TVs use the same sign-in for as long as Samsung says it is valid (1 hour if Samsung does not say), even after the app is closed. The sign-in is saved encrypted with a key from the Android Keystore, in a folder Android never backs up. If Samsung no longer accepts it, the app asks you to sign in again. While a sign-in is saved, the certificate card shows "Samsung sign-in saved · expires in …", with **Forget** to delete it right away.
- **Tizen Studio certificates**: if you would rather not sign in with Samsung on the phone, create a Samsung certificate in Tizen Studio's Certificate Manager, then tap **Import** and select both `author.p12` and `distributor.p12`. The app asks for the profile's password and saves the certificate for every TV (DUID) it lists.
- **Update Nuvio automatically** (TV card, off by default): when a new Nuvio version is out, the twice-daily check installs it on the TV by itself, if the TV is on, the phone is on the same Wi-Fi and the TV's certificate is saved. It never opens the Samsung sign-in. You get a notification after each update; if it cannot update, you get the usual "tap to update" notification with the reason.
- **What's new**: the TV card shows the release notes of the Nuvio version you picked (first points, with **Show all** and a link to GitHub). The "new version" notification lists the first changes too. When a new version of this app is out, **What's new** on the banner shows its changes in a popup, with **Download** right there, instead of opening GitHub.
- **Beta versions**: the version menu lists Nuvio pre-releases too, marked "beta". There is no setting: each TV follows what is on it. A TV on a full release is only offered full releases. After you install a beta, that TV is also offered newer betas, plus the full release of its beta when it comes out; installing that full release takes it off betas again. Notifications, one-tap updates and automatic updates follow the same rule, and say "(beta)" for a beta. The TV card shows the beta's full version (such as 1.4.0-beta.2), not just the number the TV reports.
- **Light mode**: the app follows the phone's dark/light setting. The button at the top (left of **Guide**) switches between **Auto**, **Light** and **Dark**; the app remembers your choice. Dark mode text that was too dim is brighter, and the text on blue buttons is easier to read.
- **Type on TV** (TV card): type into the TV's on-screen keyboard from the phone, for searching in Nuvio or filling in sign-in fields. The first time, the TV asks whether to allow TV Installer; choose Allow. This uses the TV's remote control connection, so it works without Developer Mode.
- **Report a problem** (About popup, and on every error): shows a report with the app version, phone, TV and the recent activity log, with TV IDs, tokens and e-mail addresses removed. Check it, then open it as a filled-in GitHub issue or copy it.
- **One certificate for all your TVs**, as Tizen Studio and Apps2Samsung do it: when you add a TV, the app keeps your existing author key and asks Samsung for one distributor certificate that lists all your TVs (up to 10). Nuvio on your other TVs keeps updating, because the author never changes. A new author is only made when there is none yet or it expires within 30 days.
- **Several TVs**: the app keeps a list of your TVs. Each TV is a row at the top of the TV card, with its brand (Samsung or LG) and Nuvio version; tap a row to switch. Tap **+** next to "Your TVs" to set up the next one (the guide opens at the Developer Mode step). Each TV keeps its own address and Nuvio version. Automatic updates and "new version" notifications now cover every TV, one notification per TV; tapping it updates that TV. The bin icon on a row takes that TV off the list after you confirm (its certificate stays on the phone).

### Changed
- **New main screen**: each app (Nuvio TV and Nuvio Legacy) has its own card with what is on the TV, one button, and links for Open on TV, What's new and the version. Reinstall, Uninstall and Choose a file are in the card's **⋯** menu. Only one button is highlighted at a time: Find my TV, Check again, Update Nuvio TV, Open the installed app, or Install Nuvio TV when neither app is on the TV. The TV card is one line (name, status, **Switch**, **+**); the address field shows only when there is no TV or after **Change address**. Type on TV, Certificate & backup and Activity are one tap away at the bottom. The bottom bar only shows progress while something runs.
- **Install checks**: every install or update first checks, one by one: phone on Wi-Fi, TV found, Developer Mode on, Host PC IP is this phone, TV accepts this phone, a file for this TV, and the Samsung sign-in. The TV is asked again every time, so an install never starts on a TV that was turned off. The checks stop at the first problem and show how to fix it, with **Check again**. When all pass, the install starts by itself. The checks and the install run as one job: nothing else can start in between.
- The setup guide uses plainer words and one button per step. The TV step searches for TVs by itself; typing the TV's address is behind a small link. The last step leads with **Sign in with Samsung** and explains why in one line; importing a desktop-installer or Tizen Studio certificate is under **Other ways to set up this TV**.
- The guide now says what happens if the backup file is lost, and that the app finds the TV again when its address changes. The main screen shows a short note when that happens.
- The version menu fits on screen without scrolling: it lists the 5 newest versions (**Older versions** shows the rest) and marks the one you picked with a check.

## [1.3.1] - 2026-11-10

### Added
- **About** popup, opened from the About button at the top of the main screen: version, licence, author (Pratyush), and links to the GitHub repo and to report a problem.

### Changed
- The header now reads "TV Installer · for Nuvio", with compact **Guide** and **About** buttons that fit on phones.
- The setup guide opens the first time the app starts, for everyone (it can be skipped).
- The version tiles show just the version number, so it is no longer cut off on phones.

### Fixed
- The app could close by itself when opened without internet (the update check failed).

## [1.3.0] - 2026-11-10

### Added
- The app tells you when a new version of **TV Installer** itself is out: a banner in the app and a notification, with a direct download.
- Setup guide starts by asking which TV you have (Samsung, or LG: coming soon).
- New setup step, "Sign in with Samsung", explaining in plain words why the TV needs a certificate and what happens during the first install. Users of the desktop installer can import their certificate there.
- Live activity during an install, in plain words, with "Show details" for the technical log.
- App version shown at the bottom of the main screen.
- **Sign in with Samsung** button on the certificate card: create your TV's certificate before installing.

### Changed
- "How to fix it" is now a short reason plus numbered steps, with IP addresses highlighted.
- Install progress and results now appear at the top of the screen instead of below the TV card.

### Fixed
- TV names with quotes showed as `55&quot; Crystal UHD`.
- In an Android emulator (MSI App Player, BlueStacks), the address check told you to type the emulator's 10.0.2.x address on the TV. It now tells you to use your computer's Wi-Fi IP.

## [1.2.0] - 2026-11-10

### Changed
- New name: **TV Installer for Nuvio** ("TV Installer" under the home-screen icon).
- New original app icon (a phone sending to a TV), with a themed icon for Android 13+.
- App colours now match the new icon.

### Removed
- Nuvio's logo and wordmark. The app no longer uses NuvioMedia's artwork.

## [1.1.0] - 2026-11-10

### Added
- Setup guide in the app: five short screens from Developer Mode to the first install. Opens on first launch and from **Setup guide** later.
- Address checks: the app checks the phone's IP, the TV's IP, Developer Mode and Host PC IP, and shows what to fix.
- Automatic certificate backup to the phone's Downloads folder when a certificate is created.
- Notification when a new Nuvio version is out. Tapping it updates the TV.
- "LG TV · coming soon" label.

### Changed
- Restart instructions now say to unplug the TV, wait 5 seconds and plug it back in.
- The TV IP field starts empty instead of using a fixed address.

## [1.0.0] - 2026-11-09

### Added
- First version: install, update, launch and uninstall Nuvio TV on a Samsung Tizen TV from an Android phone.
- Samsung sign-in and certificate creation, Tizen package signing, upload over SDB.
- Import of certificates from the desktop Nuvio TV Installer; certificate backup and restore.

[1.6.4]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.6.4
[1.6.3]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.6.3
[1.6.2]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.6.2
[1.6.1]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.6.1
[1.6.0]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.6.0
[1.5.5]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.5.5
[1.5.0]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.5.0
[1.4.0]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.4.0
[1.3.1]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.3.1
[1.3.0]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.3.0
[1.2.0]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.2.0
[1.1.0]: https://github.com/zprat/nuvio-smart-tv-installer/releases/tag/v1.1.0
