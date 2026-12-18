# Melobox: where to keep your music and how to connect the storage

[По-русски](STORAGES.ru.md) · also on the site: <https://melobox.app/storages>

For people trying Melobox: the program for Windows and the app for the phone. The program
uploads your music to the cloud; the phone plays it from there. The cloud is your own: Melobox
has no servers, and your music goes nowhere except the storage you chose.

## 1. Download

- **Windows program:** <https://github.com/cepheil/melobox/releases>, the file
  `melobox-windows-<version>.exe` from the latest release marked *Pre-release*. No installation:
  the program runs from the downloaded file.
  Windows may warn that the program is unknown. Press "More info" → "Run anyway": the beta isn't
  digitally signed yet. You can check the file against the SHA-256 in the release notes.
- **Android app:** the same page, `melobox-full-<version>.apk`.

The program keeps its settings in `%APPDATA%\Melobox`. Keys and tokens there are encrypted so
that only your Windows account can read them.

## 2. Which storage

| Storage | Free | What Melobox sees | Phone |
|---|---|---|---|
| Cloudflare R2 | 10 GB, a card is needed | only your bucket | ✓ |
| Backblaze B2 | 10 GB, no card | only your bucket | ✓ (from 0.5) |
| Yandex Object Storage | a little, needs a Yandex Cloud billing account | only your bucket | ✓ (from 0.5) |
| Yandex Disk | 5 GB | the whole Disk: music already there shows up right away | ✓ (from 0.5) |
| Google Drive | 15 GB (shared with Gmail and Photos) | only the "Melobox" folder it makes itself | ✓ (from 0.5) |

You can connect several storages at once, e.g. R2 and B2: 20 GB for free. The program and the
phone see them as one collection. One storage is the **main** one (★): it keeps the playlists, and
new folders go there by default. You choose where a folder goes on the Upload screen; the program
warns when it won't fit. S3 storages don't tell their size, so they have a "Limit, GB" field (10
by default for R2 and B2). A track that is in two storages shows up once in the Collection, with a
warning: that space is used twice.

The first three are S3-compatible: they need an address, a bucket and a pair of keys — one for
the program (it can write) and another for the phone (read only). Yandex Disk and Google Drive
connect by signing in with your account: no keys.

## 3. S3-compatible storages

In the program: **Storages → "+ Add a storage" → S3 storage**. Fill in the address, bucket,
Access Key ID and Secret and press "Check and save". Under the address the program shows which storage it
recognized and the region it signs for.

### Cloudflare R2

Step by step with pictures: <https://melobox.app/r2>. In short:
1. Sign up at Cloudflare and open R2.
2. Create a bucket.
3. In **Manage API tokens** create two keys: "Object Read & Write" for the program and "Object
   Read only" for the phone.
4. The address is in "Account Details → S3 API"; the Account ID alone works too.

### Backblaze B2

1. Sign up at backblaze.com and choose **B2 Cloud Storage**.
2. **Buckets → Create a Bucket**:
   - the name must be unique across all of B2 and use **only lowercase** letters, digits and
     hyphens: S3 doesn't accept capitals (`melobox-music-u4ddj3r`, not `melobox-music-U4Ddj3R`);
   - Files in Bucket: **Private**;
   - Object Lock: **off**.

   Then open the bucket's **Lifecycle Settings** and choose **Keep only the last version of the
   file**: otherwise B2 keeps old versions of replaced files, and they take space.

   The bucket's card shows the **Endpoint**, e.g. `s3.us-west-004.backblazeb2.com`. The address
   for the program is `https://` + Endpoint.
3. **Application Keys → Add a New Application Key**. Make two keys for this bucket: **Read and
   Write** for the program and **Read Only** for the phone. The program takes the *keyID* and the
   *applicationKey*; B2 shows the latter only once, so save it right away. The Master
   Application Key doesn't work with S3.

### Yandex Object Storage

1. In the Yandex Cloud console connect a billing account and open **Object Storage**.
2. Create a bucket with restricted access.
3. Create a **service account**:
   - for the program, with the role `storage.editor`;
   - for the phone, a separate one with `storage.viewer`.
4. Give each service account a **static access key** (an ID and a secret).
5. The address: `https://storage.yandexcloud.net`.

### Other storages

Any S3-compatible storage works — Wasabi, Hetzner Object Storage, Selectel, Amazon S3: paste its
S3 address. If the program doesn't recognize the address, it signs requests for `us-east-1`.

## 4. Yandex Disk

1. **Storages → "+ Add a storage" → Yandex Disk → "Sign in with Yandex".**
2. The program shows a code and opens Yandex's page. Type the code there and allow access.
3. Done. Audio already on the Disk shows up in the Collection. New uploads go into a folder
   named after the dropped one: `D:\Music\…` → `Music/…` on the Disk.

## 5. Google Drive

1. **Storages → "+ Add a storage" → Google Drive → "Sign in with Google".**
2. Google's page opens in the browser. Pick the account and allow access.
3. The program sees **only** what it uploaded itself; everything goes into the "Melobox" folder
   on the Drive. Music you put on the Drive before is hidden from it: upload it through Melobox.

## 6. The phone

The phone connects only by a QR code from the program, and it only reads: it never changes or
deletes anything in the cloud. One QR connects **the whole collection** — all of your storages at
once. On the phone: **Settings → Cloud → Scan QR** ("Add by QR code" once a cloud is connected).

In the program open **QR for the phone**. There is a card per storage:
- **S3 storage.** Enter a **read-only** key for this bucket (see above). The program checks it
  and remembers it (encrypted), so the next QR doesn't ask for it again.
- **Yandex Disk.** Press "Confirm with Yandex", type the code on Yandex's page and allow access.
  The phone gets separate read-only access for about a year; then make a new QR.
- **Google Drive.** Nothing to do. Google can't give read-only access to the program's folder,
  so the phone gets the program's access. The phone app has nothing that writes or deletes.
  Don't show this QR to others.

Name the collection and press "Show QR". Added a storage? Make a new QR and scan it again: the
phone updates the collection, and the tracks and favorites stay.

**Family access.** You can show your QR to a family member's phone: your music joins their
library next to their own, marked with a coloured letter — the first letter of your
collection's name. They see your playlists too. Their phone never writes to your storages.

To take the phone's access back: "Disconnect" on the collection on the phone, a new read-only key
for the bucket, or the third-party apps section of your Yandex, Google or Microsoft account.

## 7. What to check and what to send

Note what worked and what didn't:
- connecting on the Storages screen, a second storage, "Make main";
- choosing "To" when uploading;
- uploading a small folder and a file over 100 MB;
- pausing and resuming an upload;
- "Collection → Refresh": the tracks became "Cloud and PC", the tags were read;
- making a playlist;
- on the phone: the collection QR, the track list, playback, seeking.

If something fails, send the text of the error or a screenshot and say which storage. **Never
send keys, secrets, tokens or sign-in codes** — to anyone, developers included: they aren't
needed to sort out an error.
