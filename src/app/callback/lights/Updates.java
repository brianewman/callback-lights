package app.callback.lights;

import android.app.*;
import android.content.*;
import android.os.SystemClock;
import android.util.Log;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.regex.*;

/** New versions. Off unless chosen, and then only a look at GitHub, once a day: nothing is sent.
 *  With the notice on it looks while Lights is closed too, when something else has the phone awake anyway. */
class Updates {
  static final String LATEST = "https://github.com/hozemigel/callback-lights/releases/latest";
  /** A line for each version, newest first: "2.2.1! Long links no longer freeze the screen". The ! is for a serious fault that is gone. */
  static final String NEWS = "https://raw.githubusercontent.com/hozemigel/callback-lights/main/docs/news.txt";
  static final Pattern LINE = Pattern.compile("([0-9]+(?:\\.[0-9]+)*)(!?) (.+)");
  static final long HOUR = 3600 * 1000L, DAY = 24 * HOUR;
  static final int ID = 1;

  static volatile boolean checking;
  static volatile long checkStart = -2000;

  static SharedPreferences up(Context c) { return c.getSharedPreferences("updates", Context.MODE_PRIVATE); }
  static boolean on(Context c) { return up(c).getBoolean("on", false); }
  static String latest(Context c) { return up(c).getString("latest", ""); }

  /** A notice when a new version is out: chosen here, and not turned off in Android. */
  static boolean notice(Context c) { return on(c) && up(c).getBoolean("notice", false) && c.getSystemService(NotificationManager.class).areNotificationsEnabled(); }

  static String version(Context c) {
    try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
    catch (android.content.pm.PackageManager.NameNotFoundException e) { return ""; }
  }

  static boolean old(Context c) { return on(c) && Main.newer(latest(c), version(c)); }

  /** Whether that was so long ago. The clock may have been wrong then, so a time to come counts as long ago too. */
  static boolean past(Context c, String what, long time) { long ago = System.currentTimeMillis() - up(c).getLong(what, 0); return ago < 0 || ago >= time; }

  /** While Lights is closed: at most once a day, and once an hour while there is no internet. */
  static void look(Context c) { if (!checking && notice(c) && past(c, "checked", DAY) && past(c, "tried", HOUR)) check(c, null); }

  /** Asks which release is the newest, and what is new if it is newer than this one. done: Lights is open and shows it itself. */
  static void check(Context c, Runnable done) {
    if (!on(c) || checking) return;
    checking = true; checkStart = SystemClock.uptimeMillis();
    up(c).edit().putLong("tried", System.currentTimeMillis()).apply();
    new Thread(() -> {
      try {
        String v = null, news = null;
        try {
          // The latest release sends the browser on to its tag, such as .../tag/v1.9.3: that is all we need.
          HttpURLConnection u = ask(LATEST);
          u.setInstanceFollowRedirects(false); u.setRequestMethod("HEAD");
          String to = u.getHeaderField("Location");
          u.disconnect();
          if (to != null && to.matches(".*/tag/v?[0-9]+(\\.[0-9]+)*")) v = to.substring(to.lastIndexOf('/') + 1).replaceFirst("^v", "");
          if (v != null && Main.newer(v, version(c)) && !up(c).getString("news", "").startsWith(v)) news = read(ask(NEWS));
        } catch (Exception e) { Log.i("Lights", "updates: " + e); }
        SharedPreferences.Editor e = up(c).edit().putBoolean("failed", v == null);
        if (v != null) e.putString("latest", v).putLong("checked", System.currentTimeMillis());
        if (news != null) e.putString("news", news);
        e.apply();
        if (v != null && done == null) tell(c);
      } catch (RuntimeException e) { Log.w("Lights", "updates: " + e); }
      finally { checking = false; }
      if (done != null) done.run();
    }).start();
  }

  static HttpURLConnection ask(String url) throws IOException {
    HttpURLConnection u = (HttpURLConnection) new URL(url).openConnection();
    u.setConnectTimeout(15000); u.setReadTimeout(15000);
    return u;
  }

  /** The newest lines are enough: at most 8000 letters. */
  static String read(HttpURLConnection u) throws IOException {
    try (Reader r = new InputStreamReader(u.getInputStream(), "UTF-8")) {
      char[] b = new char[8000]; int n = 0;
      for (int i; n < b.length && (i = r.read(b, n, b.length - n)) > 0; ) n += i;
      return new String(b, 0, n);
    } finally { u.disconnect(); }
  }

  /** What came after the version than, up to the newest release: version, "!" or nothing, title. */
  static List<String[]> news(Context c, String than) {
    List<String[]> l = new ArrayList<>();
    for (String s : up(c).getString("news", "").split("\n")) {
      Matcher m = LINE.matcher(s.trim());
      if (m.matches() && Main.newer(m.group(1), than) && !Main.newer(m.group(1), latest(c))) l.add(new String[]{m.group(1), m.group(2), m.group(3)});
    }
    return l;
  }

  /** Once for a version, and once a week at most, unless a serious fault is gone. */
  static void tell(Context c) {
    String v = latest(c), mine = version(c), told = up(c).getString("told", "");
    if (!notice(c) || !Main.newer(v, mine) || v.equals(told)) return;
    boolean serious = false;
    for (String[] n : news(c, Main.newer(told, mine) ? told : mine)) serious |= !n[1].isEmpty();
    if (!serious && !past(c, "toldAt", 7 * DAY)) return;
    if (!Lang.code.equals(Lang.chosen(c))) Lang.load(c);
    List<String[]> news = news(c, mine);
    String words = news.isEmpty() || !news.get(0)[0].equals(v) ? Lang.tr("Press to see it in Lights") : news.get(0)[2];
    NotificationManager all = c.getSystemService(NotificationManager.class);
    // Silent: no sound, and neither our own lights nor the front screen count it as news.
    all.createNotificationChannel(new NotificationChannel("updates", Lang.tr("New versions"), NotificationManager.IMPORTANCE_LOW));
    Intent open = new Intent(c, Main.class).putExtra("page", "updates").setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
    all.notify(ID, new Notification.Builder(c, "updates").setSmallIcon(c.getResources().getIdentifier("notice", "drawable", c.getPackageName()))
      .setContentTitle(Lang.tr("Lights {0} is out", v)).setContentText(words).setStyle(new Notification.BigTextStyle().bigText(words))
      .setAutoCancel(true).setContentIntent(PendingIntent.getActivity(c, 0, open, PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT)).build());
    up(c).edit().putString("told", v).putLong("toldAt", System.currentTimeMillis()).apply();
    Log.i("Lights", "told about " + v);
  }

  /** Seen on the Updates page: no notice for it any more. */
  static void seen(Context c) {
    if (old(c) && !latest(c).equals(up(c).getString("told", ""))) up(c).edit().putString("told", latest(c)).apply();
    c.getSystemService(NotificationManager.class).cancel(ID);
  }

  /** The notice goes once that version is here, or when it is not wanted any more. */
  static void tidy(Context c) { if (!notice(c) || !old(c)) c.getSystemService(NotificationManager.class).cancel(ID); }
}
