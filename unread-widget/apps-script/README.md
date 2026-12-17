# Forward work notifications to a Google Sheet

This lets the widget send your **Teams and Outlook** notifications to a Google Sheet you own,
so another assistant can read them for reminders, to-dos and a daily digest. It is **off by
default**. Nothing is ever replied to, marked read, archived or deleted — the widget only reads
notifications and posts them. WhatsApp is never forwarded, and anything whose text contains
"confidential", "restricted" or "internal only" is dropped and never sent.

Set this up only if your employer permits forwarding work notifications off the device.

## 1. Make the sheet

1. Go to <https://sheets.new> and rename the spreadsheet **Work notifications**.

## 2. Add the script

1. In the sheet, **Extensions → Apps Script**.
2. Delete the sample code and paste the contents of [`Code.gs`](Code.gs).
3. **Project Settings** (gear icon) → **Script properties** → **Add script property**:
   key `TOKEN`, value a long random secret. Keep this value; you'll paste the same one into the
   widget. (The widget's **Generate** button makes one you can copy here.)
4. Save.

## 3. Deploy as a web app

1. **Deploy → New deployment** → type **Web app**.
2. **Execute as:** Me. **Who has access:** Anyone.
3. **Deploy**, approve the permissions, and copy the **Web app URL** (ends in `/exec`).

Access is set to "Anyone" because the phone isn't signed in to your Google account. The token in
each request is what actually guards the sheet: requests without the right token are rejected.
Treat the URL and token like a password.

## 4. Point the widget at it

1. Open **Unread Glance → Forward work notifications**.
2. Paste the **Web app URL** and the **token** (same value as the script property).
3. Turn the switch on and tap **Save**, then **Send a test row**.
4. A row should appear in the sheet within a few seconds.

## Columns

`received_at` (ISO 8601, Asia/Kolkata) · `app` · `sender` · `text` · `thread_key` · `row_id`

`row_id` is unique per notification; the script ignores a repeat of the same `row_id`, and the
widget also skips the same app+sender+text within 24 hours, so updates and re-posts don't pile up.
If the phone is offline, rows queue on the phone and send later.

## Updating the script later

After editing `Code.gs`, **Deploy → Manage deployments → Edit → Version: New version → Deploy**.
The URL stays the same.
