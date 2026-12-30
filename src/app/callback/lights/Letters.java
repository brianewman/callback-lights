package app.callback.lights;

import android.app.Notification;
import android.content.Context;
import android.os.Bundle;
import android.os.Parcelable;
import android.service.notification.StatusBarNotification;
import android.system.*;
import android.util.Log;
import java.io.*;
import java.util.*;
import org.json.*;

/**
 * The messages that wait, for the front screen, if their text is to show there. The phone hands it only the last text of a
 * chat: of three messages that come at once it never sees the first two. They go into a pipe that the helper made, so they
 * are never written to the storage, and nothing of them is kept here. Each time all that wait, "[]" for none.
 */
class Letters {
  static final int CHATS = 8, EACH = 12, LONG = 700, MOST = 48000;
  private static boolean some; // the last time there were some

  /** One has gone. Android tells of it without its messages, so it cannot be seen whether it had any. */
  static void gone(Listener l, StatusBarNotification n) { if (some) send(l, null, n); }

  /** Asks Android what waits, and puts posted in and takes gone out, as its own list may be a moment behind. */
  static void send(Listener l, StatusBarNotification posted, StatusBarNotification gone) {
    File pipe = new File(l.getFilesDir(), "letters");
    try {
      if (!OsConstants.S_ISFIFO(Os.lstat(pipe.getPath()).st_mode)) return; // a file would be kept
    } catch (ErrnoException e) { return; } // no helper, or one from before this
    try {
      String list = wanted(l) ? gather(l, posted, gone) : "[]";
      some = !list.equals("[]");
      byte[] all = list.concat("\n").getBytes("UTF-8");
      FileDescriptor f = Os.open(pipe.getPath(), OsConstants.O_WRONLY | OsConstants.O_NONBLOCK | OsConstants.O_NOFOLLOW, 0);
      try {
        for (int at = 0; at < all.length; ) at += Os.write(f, all, at, all.length - at);
      } finally { Os.close(f); }
    } catch (ErrnoException | IOException | JSONException | RuntimeException e) { Log.w("Lights", "messages for the front screen: " + e.getClass().getSimpleName()); }
  }

  static boolean wanted(Context c) {
    Front f = Front.load(c);
    return f.on && !f.hidden && f.text != 2;
  }

  static boolean has(StatusBarNotification n) { return n.getNotification().extras.getParcelableArray(Notification.EXTRA_MESSAGES) != null; }

  private static String gather(Listener l, StatusBarNotification posted, StatusBarNotification gone) throws JSONException {
    Map<String, StatusBarNotification> all = new HashMap<>();
    StatusBarNotification[] now = l.getActiveNotifications();
    if (now != null) for (StatusBarNotification n : now) all.put(n.getKey(), n);
    if (posted != null) all.put(posted.getKey(), posted);
    if (gone != null) all.remove(gone.getKey());
    List<StatusBarNotification> chats = new ArrayList<>(all.values());
    chats.sort((a, b) -> Long.compare(b.getPostTime(), a.getPostTime()));
    JSONArray out = new JSONArray();
    int size = 0;
    for (StatusBarNotification n : chats) {
      JSONObject chat = out.length() < CHATS && Listener.counts(n, null) ? chat(n) : null;
      if (chat == null || (size += chat.toString().length() * 2) > MOST) continue;
      out.put(chat);
    }
    return out.toString();
  }

  /** {app, name, list: [[when, who, text]]}, the oldest first; null if there is nothing to read in it. */
  private static JSONObject chat(StatusBarNotification n) throws JSONException {
    Bundle x = n.getNotification().extras;
    Parcelable[] messages = x.getParcelableArray(Notification.EXTRA_MESSAGES);
    String name = Listener.name(x);
    if (messages == null || name == null) return null;
    CharSequence self = x.getCharSequence(Notification.EXTRA_SELF_DISPLAY_NAME);
    List<JSONArray> list = new ArrayList<>();
    for (Notification.MessagingStyle.Message m : Notification.MessagingStyle.Message.getMessagesFromBundleArray(messages)) {
      CharSequence who = m.getSender(), text = m.getText();
      if (text == null || who == null || self != null && who.toString().equals(self.toString())) continue; // without a name: one's own answer
      String s = text.toString();
      list.add(new JSONArray().put(m.getTimestamp()).put(who.toString()).put(s.length() > LONG ? s.substring(0, LONG) : s));
    }
    if (list.isEmpty()) return null;
    return new JSONObject().put("app", n.getPackageName()).put("name", name).put("list", new JSONArray(list.subList(Math.max(0, list.size() - EACH), list.size())));
  }
}
