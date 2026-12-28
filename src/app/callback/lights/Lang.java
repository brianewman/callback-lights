package app.callback.lights;

import android.content.Context;
import java.io.*;
import java.util.*;

/** The app in the phone's language, from assets/lang; a text that is missing there stays English. */
class Lang {
  static String code = "en";
  private static final Map<String, String> words = new HashMap<>();

  static void load(Context c) {
    words.clear();
    code = Locale.getDefault().getLanguage();
    try (BufferedReader b = new BufferedReader(new InputStreamReader(c.getAssets().open("lang/" + code + ".txt"), "UTF-8"))) {
      for (String l; (l = b.readLine()) != null; ) {
        int i = l.indexOf(" = ");
        if (i > 0 && !l.startsWith("#")) words.put(l.substring(0, i).trim(), l.substring(i + 3).trim().replace("\\n", "\n"));
      }
    } catch (IOException e) { code = "en"; }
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
