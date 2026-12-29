package app.callback.lights;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.*;

/** What the lights do for one app, and where that is stored. */
class Rule {
  static final String[] MODES = {"Steady", "Blink", "Fade", "Chase", "Bounce"};
  static final String[] TIMES = {"5 s", "15 s", "30 s", "60 s", "Until read"};
  static final String[] SPEEDS = {"Slow", "Normal", "Fast", "Very fast"};
  static final String[] LEVELS = {"Low", "Medium", "High"};
  static final int UNTIL_READ = 4;
  static final int[] SECONDS = {5, 15, 30, 60};
  /** How long an "until read" light goes on blinking, fading or chasing before it just stays lit. */
  static final String[] MOVES = {"10 min", "30 min", "Always"};
  static final long[] MOVE_MS = {10 * 60000, 30 * 60000, Long.MAX_VALUE / 2};

  /** How strong each light is driven at medium, in percent; low is a quarter of it, high as much more as it goes.
   *  At the same drive the blue one is some 25 times as bright as the green one, the others 5 times: these even them out. */
  static final int[] BALANCE = {38, 38, 38, 100, 7};
  static final int[] STEPS = {1, 2, 3, 5, 7, 10, 15, 20, 25, 30, 38, 50, 60, 70, 80, 90, 100};

  static int[] balance(Context c) {
    int[] b = BALANCE.clone();
    String s = prefs(c).getString("balance", null);
    if (s != null) { String[] p = s.split(","); for (int i = 0; i < 5; i++) b[i] = Integer.parseInt(p[i]); }
    return b;
  }

  static void setBalance(Context c, int[] b) {
    if (Arrays.equals(b, BALANCE)) prefs(c).edit().remove("balance").apply();
    else prefs(c).edit().putString("balance", b[0] + "," + b[1] + "," + b[2] + "," + b[3] + "," + b[4]).apply();
  }

  /** Bit 0 is red, bit 4 is blue, in the order the lights sit on the phone. */
  int lamps, mode, time = 1, speed = 1, level = 1, move;
  /** Off keeps the settings but plays nothing. */
  boolean on = true;

  boolean plays() { return on && lamps != 0; }

  /** Chase goes from one light to the next, so it takes two, and Bounce, there and back, three. With fewer they
   *  are not offered; one that was chosen is the next best thing until there are enough again. */
  int modes() { return 3 + Math.max(0, Math.min(2, Integer.bitCount(lamps) - 1)); }
  int mode() { return mode < modes() ? mode : modes() == 4 ? 3 : 0; }

  /** Nobody could tell the two apart. */
  boolean looks(Rule r) { return lamps == r.lamps && mode() == r.mode() && level == r.level && (mode() == 0 || speed == r.speed); }

  boolean has(int lamp) { return (lamps >> lamp & 1) == 1; }

  static SharedPreferences prefs(Context c) { return c.getSharedPreferences("lights", 0); }

  static boolean own(Context c, String pkg) { return pkg.equals("com.whatsapp") || pkg.startsWith("@") || prefs(c).contains("r:" + pkg); }

  /** The user's own say on the list: true shown, false removed, null never said. */
  static Boolean listed(Context c, String pkg) {
    return prefs(c).contains("l:" + pkg) ? (Boolean) prefs(c).getBoolean("l:" + pkg, true) : null;
  }

  static void list(Context c, String pkg, boolean on) { if (!on) except(c, pkg, false); prefs(c).edit().putBoolean("l:" + pkg, on).apply(); Front.changed(c); }

  // A person or group in one app has a rule of their own, under "package/chat". Package names have no slash.

  static String person(String pkg, String id) { return pkg + "/" + id; }

  static boolean isPerson(String key) { return key.indexOf('/') > 0; }

  static String app(String key) { return isPerson(key) ? key.substring(0, key.indexOf('/')) : key; }

  /** Everyone in this app with a rule of their own: key, name. */
  static List<String[]> people(Context c, String pkg) {
    List<String[]> l = new ArrayList<>();
    for (Map.Entry<String, ?> e : prefs(c).getAll().entrySet())
      if (e.getKey().startsWith("n:" + pkg + "/")) l.add(new String[]{e.getKey().substring(2), (String) e.getValue()});
    l.sort((x, y) -> x[1].compareToIgnoreCase(y[1]));
    return l;
  }

  /** The rule for this chat, or null. Goes by the chat's id; by name only where the app gave no id. */
  static String find(Context c, String pkg, String id, String name) {
    String byName = null;
    for (String[] p : people(c, pkg)) {
      String had = p[0].substring(pkg.length() + 1);
      if (id != null && had.equals(id)) {
        if (!p[1].equals(name)) addPerson(c, p[0], name); // renamed, or a number that is now a contact
        return p[0];
      }
      if (p[1].equals(name) && (id == null || had.equals(name))) byName = p[0];
    }
    return byName;
  }

  static void addPerson(Context c, String key, String name) { prefs(c).edit().putString("n:" + key, name).apply(); }

  static void removePerson(Context c, String key) { prefs(c).edit().remove("n:" + key).remove("r:" + key).apply(); Front.changed(c); }

  static Rule load(Context c, String pkg) {
    Rule r = new Rule();
    switch (pkg) {
      case "com.whatsapp": r.lamps = 8; r.mode = 1; break;
      case Events.CALL: r.lamps = 31; r.mode = 3; r.time = UNTIL_READ; r.speed = 2; break;
      case Events.MISSED: r.lamps = 1; r.mode = 1; r.time = UNTIL_READ; r.speed = 0; break;
      case Events.LOW: r.lamps = 2; r.mode = 1; break;
      case Events.SMS: r.lamps = 16; r.mode = 1; break;
      case Events.CHARGE: r.lamps = 1; r.mode = 2; r.time = UNTIL_READ; r.speed = 0; r.level = 0; break;
      case Events.FULL: r.lamps = 8; r.time = UNTIL_READ; r.level = 0; break;
    }
    String s = prefs(c).getString("r:" + pkg, null);
    if (s != null) {
      String[] p = s.split(",");
      r.lamps = Integer.parseInt(p[0]); r.mode = Integer.parseInt(p[1]); r.time = Integer.parseInt(p[2]);
      r.speed = Integer.parseInt(p[3]); r.level = Integer.parseInt(p[4]);
      r.on = p.length < 6 || p[5].equals("1");
      r.move = p.length < 7 ? 0 : Integer.parseInt(p[6]);
    }
    return r;
  }

  void save(Context c, String pkg) {
    prefs(c).edit().putString("r:" + pkg, lamps + "," + mode + "," + time + "," + speed + "," + level + "," + (on ? 1 : 0) + "," + move).apply();
    Front.changed(c);
  }

  static String time(int t, String pkg) {
    pkg = app(pkg);
    if (t != UNTIL_READ) return TIMES[t];
    if (pkg.equals(Events.LOW)) return "10 min";
    return Lang.tr(pkg.equals(Events.CALL) ? "While ringing" : pkg.equals(Events.CHARGE) || pkg.equals(Events.FULL) ? "All the time" : TIMES[t]);
  }

  /** Is there a choice how long it moves: only for what moves and waits to be read. */
  boolean canMove(String pkg) {
    pkg = app(pkg);
    return time == UNTIL_READ && mode() != 0 && !pkg.equals(Events.CALL) && !pkg.equals(Events.CHARGE) && !pkg.equals(Events.FULL) && !pkg.equals(Events.LOW);
  }

  String summary(String pkg) { return !on ? Lang.tr("Off") : lamps == 0 ? Lang.tr("No lights") : Lang.tr(MODES[mode()]) + ", " + time(time, pkg).toLowerCase(); }

  /** How long one step takes, in ms. */
  int pace() { return new int[]{900, 500, 220, 120}[speed]; }

  /** The number keys go with the lights on the shut phone. */
  static boolean keys(Context c) { return prefs(c).getBoolean("keys", false); }
  static void setKeys(Context c, boolean on) { prefs(c).edit().putBoolean("keys", on).apply(); }

  /** How bright a light is at this moment, 0 to 1. */
  float glow(int lamp, long t) {
    if (!has(lamp)) return 0;
    int p = pace(), mode = mode();
    if (mode == 1) return t / p % 2 == 0 ? 1 : 0;
    if (mode == 2) return (float) (1 - Math.cos(Math.PI * t / p)) / 2;
    if (mode == 3) {
      int before = Integer.bitCount(lamps & ((1 << lamp) - 1));
      return t / p % Integer.bitCount(lamps) == before ? 1 : 0;
    }
    if (mode == 4) {    // there and back, with a tail that fades behind it
      int at = Integer.bitCount(lamps & ((1 << lamp) - 1)), round = 2 * (Integer.bitCount(lamps) - 1);
      float s = (float) (t % ((long) p * round)) / p, since = Math.min((s - at + round) % round, (s + at) % round);
      float left = Math.max(0, Math.min(1, 1 - (since - 1) / 1.5f));
      return left * left;
    }
    return 1;
  }

  /** Quiet hours for the front screen, as "23-7"; empty when off. */
  static String quiet(Context c) {
    SharedPreferences p = prefs(c);
    int from = p.getInt("from", 23), to = p.getInt("to", 7);
    return !p.getBoolean("quiet", true) || from == to ? "" : from + "-" + to;
  }

  /** Apps that light up in quiet hours too, as they were added; calls, missed calls and SMS can be among them. */
  static List<String> excepted(Context c) {
    String s = prefs(c).getString("except", "");
    return new ArrayList<>(s.isEmpty() ? Collections.emptyList() : Arrays.asList(s.split(" ")));
  }

  static void except(Context c, String pkg, boolean on) {
    List<String> l = excepted(c);
    if (l.contains(pkg) == on) return;
    if (on) l.add(pkg); else l.remove(pkg);
    prefs(c).edit().putString("except", String.join(" ", l)).apply();
    Front.changed(c);
  }

  /** The same for what is playing: a notification's key has the app in it, an event is one itself. */
  static long untilQuiet(Context c, String key) {
    String[] k = key.split("\\|");
    return excepted(c).contains(k.length > 1 && !key.startsWith("@") ? k[1] : key) ? -1 : untilQuiet(c);
  }

  /** Milliseconds until quiet hours begin; 0 while they last, -1 when off. */
  static long untilQuiet(Context c) {
    SharedPreferences p = prefs(c);
    int from = p.getInt("from", 23) * 60, to = p.getInt("to", 7) * 60;
    if (!p.getBoolean("quiet", true) || from == to) return -1;
    Calendar n = Calendar.getInstance();
    int now = n.get(Calendar.HOUR_OF_DAY) * 60 + n.get(Calendar.MINUTE);
    if (from < to ? now >= from && now < to : now >= from || now < to) return 0;
    return ((from - now + 1440) % 1440) * 60000L;
  }
}
