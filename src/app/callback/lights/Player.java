package app.callback.lights;

import android.content.Context;
import android.os.*;
import android.util.Log;
import java.io.*;
import java.util.*;

/** Drives the five lights. One thing plays at a time; the newest wins, except that nothing interrupts a ringing call.
 *  What was to last until read comes back when the newer one has ended. */
class Player {
  static final String FILE = "/sys/class/leds/aw91xxx_led/dim";
  /** After this long an "until read" rule stops moving and just stays lit, so the phone can sleep. */
  static final long MOVE_MAX = 10 * 60000, FOREVER = Long.MAX_VALUE / 2;
  static final int[] LEVEL = {0x18, 0x60, 0xff};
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
      for (String w : waiting.keySet()) k = w;
      Waiting w = waiting.remove(k);
      if (SystemClock.elapsedRealtime() >= w.end || Rule.untilQuiet(app) == 0) continue;
      start = w.start; key = k;
      begin(w.rule, k, w.end - w.start, -1);
      return true;
    }
    return false;
  }

  /** key names what is playing: a notification's key, an event, or "test". */
  static void play(Context c, Rule r, String k) {
    boolean test = k.equals("test");
    long quiet = test ? -1 : Rule.untilQuiet(c);
    if (quiet == 0 || r.lamps == 0 || !r.on && !test) return;
    app = c.getApplicationContext();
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

  static void begin(Rule r, String k, long total, long quiet) {
    h.removeCallbacks(TICK); h.removeCallbacks(RESUME);
    if (quiet > 0) total = Math.min(total, quiet);
    rule = r; end = start + total;
    if (lock == null) { lock = app.getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "lights:play"); lock.setReferenceCounted(false); }
    if (lock.isHeld()) lock.release();
    // Steady until read needs nobody awake.
    long left = Math.min(end, start + MOVE_MAX) - SystemClock.elapsedRealtime();
    long busy = k.equals(AMBIENT) || r.mode == 0 && total > MOVE_MAX || left <= 0 ? 0 : left + 1000;
    if (busy > 0) lock.acquire(busy);
    else if (k.equals(AMBIENT) && r.mode != 0) lock.acquire();
    awake(busy);
    Log.i("Lights", "play " + (k.contains("|") ? k.split("\\|")[1] : k) + " lamps=" + r.lamps + " mode=" + r.mode + " ms=" + total);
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

  static void stop(String k) {
    h.post(() -> { waiting.remove(k); if (k.equals(key)) off(); });
  }

  /** Ends this one if it was to last until read. */
  static void read(String k) {
    h.post(() -> { waiting.remove(k); if (k.equals(key) && rule.time == Rule.UNTIL_READ) off(); });
  }

  /** What to show while charging; null for nothing. */
  static void ambient(Context c, Rule r) {
    app = c.getApplicationContext();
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
    Log.i("Lights", "off");
    if (!back()) resume();
  }

  static void tick() {
    long t = SystemClock.elapsedRealtime();
    if (t >= end) { off(); return; }
    boolean tired = t - start > MOVE_MAX && !AMBIENT.equals(key), still = rule.mode == 0 || tired;
    for (int i = 0; i < 5; i++) set(i, Math.round(LEVEL[rule.level] * (still ? rule.has(i) ? 1 : 0 : rule.glow(i, t - start))));
    if (tired) { if (lock.isHeld()) lock.release(); awake(0); }
    h.postDelayed(TICK, still ? Math.min(end - t, 60000) : 40);
  }

  static void set(int lamp, int v) {
    if (now[lamp] == v) return;
    try (FileOutputStream f = new FileOutputStream(FILE)) {
      f.write(String.format("0x%02x 0x%02x\n", lamp, v).getBytes());
      now[lamp] = v;
    } catch (IOException e) { Log.e("Lights", "write failed: " + e); now[lamp] = -1; }
  }

  static boolean reachable() { return new File(FILE).canWrite(); }
}
