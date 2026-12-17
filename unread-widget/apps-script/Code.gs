/**
 * Work notifications sink for the Unread Glance widget.
 *
 * Bound to a Google Sheet named "Work notifications". The widget POSTs one JSON row per
 * Teams/Outlook notification; this appends it. A shared secret token guards writes.
 *
 * Columns: received_at | app | sender | text | thread_key | row_id
 *
 * Set the token once (Project Settings > Script properties, key TOKEN), or paste it below.
 * Keep it the same as the token in the widget's settings.
 */

// If you prefer, leave this empty and set a Script property named TOKEN instead.
var TOKEN = '';

var HEADERS = ['received_at', 'app', 'sender', 'text', 'thread_key', 'row_id'];

function doPost(e) {
  try {
    var body = JSON.parse(e.postData.contents);
    var expected = TOKEN || PropertiesService.getScriptProperties().getProperty('TOKEN');
    if (!expected || body.token !== expected) {
      return json_({ ok: false, error: 'unauthorized' }, 200);
    }

    var lock = LockService.getScriptLock();
    lock.waitLock(20000);
    try {
      var sheet = SpreadsheetApp.getActiveSpreadsheet().getSheets()[0];
      if (sheet.getLastRow() === 0) sheet.appendRow(HEADERS);

      // Skip a row we've already stored (same row_id), so a retry can't duplicate it.
      var rowId = String(body.row_id || '');
      if (rowId && seen_(sheet, rowId)) return json_({ ok: true, duplicate: true }, 200);

      sheet.appendRow([
        String(body.received_at || ''),
        String(body.app || ''),
        String(body.sender || ''),
        String(body.text || ''),
        String(body.thread_key || ''),
        rowId
      ]);
      return json_({ ok: true }, 200);
    } finally {
      lock.releaseLock();
    }
  } catch (err) {
    return json_({ ok: false, error: String(err) }, 200);
  }
}

// Only scans the row_id column, so even a large sheet stays fast.
function seen_(sheet, rowId) {
  var last = sheet.getLastRow();
  if (last < 2) return false;
  var ids = sheet.getRange(2, HEADERS.indexOf('row_id') + 1, last - 1, 1).getValues();
  for (var i = ids.length - 1; i >= 0; i--) {
    if (String(ids[i][0]) === rowId) return true;
  }
  return false;
}

function json_(obj, code) {
  return ContentService.createTextOutput(JSON.stringify(obj))
    .setMimeType(ContentService.MimeType.JSON);
}
