package app.callback.lights;

import android.content.Context;
import java.io.*;
import java.util.*;

/** The app in the language chosen in it, from assets/lang; a text that is missing there stays English. */
class Lang {
  static String code = "en";
  private static volatile Map<String, String> words = new HashMap<>();

  /** en, cs and so on. */
  static String chosen(Context c) { String s = Rule.prefs(c).getString("language", ""); return s.isEmpty() ? "en" : s; }

  static void choose(Context c, String to) {
    Rule.prefs(c).edit().putString("language", to).apply();
    load(c);
    Front.changed(c); // the front screen speaks it too
  }

  /** All there are: English, then one for each file. */
  static List<String> all(Context c) {
    List<String> l = new ArrayList<>();
    try { for (String f : c.getAssets().list("lang")) l.add(f.replace(".txt", "")); } catch (IOException e) { }
    Collections.sort(l); l.add(0, "en");
    return l;
  }

  static String name(String code) { return new Locale(code).getDisplayLanguage(Locale.ENGLISH); }

  /** As its speakers write it. */
  static String own(String code) {
    Locale l = new Locale(code);
    String s = l.getDisplayLanguage(l);
    return s.substring(0, 1).toUpperCase(l) + s.substring(1);
  }

  static void load(Context c) {
    Map<String, String> all = new HashMap<>(); // whole before it is used: the notice about a new version is written on a thread of its own
    code = chosen(c);
    try (BufferedReader b = new BufferedReader(new InputStreamReader(c.getAssets().open("lang/" + code + ".txt"), "UTF-8"))) {
      for (String l; (l = b.readLine()) != null; ) {
        int i = l.indexOf(" = ");
        if (i > 0 && !l.startsWith("#")) all.put(l.substring(0, i).trim(), l.substring(i + 3).trim().replace("\\n", "\n"));
      }
    } catch (IOException e) { code = "en"; }
    words = all;
  }

  static boolean english() { return words.isEmpty(); }

  /** {0} and so on are filled in. What comes after a | only tells apart two texts that are the same in English. */
  static String tr(String s, Object... v) {
    String t = words.get(s);
    if (t == null) { int i = s.indexOf('|'); t = i > 0 ? s.substring(0, i) : s; }
    for (int i = 0; i < v.length; i++) t = t.replace("{" + i + "}", String.valueOf(v[i]));
    return t;
  }
}
