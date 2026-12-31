package app.callback.lights;

import android.content.Context;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.util.*;

/** Drives the five lights. One thing plays at a time; the newest wins, except that nothing interrupts a ringing call.
 *  What was to last until read comes back when the newer one has ended, and several of those take turns. */
class Player {
  static final String FILE = "/sys/class/leds/aw91xxx_led/dim";
  /** After this long an "until read" rule stops moving and just stays lit, so the phone can sleep. A rule may
   *  choose longer; the phone is never asked to stay awake for more than this at once, only asked again. */
  static final long MOVE_MAX = 10 * 60000, FOREVER = Long.MAX_VALUE / 2, TURN = 8000;
  /** Low, medium, high: how much of what is set for each light. */
  static final float[] LEVEL = {.25f, 1, 2.65f};
  static volatile int[] balance = Rule.BALANCE;

  static int drive(int lamp, int level) { return Math.max(1, Math.min(255, Math.round(255 * balance[lamp] / 100f * LEVEL[level]))); }
  static final String AMBIENT = "@ambient";

  static final Handler h;
  static { HandlerThread t = new HandlerThread("lights"); t.start(); h = new Handler(t.getLooper()); }
  static final Runnable TICK = Player::tick, RESUME = Player::resume;
  static final int[] now = {-1, -1, -1, -1, -1};
  static PowerManager.WakeLock lock;
  static Context app;
  static Rule rule;
  /** Charging: on the cable, so it may last, and it comes back after anything else has played. */
  static Rule ambient;
  static volatile String key;
  static volatile long start;
  static long end;
  static long renew;
  /** When this one's turn began, when it ends, and until when they take turns: 0 for not at all. */
  static long shown, turn, round;

  /** Interrupted, or came during a call, and not read yet: newest last. Only for the lights' own thread. */
  static final Map<String, Waiting> waiting = new LinkedHashMap<>();
  static class Waiting {
    final Rule rule; final long start, end;
    Waiting(Rule r, long s, long e) { rule = r; start = s; end = e; }
  }

  static void wait(String k, Rule r, long start, long end) {
    if (r.time != Rule.UNTIL_READ || k.equals(AMBIENT) || k.equals("test")) return;
    waiting.remove(k); waiting.put(k, new Waiting(r, start, end));
    if (waiting.size() > 20) waiting.remove(waiting.keySet().iterator().next());
  }

  /** The newest one that waits goes on where it would be by now: its ten minutes of moving do not begin anew. */
  static boolean back() {
    while (!waiting.isEmpty()) {
      String k = null;
      for (String w : waiting.keySet()) if (k == null || waiting.get(w).start >= waiting.get(k).start) k = w;
      Waiting w = waiting.remove(k);
      if (SystemClock.elapsedRealtime() >= w.end || Rule.untilQuiet(app, k) == 0) continue;
      start = w.start; key = k;
      begin(w.rule, k, w.end - w.start, -1);
      return true;
    }
    return false;
  }

  /** Several that look different take turns for as long as the last of them would move, then the newest stays. */
  static void plan() {
    long t = SystemClock.elapsedRealtime(), last = start + move(rule, key);
    boolean other = false;
    round = 0;
    if (rule.time != Rule.UNTIL_READ || key.equals(AMBIENT) || key.equals("test") || key.equals(Events.CALL)) return;
    waiting.values().removeIf(w -> t >= w.end);
    for (Map.Entry<String, Waiting> w : waiting.entrySet()) {
      last = Math.max(last, w.getValue().start + move(w.getValue().rule, w.getKey()));
      other |= !w.getValue().rule.looks(rule);
    }
    if (other && last > t) round = last;
  }

  /** The next one's turn. Those that look like this one have had theirs with it. */
  static void next() {
    Rule had = rule;
    waiting.put(key, new Waiting(rule, start, end));
    String k = null;
    for (String w : new ArrayList<>(waiting.keySet()))
      if (waiting.get(w).rule.looks(had)) waiting.put(w, waiting.remove(w));
      else if (k == null) k = w;
    if (k == null) { plan(); wake(); return; }
    Waiting w = waiting.remove(k);
    key = k; rule = w.rule; start = w.start; end = w.end;
    shown = SystemClock.elapsedRealtime(); turn = shown + TURN;
    keys();
    if (Log.isLoggable("Lights", Log.DEBUG)) Log.d("Lights", "turn " + k + " waiting=" + waiting.size());
  }

  /** One that waited is read. */
  static void gone(String k) { if (waiting.remove(k) != null && round > 0) { plan(); wake(); } }

  /** key names what is playing: a notification's key, an event, or "test". */
  static void play(Context c, Rule r, String k) {
    boolean test = k.equals("test");
    long quiet = test ? -1 : Rule.untilQuiet(c, k);
    if (quiet == 0 || r.lamps == 0 || !r.on && !test) return;
    app = c.getApplicationContext();
    balance = Rule.balance(app);
    h.post(() -> {
      long t = SystemClock.elapsedRealtime();
      // A low battery is not worth draining further.
      long open = test ? 15000 : k.equals(Events.LOW) ? MOVE_MAX : FOREVER;
      if (Events.CALL.equals(key) && !k.equals(Events.CALL)) { wait(k, r, t, t + (quiet > 0 ? Math.min(open, quiet) : open)); return; }
      if (key != null && !key.equals(k)) wait(key, rule, start, end);
      waiting.remove(k);
      start = t; key = k;
      begin(r, k, r.time != Rule.UNTIL_READ ? Rule.SECONDS[r.time] * 1000L : open, quiet);
    });
  }

  static long move(Rule r, String k) { return r.canMove(k.split("\\|")[0]) ? Rule.MOVE_MS[r.move] : MOVE_MAX; }

  static long along, told;

  /** The number keys go with the lights on the shut phone, if chosen: for a minute from when it came, as they are one
   *  big light. The helper does it, by the same clock. They have one light, so what runs along the five swells there. */
  static void keys() {
    long t = SystemClock.elapsedRealtime(), until = Math.min(along, round > 0 ? along : end);
    boolean none = key == null || key.equals(AMBIENT) || key.equals("test") || key.equals(Events.LOW) || t >= until || !Rule.keys(app);
    if (none && told <= t) { told = 0; return; }
    int mode = none ? 0 : rule.mode(), half = none ? 0 : rule.pace();
    if (mode == 3) half = half * Integer.bitCount(rule.lamps) / 2;
    if (mode == 4) half *= Integer.bitCount(rule.lamps) - 1;
    told = none ? 0 : until;
    try (FileOutputStream f = new FileOutputStream(new File(app.getFilesDir(), "keys"))) {
      f.write((none ? "0\n" : Math.min(mode, 2) + " " + half + " " + shown + " " + until + "\n").getBytes());
    } catch (IOException e) { Log.e("Lights", "keys: " + e); }
  }

  /** Keeps the phone awake for the next stretch of moving, ten minutes at most. */
  static void hold() {
    long t = SystemClock.elapsedRealtime();
    long left = round > 0 ? round - t : Math.min(end - start, move(rule, key)) - (t - start);
    long busy = left <= 0 ? 0 : Math.min(left, MOVE_MAX) + 1000;
    if (busy > 0) lock.acquire(busy);
    renew = t + (left > MOVE_MAX ? MOVE_MAX - 5000 : FOREVER);
    awake(busy);
  }

  /** As much as this needs, and no more. */
  static void wake() {
    if (lock.isHeld()) lock.release();
    renew = FOREVER;
    if (key.equals(AMBIENT)) { awake(0); if (rule.mode() != 0) lock.acquire(); }
    // Steady until read needs nobody awake.
    else if (round == 0 && rule.mode() == 0 && end - start > MOVE_MAX) awake(0);
    else hold();
  }

  static void begin(Rule r, String k, long total, long quiet) {
    h.removeCallbacks(TICK); h.removeCallbacks(RESUME);
    if (quiet > 0) total = Math.min(total, quiet);
    rule = r; end = start + total;
    if (lock == null) { lock = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lights:play"); lock.setReferenceCounted(false); }
    shown = SystemClock.elapsedRealtime(); turn = shown + TURN;
    plan();
    wake();
    if (start + 60000 > shown) along = start + 60000;
    keys();
    if (k.equals("test")) trying(); else trying("0");
    Log.i("Lights", "play " + (k.contains("|") ? k.split("\\|")[1] : k) + " lamps=" + r.lamps + " mode=" + r.mode() + " ms=" + total);
    tick();
  }

  static long asked;

  /** The lock above does not keep the phone itself awake, only Android: the helper does it for as many ms. */
  static void awake(long ms) {
    if (ms == 0 && asked == 0 || !Events.helper(app)) return;
    asked = ms;
    try (FileOutputStream f = new FileOutputStream(new File(app.getFilesDir(), "awake"))) { f.write((ms + "\n").getBytes()); }
    catch (IOException e) { Log.e("Lights", "awake: " + e); }
  }

  /** What is being tried out goes on for a while when the phone is shut: that is when the lights are seen best. */
  static final long SHUT = 10000;
  static final String SCREEN = "/sys/class/leds/lcd-backlight/brightness";
  static final Runnable LEFT = () -> {
    String light = Events.read(new File(SCREEN));       // empty: cannot be read, then it is taken for shut
    if ("test".equals(key) && !light.isEmpty() && !light.equals("0")) off();
  };

  /** The app is no longer seen: the phone was shut, or something else was opened. Android does not know which, but the
   *  main screen is dark a moment later only in the first case. */
  static void unseen() {
    h.post(() -> {
      if (!"test".equals(key)) return;
      end = SystemClock.elapsedRealtime() + SHUT;
      trying("" + (System.currentTimeMillis() + SHUT));
      wake();
      h.removeCallbacks(TICK); tick();
      h.removeCallbacks(LEFT); h.postDelayed(LEFT, 1500);
    });
  }

  /** Back in the app before that: as long as it was lit anyway. */
  static void seen() { h.removeCallbacks(LEFT); h.post(() -> { if ("test".equals(key)) trying(); }); }

  static String counts = "0";
  /** The front screen counts the seconds once the phone is shut. "a" and a time: they are on, until then at most, so that
   *  it knows before; a time: the phone was shut, they go out then; 0: they are off. */
  static void trying(String until) {
    if (until.equals(counts)) return;
    counts = until;
    try (FileOutputStream f = new FileOutputStream(new File(app.getFilesDir(), "trying"))) { f.write((until + "\n").getBytes()); }
    catch (IOException e) { Log.e("Lights", "trying: " + e); }
  }

  static void trying() { trying("a" + (System.currentTimeMillis() + end - SystemClock.elapsedRealtime())); }

  static void stop(String k) {
    h.post(() -> { gone(k); if (k.equals(key)) off(); });
  }

  /** Ends this one if it was to last until read. */
  static void read(String k) {
    h.post(() -> { gone(k); if (k.equals(key) && rule.time == Rule.UNTIL_READ) off(); });
  }

  /** What to show while charging; null for nothing. */
  static void ambient(Context c, Rule r) {
    app = c.getApplicationContext();
    balance = Rule.balance(app);
    h.post(() -> {
      ambient = r;
      if (key == null || key.equals(AMBIENT)) off();
    });
  }

  static void resume() {
    if (ambient == null || key != null) return;
    long quiet = Rule.untilQuiet(app);
    if (quiet == 0) { h.postDelayed(RESUME, 5 * 60000); return; }
    start = SystemClock.elapsedRealtime(); key = AMBIENT;
    begin(ambient, AMBIENT, FOREVER, quiet);
  }

  static void off() {
    h.removeCallbacks(TICK); h.removeCallbacks(RESUME);
    for (int i = 0; i < 5; i++) set(i, 0);
    key = null;
    if (lock != null && lock.isHeld()) lock.release();
    awake(0);
    trying("0");
    Log.i("Lights", "off");
    if (!back()) { keys(); resume(); }
  }

  static void tick() {
    long t = SystemClock.elapsedRealtime();
    if (t >= end) { off(); return; }
    if (round > 0 && t >= round) { waiting.put(key, new Waiting(rule, start, end)); if (!back()) { key = null; off(); } return; }
    if (round > 0 && t >= turn) next();
    boolean tired = round == 0 && !AMBIENT.equals(key) && t - start > move(rule, key), still = rule.mode() == 0 || tired;
    for (int i = 0; i < 5; i++) set(i, Math.round(drive(i, rule.level) * (still ? rule.has(i) ? 1 : 0 : rule.glow(i, t - shown))));
    if (tired) { if (lock.isHeld()) lock.release(); awake(0); }
    else if (t >= renew) hold();
    h.postDelayed(TICK, !still ? 40 : Math.max(1, Math.min(Math.min(end - t, 60000), round > 0 ? Math.min(turn, round) - t : 60000)));
  }

  /** While an alarm rings the phone's own light for it has the five lamps: two that write there at once only flicker.
   *  What plays here goes on unseen, and is lit again a moment after the phone has put its own out. */
  static volatile boolean alarm;
  static final long ALARM_MAX = 30 * 60000;             // in case nobody says that it ended
  static final Runnable CLEAR = () -> {
    alarm = false;
    Log.i("Lights", "alarm over");
    if (key == null) for (int i = 0; i < 5; i++) set(i, 0);
    else { h.removeCallbacks(TICK); tick(); }
  };
  static void alarm(boolean on) {
    h.post(() -> {
      if (!on && !alarm) return;
      h.removeCallbacks(CLEAR);
      if (on && !alarm) { alarm = true; Arrays.fill(now, -1); Log.i("Lights", "alarm"); }
      h.postDelayed(CLEAR, on ? ALARM_MAX : 1000);
    });
  }

  static void set(int lamp, int v) {
    if (alarm || now[lamp] == v) return;
    try (FileOutputStream f = new FileOutputStream(FILE)) {
      f.write(String.format("0x%02x 0x%02x\n", lamp, v).getBytes());
      now[lamp] = v;
    } catch (IOException e) { Log.e("Lights", "write failed: " + e); now[lamp] = -1; }
  }

  static boolean reachable() { return new File(FILE).canWrite(); }
}
