#!/usr/bin/env node
// Generates 128x160 PNG preview thumbnails for all non-dots themes (clean, terminal, digital)
// directly from helper/front/{Theme*,Draw}.js using the JDK's headless Graphics2D renderer.
// Usage:  node dev/theme-previews.js
const fs = require('fs');
const os = require('os');
const path = require('path');
const { execFileSync } = require('child_process');

const root = path.join(__dirname, '..');
const frontDir = path.join(root, 'helper/front');
const outDir = path.join(root, 'assets/front');
const fontPath = path.join(root, 'assets/SourceSans3-Regular.ttf');

// Tiny headless Java Canvas2D command player (compiled once into a temp dir)
const JAVA_SRC = `
import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.imageio.ImageIO;

public class CanvasRender {
  static Font sansBase;

  static Font parseFont(String spec) {
    boolean bold = spec.contains("bold");
    boolean mono = spec.contains("monospace");
    float size = 12f;
    for (String part : spec.split("\\\\s+")) {
      if (part.endsWith("px")) {
        try { size = Float.parseFloat(part.substring(0, part.length() - 2)); } catch (Exception e) {}
      }
    }
    if (mono) return new Font(Font.MONOSPACED, bold ? Font.BOLD : Font.PLAIN, Math.max(1, Math.round(size)));
    return sansBase.deriveFont(bold ? Font.BOLD : Font.PLAIN, size);
  }

  static Color parseColor(String s) {
    if (s == null || s.isEmpty()) return Color.BLACK;
    s = s.trim();
    if (s.startsWith("#")) {
      String h = s.substring(1);
      if (h.length() == 3) h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
      int rgb = Integer.parseInt(h.substring(0, 6), 16);
      return new Color((rgb >> 16) & 255, (rgb >> 8) & 255, rgb & 255);
    }
    if (s.startsWith("rgba(") && s.endsWith(")")) {
      String[] p = s.substring(5, s.length() - 1).split(",");
      int r = Math.min(255, Math.max(0, Math.round(Float.parseFloat(p[0].trim()))));
      int g = Math.min(255, Math.max(0, Math.round(Float.parseFloat(p[1].trim()))));
      int b = Math.min(255, Math.max(0, Math.round(Float.parseFloat(p[2].trim()))));
      int a = Math.min(255, Math.max(0, Math.round(Float.parseFloat(p[3].trim()) * 255f)));
      return new Color(r, g, b, a);
    }
    return Color.WHITE;
  }

  static class State {
    Color fill = Color.BLACK, stroke = Color.BLACK;
    float lineWidth = 1f;
    int cap = BasicStroke.CAP_BUTT, join = BasicStroke.JOIN_MITER;
    Font font;
    String align = "left", baseline = "alphabetic";
    AffineTransform tx = new AffineTransform();
    State copy() {
      State s = new State();
      s.fill = fill; s.stroke = stroke; s.lineWidth = lineWidth; s.cap = cap; s.join = join;
      s.font = font; s.align = align; s.baseline = baseline; s.tx = new AffineTransform(tx);
      return s;
    }
  }

  public static void main(String[] args) throws Exception {
    sansBase = Font.createFont(Font.TRUETYPE_FONT, new File(args[0]));
    BufferedReader br = new BufferedReader(new InputStreamReader(new FileInputStream(args[1]), StandardCharsets.UTF_8));
    BufferedImage img = null;
    Graphics2D g = null;
    State st = new State();
    Deque<State> stack = new ArrayDeque<>();
    Path2D.Double path = new Path2D.Double();
    String outFile = null;

    for (String line; (line = br.readLine()) != null; ) {
      if (line.isEmpty()) continue;
      String[] t = line.split("\\t", -1);
      String op = t[0];
      switch (op) {
        case "BEGIN": {
          outFile = t[1];
          img = new BufferedImage(128, 160, BufferedImage.TYPE_INT_ARGB);
          g = img.createGraphics();
          g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
          g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
          g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
          st = new State();
          st.font = parseFont("12px sans-serif");
          stack.clear();
          path = new Path2D.Double();
          break;
        }
        case "END": {
          g.dispose();
          ImageIO.write(img, "png", new File(outFile));
          break;
        }
        case "SAVE": stack.push(st.copy()); break;
        case "RESTORE": if (!stack.isEmpty()) { st = stack.pop(); g.setTransform(st.tx); } break;
        case "TRANSLATE": st.tx.translate(Double.parseDouble(t[1]), Double.parseDouble(t[2])); g.setTransform(st.tx); break;
        case "ROTATE": st.tx.rotate(Double.parseDouble(t[1])); g.setTransform(st.tx); break;
        case "SCALE": st.tx.scale(Double.parseDouble(t[1]), Double.parseDouble(t[2])); g.setTransform(st.tx); break;
        case "FILL_STYLE": st.fill = parseColor(t[1]); break;
        case "STROKE_STYLE": st.stroke = parseColor(t[1]); break;
        case "LINE_WIDTH": st.lineWidth = Float.parseFloat(t[1]); break;
        case "LINE_CAP": st.cap = "round".equals(t[1]) ? BasicStroke.CAP_ROUND : "square".equals(t[1]) ? BasicStroke.CAP_SQUARE : BasicStroke.CAP_BUTT; break;
        case "LINE_JOIN": st.join = "round".equals(t[1]) ? BasicStroke.JOIN_ROUND : "bevel".equals(t[1]) ? BasicStroke.JOIN_BEVEL : BasicStroke.JOIN_MITER; break;
        case "FONT": st.font = parseFont(t[1]); break;
        case "ALIGN": st.align = t[1]; break;
        case "BASELINE": st.baseline = t[1]; break;
        case "CLEAR_RECT": {
          g.setComposite(AlphaComposite.Clear);
          g.fill(new Rectangle2D.Double(Double.parseDouble(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3]), Double.parseDouble(t[4])));
          g.setComposite(AlphaComposite.SrcOver);
          break;
        }
        case "FILL_RECT": {
          g.setColor(st.fill);
          g.fill(new Rectangle2D.Double(Double.parseDouble(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3]), Double.parseDouble(t[4])));
          break;
        }
        case "STROKE_RECT": {
          g.setColor(st.stroke);
          g.setStroke(new BasicStroke(st.lineWidth, st.cap, st.join));
          g.draw(new Rectangle2D.Double(Double.parseDouble(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3]), Double.parseDouble(t[4])));
          break;
        }
        case "BEGIN_PATH": path = new Path2D.Double(); break;
        case "CLOSE_PATH": path.closePath(); break;
        case "MOVE_TO": path.moveTo(Double.parseDouble(t[1]), Double.parseDouble(t[2])); break;
        case "LINE_TO": path.lineTo(Double.parseDouble(t[1]), Double.parseDouble(t[2])); break;
        case "QUAD_TO": path.quadTo(Double.parseDouble(t[1]), Double.parseDouble(t[2]), Double.parseDouble(t[3]), Double.parseDouble(t[4])); break;
        case "ARC": {
          double cx = Double.parseDouble(t[1]), cy = Double.parseDouble(t[2]), r = Double.parseDouble(t[3]);
          double sa = Double.parseDouble(t[4]), ea = Double.parseDouble(t[5]);
          double startDeg = -Math.toDegrees(sa);
          double extentDeg = -Math.toDegrees(ea - sa);
          path.append(new Arc2D.Double(cx - r, cy - r, r * 2, r * 2, startDeg, extentDeg, Arc2D.OPEN), false);
          break;
        }
        case "FILL": {
          g.setColor(st.fill);
          g.fill(path);
          break;
        }
        case "STROKE": {
          g.setColor(st.stroke);
          g.setStroke(new BasicStroke(st.lineWidth, st.cap, st.join));
          g.draw(path);
          break;
        }
        case "FILL_TEXT": {
          String txt = t[1];
          double x = Double.parseDouble(t[2]), y = Double.parseDouble(t[3]);
          g.setFont(st.font);
          FontMetrics fm = g.getFontMetrics();
          double w = fm.stringWidth(txt);
          if ("center".equals(st.align)) x -= w / 2.0;
          else if ("right".equals(st.align)) x -= w;
          if ("middle".equals(st.baseline)) y += (fm.getAscent() - fm.getDescent()) / 2.0;
          else if ("top".equals(st.baseline)) y += fm.getAscent();
          g.setColor(st.fill);
          g.drawString(txt, (float) x, (float) y);
          break;
        }
      }
    }
    br.close();
  }
}
`;

// Load Draw.js + Theme*.js
const strip = s => s.replace(/^\.(pragma|import).*$/gm, '').trim();
const wrap = (name, file) =>
  `var ${name} = (function () {\n${strip(fs.readFileSync(path.join(frontDir, file), 'utf8'))}\nreturn { face: face, charge: charge, battery: battery, callBig: callBig, news: news, textPage: textPage, music: music, weather: weather, alarm: alarm, countdown: countdown, clear: clear };\n})();`;

const D = new Function([
  'var Qt = { rgba: function (r, g, b, a) { return "rgba(" + Math.round(r * 255) + "," + Math.round(g * 255) + "," + Math.round(b * 255) + "," + a + ")"; } };',
  wrap('ThemeClean', 'ThemeClean.js'),
  wrap('ThemeTerminal', 'ThemeTerminal.js'),
  wrap('ThemeDigital', 'ThemeDigital.js'),
  wrap('ThemeC64', 'ThemeC64.js'),
  strip(fs.readFileSync(path.join(frontDir, 'Draw.js'), 'utf8')),
  'return { WORDS, setTheme, setLanguage, setTwelve, tr, face, charge, battery, callBig, news, newsLines, textLines, textPage, ago, music, musicLines, weather, alarm, countdown, clear, clearLines };'
].join('\n'))();

function makeRecorder(cmds) {
  let fillStyle = '#000000', strokeStyle = '#000000', lineWidth = 1, lineCap = 'butt', lineJoin = 'miter';
  let font = '12px sans-serif', textAlign = 'left', textBaseline = 'alphabetic';
  const push = (...a) => cmds.push(a.join('\t'));
  const stack = [];
  return {
    get fillStyle() { return fillStyle; },
    set fillStyle(v) { fillStyle = String(v); push('FILL_STYLE', fillStyle); },
    get strokeStyle() { return strokeStyle; },
    set strokeStyle(v) { strokeStyle = String(v); push('STROKE_STYLE', strokeStyle); },
    get lineWidth() { return lineWidth; },
    set lineWidth(v) { lineWidth = Number(v); push('LINE_WIDTH', lineWidth); },
    get lineCap() { return lineCap; },
    set lineCap(v) { lineCap = String(v); push('LINE_CAP', lineCap); },
    get lineJoin() { return lineJoin; },
    set lineJoin(v) { lineJoin = String(v); push('LINE_JOIN', lineJoin); },
    get font() { return font; },
    set font(v) { font = String(v); push('FONT', font); },
    get textAlign() { return textAlign; },
    set textAlign(v) { textAlign = String(v); push('ALIGN', textAlign); },
    get textBaseline() { return textBaseline; },
    set textBaseline(v) { textBaseline = String(v); push('BASELINE', textBaseline); },
    save() { stack.push({ fillStyle, strokeStyle, lineWidth, lineCap, lineJoin, font, textAlign, textBaseline }); push('SAVE'); },
    restore() {
      const s = stack.pop();
      if (s) { ({ fillStyle, strokeStyle, lineWidth, lineCap, lineJoin, font, textAlign, textBaseline } = s); }
      push('RESTORE');
    },
    translate(x, y) { push('TRANSLATE', x, y); },
    rotate(a) { push('ROTATE', a); },
    scale(x, y) { push('SCALE', x, y); },
    clearRect(x, y, w, h) { push('CLEAR_RECT', x, y, w, h); },
    fillRect(x, y, w, h) { push('FILL_RECT', x, y, w, h); },
    strokeRect(x, y, w, h) { push('STROKE_RECT', x, y, w, h); },
    beginPath() { push('BEGIN_PATH'); },
    closePath() { push('CLOSE_PATH'); },
    moveTo(x, y) { push('MOVE_TO', x, y); },
    lineTo(x, y) { push('LINE_TO', x, y); },
    quadraticCurveTo(cpx, cpy, x, y) { push('QUAD_TO', cpx, cpy, x, y); },
    arc(x, y, r, sa, ea) { push('ARC', x, y, r, sa, ea); },
    fill() { push('FILL'); },
    stroke() { push('STROKE'); },
    fillText(s, x, y) { push('FILL_TEXT', String(s).replace(/[\t\r\n]/g, ' '), x, y); },
    measureText(s) {
      const m = /(\d+(?:\.\d+)?)px/.exec(font);
      const px = m ? Number(m[1]) : 12;
      const mono = font.includes('monospace');
      const bold = font.includes('bold');
      let w = 0;
      for (const ch of String(s)) {
        if (mono) w += px * 0.6;
        else if (ch === ' ') w += px * 0.25;
        else if ('ilI1!.,:;\'|'.includes(ch)) w += px * 0.28;
        else if ('mwMW@'.includes(ch)) w += px * (bold ? 0.86 : 0.80);
        else if (ch >= 'A' && ch <= 'Z') w += px * (bold ? 0.66 : 0.60);
        else w += px * (bold ? 0.56 : 0.51);
      }
      return { width: w };
    }
  };
}

fs.mkdirSync(outDir, { recursive: true });
const cmds = [];
const t = new Date(2026, 11, 22, 18, 40);
const HI = 'Hi, I am there in 10 minutes. Coffee?', NEWS = 'Daily News';

function snap(filename, draw) {
  cmds.push('BEGIN\t' + path.join(outDir, filename));
  draw(makeRecorder(cmds));
  cmds.push('END');
}

const langFiles = fs.readdirSync(path.join(root, 'assets/lang')).filter(f => f.endsWith('.txt'));
const themes = ['clean', 'terminal', 'digital', 'c64'];
let count = 0;

D.setTwelve(false);
for (const th of themes) {
  D.setTheme(th);
  D.setLanguage('en');
  snap(`${th}-clock.png`, c => D.face(c, t, 79, true, { mobile: 'bars', bars: 4, kind: 'LTE', wifi: 3 }));
  snap(`${th}-plain.png`, c => D.face(c, t, 79, true, null));
  snap(`${th}-message.png`, c => D.news(c, 'message', t, D.newsLines('message', 'Mia', 'WhatsApp'), 0, '3', '#22c55e', true, 'WhatsApp'));
  snap(`${th}-text.png`, c => D.textPage(c, t, D.textLines('Mia', HI, 'WhatsApp'), 0, D.ago(t - 7 * 60000, +t), '#22c55e', 'WhatsApp'));
  snap(`${th}-call.png`, c => D.news(c, 'call', t, D.newsLines('call', 'Mia', 'WhatsApp'), 0, '', '#22c55e', true, 'WhatsApp'));
  snap(`${th}-music.png`, c => D.music(c, t, D.musicLines('Last Ninja 2', 'Matt Gray'), 0, 0, -1, 0));
  snap(`${th}-volume.png`, c => D.music(c, t, D.musicLines('Last Ninja 2', 'Matt Gray'), 0, 0, 7, 11));
  snap(`${th}-alarm.png`, c => D.alarm(c, 7, 0, 'ALARM', true));
  snap(`${th}-charge.png`, c => D.charge(c, t, 79, 0.3));
  snap(`${th}-hidden.png`, c => D.news(c, 'message', t, D.newsLines('message', 'New messages', 'WhatsApp'), 0, '3', '#22c55e', true, 'WhatsApp'));
  snap(`${th}-news.png`, c => D.news(c, 'message', t, D.newsLines('message', NEWS, NEWS), 0, '', '#a8a8a8', true, NEWS));
  snap(`${th}-weather.png`, c => D.weather(c, { city: '', now: 8, code: 3, day: true, high: 9, low: 6 }, 0));
  count += 12;

  for (const file of langFiles) {
    const language = file.replace('.txt', '');
    const lines = fs.readFileSync(path.join(root, 'assets/lang', file), 'utf8').split('\n');
    const say = s => { const l = lines.find(x => x.startsWith(s + ' = ')); return l ? l.slice(s.length + 3) : s; };
    D.setLanguage(language);
    snap(`${th}-clock-${language}.png`, c => D.face(c, t, 79, true, { mobile: 'bars', bars: 4, kind: 'LTE', wifi: 3 }));
    snap(`${th}-plain-${language}.png`, c => D.face(c, t, 79, true, null));
    snap(`${th}-alarm-${language}.png`, c => D.alarm(c, 7, 0, 'ALARM', true));
    snap(`${th}-hidden-${language}.png`, c => D.news(c, 'message', t, D.newsLines('message', D.tr('New messages'), 'WhatsApp'), 0, '3', '#22c55e', true, 'WhatsApp'));
    snap(`${th}-text-${language}.png`, c => D.textPage(c, t, D.textLines('Mia', say(HI), 'WhatsApp'), 0, D.ago(t - 7 * 60000, +t), '#22c55e', 'WhatsApp'));
    snap(`${th}-news-${language}.png`, c => D.news(c, 'message', t, D.newsLines('message', say(NEWS), say(NEWS)), 0, '', '#a8a8a8', true, say(NEWS)));
    count += 6;
  }
}

const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'lights-previews-'));
try {
  fs.writeFileSync(path.join(tmp, 'CanvasRender.java'), JAVA_SRC);
  fs.writeFileSync(path.join(tmp, 'cmds.txt'), cmds.join('\n') + '\n');
  execFileSync('javac', [path.join(tmp, 'CanvasRender.java')], { stdio: 'inherit' });
  execFileSync('java', ['-Djava.awt.headless=true', '-cp', tmp, 'CanvasRender', fontPath, path.join(tmp, 'cmds.txt')], { stdio: 'inherit' });
  console.log(`Generated ${count} themed 128x160 PNG previews in assets/front/`);
} finally {
  fs.rmSync(tmp, { recursive: true, force: true });
}
