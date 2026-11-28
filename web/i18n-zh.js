/* ------------------------------------------------------------------
 * 语言切换层 / Language layer
 *
 * The upstream viewer is English-only. This script (loaded after app.js)
 * replaces UI strings and student names with Chinese, and adds a language
 * selector to the sidebar header.
 *
 *   en   English (原文)
 *   cn1  SchaleDB 官方简体译名，只到名（例：爱丽丝）
 *   cn2  biligame 中文维基译名，带姓（例：天童爱丽丝）
 *
 * Only *exact* known strings are matched, so nothing else is disturbed.
 * Original text is remembered per node so switching back to English is
 * lossless.
 * ------------------------------------------------------------------ */
(() => {
  "use strict";

  const LANG_KEY = "ba-viewer-lang";
  const LANGS = ["cn1", "cn2", "en"];
  const LABELS = {
    cn1: "Chinese 简体中文1",
    cn2: "Chinese 简体中文2",
    en: "English 英语",
  };

  // ---------------------------------------------------------------- UI text
  const EXACT = {
    // ---- header / list panel ----
    "Model Viewer": "模型查看器",
    "Model": "模型",
    "Motion": "动作",
    "Pick the student to show.": "选择要显示的学生。",
    "Pick a student to load their model.": "选择一名学生来加载模型。",
    "Models are downloaded from GitHub once and kept in your browser.":
      "模型已保存在本机，可直接使用。",
    "Downloaded only": "仅看已下载",
    "Clear downloads": "清除缓存",
    "Save to…": "保存到…",
    "Open this folder": "打开这个文件夹",
    "Choose where exported files are saved": "选择导出文件的保存位置",
    "Random student": "随机学生",
    "Downloading…": "下载中…",
    "Loading…": "加载中…",
    "Students": "学生",
    "☰ Students": "☰ 学生",
    "Own motions": "自带动作",
    "Own motion": "自带动作",
    "model": "模型",
    "No animations": "无动画",
    "Search students (/)": "搜索学生 (/)",

    // ---- shader tuner ----
    "Reset": "重置",
    "Light angle": "光照角度",
    "Light height": "光照高度",
    "Shadow threshold": "阴影阈值",
    "Light sharpness": "光照锐度",
    "Rim strength": "边缘光强度",
    "Hair specular": "头发高光",
    "Outline scale": "描边粗细",
    "Dither clip": "抖动过渡",

    // ---- bottom bar ----
    "Motion from": "动作来源",
    "Delete download": "删除缓存",
    "Animation": "动画",
    "Mouth": "口型",
    "Speed": "速度",
    "Shader": "着色器",
    "Simple Toon": "简单卡通",
    "Standard (GLB)": "标准 (GLB)",
    "Blue Archive (MX)": "蔚蓝档案 (MX)",
    "Outlines": "描边",
    "Halo": "光环",
    "Model's": "跟随模型",
    "From motion": "跟随动作",
    "Off": "关闭",
    "Props": "配件",
    "All": "全部",
    "No accessories": "无配件",
    "None": "无",
    "Animated": "带口型",
    "Loop": "循环",
    "Background": "背景",
    "Reset camera": "重置视角",
    "Export…": "导出…",
    "Export": "导出",

    // ---- shortcuts panel ----
    "Controls": "操作说明",
    "Keyboard shortcuts": "键盘快捷键",
    "This list": "本列表",
    "Play / pause": "播放 / 暂停",
    "Loop on / off": "循环 开 / 关",
    "Face close-up": "面部特写",
    "Swap model and motion student": "互换模型与动作来源",
    "Random student (model or motion, by tab)": "随机学生（按当前页签）",
    "Switch Model / Motion tab": "切换 模型 / 动作 页签",
    "Search students": "搜索学生",
    "Show / hide student list": "显示 / 隐藏学生列表",
    "Show / hide controls": "显示 / 隐藏控制面板",
    "Theme: system / light / dark": "主题：跟随系统 / 浅色 / 深色",
    "Space": "空格",
    "for 10)": "为 10 帧）",

    // ---- tooltips / aria ----
    "Switch theme": "切换主题",
    "Hide student list": "隐藏学生列表",
    "Show student list": "显示学生列表",
    "Random pick (N)": "随机挑选 (N)",
    "Export (E)": "导出 (E)",
    "Hide controls (H)": "隐藏控制面板 (H)",
    "Show controls (H)": "显示控制面板 (H)",
    "Hide student list (S)": "隐藏学生列表 (S)",
    "Keyboard shortcuts (?)": "键盘快捷键 (?)",
    "Loop (L)": "循环 (L)",
    "Play / pause (Space)": "播放 / 暂停 (空格)",
    "Next frame (→, Shift for 10)": "下一帧 (→，Shift 为 10 帧)",
    "Previous frame (←, Shift for 10)": "上一帧 (←，Shift 为 10 帧)",
    "Reset camera (R) · face close-up (F)": "重置视角 (R) · 面部特写 (F)",
    "Swap model and motion student (X)": "互换模型与动作来源 (X)",
    "Change model": "更换模型",
    "Change motion source": "更换动作来源",
    "Use the model's own motions": "使用模型自带的动作",
    "Shading pipeline": "渲染管线",
    "Tune Blue Archive (MX) shader": "调整蔚蓝档案 (MX) 着色器",
    "Reset background colour": "重置背景颜色",
    "Close": "关闭",
    "Pause": "暂停",
    "Play": "播放",
    "Previous frame": "上一帧",
    "Next frame": "下一帧",
    "Animation time": "动画时间",
    "What a click picks": "点击时的作用",
    "Pick a random student": "随机挑选学生",
    "Hide controls": "隐藏控制面板",
    "Show controls": "显示控制面板",
    "Blue Archive MX shader settings": "蔚蓝档案 MX 着色器设置",
    "Close shader settings": "关闭着色器设置",

    // ---- export dialog ----
    "Format": "格式",
    "Image": "静态图",
    "Animated": "动图",
    "Video": "视频",
    "Size (longest side)": "尺寸（最长边）",
    "Aspect": "宽高比",
    "Viewport": "视口",
    "Framing": "取景",
    "Fit to model": "适配模型",
    "Current view": "当前视角",
    "Padding": "留白",
    "Frame rate": "帧率",
    "Colours": "颜色数",
    "Start (s)": "开始（秒）",
    "End (s)": "结束（秒）",
    "Whole clip": "整段",
    "Transparent background": "透明背景",
    "(1-bit)": "（1 位）",
    "Ground shadow": "地面阴影",
    "Cancel": "取消",
    "Save": "保存",
    "Exporting…": "导出中…",
    "Export failed": "导出失败",
    "Export another": "再导一个",
    "Done": "完成",
    "Rendering…": "渲染中…",
    "Finishing video…": "正在封装视频…",
    "Loading GIF encoder…": "正在加载 GIF 编码器…",
    "Building palette": "正在构建调色板",
    "Copied to clipboard.": "已复制到剪贴板。",
  };

  const ATTRS = ["title", "aria-label", "placeholder"];

  const PATTERNS = [
    [/^(\d+) downloaded · (.+)$/, "$1 个已缓存 · $2"],
    [/^Passes: (.+)$/, "渲染层：$1"],
    [/^Theme: (system|light|dark) \(T\)$/,
      (m, t) => "主题：" + ({ system: "跟随系统", light: "浅色", dark: "深色" }[t] || t) + " (T)"],
    [/^(\d+) × (\d+) px · (\d+) frames · ([\d.]+ s)$/, "$1 × $2 像素 · $3 帧 · $4"],
    [/^Previous \/ next frame \($/, "上一帧 / 下一帧（"],
    [/^(\d+) px$/, "$1 像素"],
    [/^Use (.+)'s own motions$/, (m, who) => `使用 ${who} 自带的动作`],
  ];

  const SKIP = new Set(["SCRIPT", "STYLE", "TEXTAREA", "NOSCRIPT"]);

  // ---------------------------------------------------------------- state
  let lang = "cn1";
  let NAMES = { zh1: {}, zh2: {} };
  let VARIANTS = {};

  const origText = new WeakMap();   // node  -> original string
  const seenText = new WeakSet();   // node  -> original captured
  const wantText = new WeakMap();   // node  -> value we last wrote
  const origAttr = new WeakMap();   // el    -> { attr: original }
  const wantAttr = new WeakMap();   // el    -> { attr: value we last wrote }

  // ---------------------------------------------------------------- lookups
  function nameDict() {
    return lang === "cn2" ? NAMES.zh2 : NAMES.zh1;
  }

  /** English student key -> Chinese, for the active language. */
  function trStudent(key) {
    if (lang === "en") return null;
    const d = nameDict();
    const v = d[key];
    return v && v !== key ? v : null;
  }

  /** One variant word, e.g. "swimsuit" or "carrier 2". */
  function trVariantWord(word) {
    const k = word.toLowerCase();
    if (VARIANTS[k]) return VARIANTS[k];
    const m = k.match(/^(.+?)\s+(\d+)$/);          // "carrier 2" -> "carrier" + " 2"
    if (m && VARIANTS[m[1]]) return VARIANTS[m[1]] + " " + m[2];
    return null;
  }

  /** Handles nested parens, e.g. "Swimsuit (Kid)" -> "泳装（幼女）". */
  function trVariantPart(part) {
    const m = part.match(/^(.+?)\s*\((.*)\)$/);
    if (m) {
      const outer = trVariantWord(m[1].trim());
      const inner = trVariantPart(m[2].trim());
      if (outer && inner) return outer + "（" + inner + "）";
      return null;
    }
    return trVariantWord(part);
  }

  /** Variant label, e.g. "Battle, Scenario" -> "武装·剧情". */
  function trVariant(raw) {
    if (lang === "en") return null;
    const parts = raw.split(",").map((s) => s.trim()).filter(Boolean);
    if (!parts.length) return null;

    const mapped = parts.map(trVariantPart);
    if (mapped.some((x) => !x)) return null;
    return mapped.join("·");
  }

  function trUi(value) {
    if (lang === "en") return null;
    const hit = EXACT[value];
    if (hit !== undefined) return hit;
    for (const [re, rep] of PATTERNS) {
      if (re.test(value)) return value.replace(re, rep);
    }
    return null;
  }

  /** Work out what a text node should say, given where it sits. */
  function trNode(node, raw) {
    const trimmed = raw.trim();
    if (!trimmed || !/[A-Za-z]/.test(trimmed)) return null;

    const el = node.parentElement;
    if (el) {
      if (el.closest("[data-i18n-skip]")) return null;
      if (el.classList.contains("base")) return trStudent(trimmed);
      if (el.classList.contains("label")) return trVariant(trimmed);
      if (el.tagName === "B" && el.closest(".chip-text")) {
        return trStudent(trimmed) || trUi(trimmed);
      }
      if (el.classList.contains("own")) return trUi(trimmed);    }
    return trUi(trimmed);
  }

  // ---------------------------------------------------------------- apply
  function applyTextNode(n) {
    const cur = n.nodeValue;
    if (cur == null) return;

    if (!seenText.has(n) || (wantText.has(n) && cur !== wantText.get(n))) {
      origText.set(n, cur);
      seenText.add(n);
    }
    const orig = origText.get(n);
    if (orig == null) return;

    const out = trNode(n, orig);
    const next = out === null
      ? orig
      : orig.match(/^\s*/)[0] + out + orig.match(/\s*$/)[0];

    if (n.nodeValue !== next) n.nodeValue = next;
    wantText.set(n, next);
  }

  function applyAttrs(el) {
    if (el.closest("[data-i18n-skip]")) return;
    let orig = origAttr.get(el);
    let want = wantAttr.get(el);

    for (const a of ATTRS) {
      if (!el.hasAttribute(a)) continue;
      const cur = el.getAttribute(a);
      if (cur == null) continue;

      if (!orig || orig[a] === undefined || (want && cur !== want[a])) {
        orig = orig || {};
        want = want || {};
        orig[a] = cur;
      }

      const src = orig[a];
      if (src == null) continue;
      if (!/[A-Za-z]/.test(src)) continue;

      const out = lang === "en" ? null : trUi(src.trim());
      const next = out === null ? src : out;

      if (cur !== next) el.setAttribute(a, next);
      want[a] = next;
    }

    if (orig) origAttr.set(el, orig);
    if (want) wantAttr.set(el, want);
  }

  function walk(root) {
    if (!root) return;

    if (root.nodeType === 3) {
      applyTextNode(root);
      return;
    }
    if (root.nodeType !== 1) return;
    if (SKIP.has(root.tagName)) return;

    applyAttrs(root);

    const w = document.createTreeWalker(root, NodeFilter.SHOW_TEXT | NodeFilter.SHOW_ELEMENT);
    let n = w.nextNode();
    while (n) {
      if (n.nodeType === 3) applyTextNode(n);
      else if (!SKIP.has(n.tagName)) applyAttrs(n);
      n = w.nextNode();
    }
  }

  function applyAll() {
    if (!document.body) return;
    walk(document.body);

    const t = document.querySelector("title");
    if (t) {
      t.textContent = lang === "en"
        ? "Blue Archive Model Viewer"
        : "蔚蓝档案 模型查看器";
    }
  }

  // ---------------------------------------------------------------- UI hook
  function injectSelector() {
    // The header is already tight, so the selector lives on the hint row where
    // the longer "Chinese 简体中文1" labels fit.
    const hint = document.getElementById("pick-hint");
    const host = hint || document.querySelector(".side-head .head-btns");
    if (!host || document.getElementById("lang-select")) return;

    const sel = document.createElement("select");
    sel.id = "lang-select";
    sel.className = "lang-select";
    sel.setAttribute("aria-label", "Language / 语言");
    sel.title = "Language / 语言";

    for (const code of LANGS) {
      const o = document.createElement("option");
      o.value = code;
      o.textContent = LABELS[code];
      sel.append(o);
    }
    sel.value = lang;

    sel.addEventListener("change", () => {
      lang = LANGS.includes(sel.value) ? sel.value : "cn1";
      try { localStorage.setItem(LANG_KEY, lang); } catch {}
      applyAll();
    });

    if (hint) {
      hint.classList.add("hint-row");
      hint.append(sel);
    } else {
      host.insertBefore(sel, host.firstChild);
    }
  }

  // ---------------------------------------------------------------- boot
  function observe() {
    const pending = new Set();
    let flushing = false;

    const mo = new MutationObserver((records) => {
      for (const r of records) {
        if (r.type === "characterData") pending.add(r.target);
        else for (const n of r.addedNodes) pending.add(n);
      }
      if (flushing || !pending.size) return;

      // Flush synchronously: requestAnimationFrame is throttled (or stopped)
      // in background tabs, which would leave a freshly rendered list in
      // English until something else forced a re-apply.
      flushing = true;
      try {
        for (const n of pending) {
          try { walk(n); } catch { /* node went away */ }
        }
      } finally {
        pending.clear();
        flushing = false;
      }
    });

    mo.observe(document.body, { childList: true, subtree: true, characterData: true });
  }

  async function boot() {
    try { lang = localStorage.getItem(LANG_KEY) || "cn1"; } catch {}

    // ?lang=cn1|cn2|en wins over the saved choice (used by the exe's --lang flag)
    try {
      const q = new URLSearchParams(location.search).get("lang");
      if (q && LANGS.includes(q)) {
        lang = q;
        localStorage.setItem(LANG_KEY, lang);
      }
    } catch {}

    if (!LANGS.includes(lang)) lang = "cn1";

    injectSelector();

    try {
      const res = await fetch("./i18n-names.json");
      if (res.ok) {
        const data = await res.json();
        NAMES = { zh1: data.zh1 || {}, zh2: data.zh2 || {} };
        // Drop entries the generator could not translate ("carrier 2" ->
        // "Carrier 2"); trVariant() then falls back to base word + number.
        VARIANTS = {};
        for (const [k, v] of Object.entries(data.variants || {})) {
          if (v && v.toLowerCase() !== k) VARIANTS[k] = v;
        }
      }
    } catch (e) {
      console.warn("[i18n] names unavailable:", e);
    }

    applyAll();
    observe();
  }

  // search helper: app.js asks this when filtering the student list
  window.__baZh = (englishName) => {
    if (lang === "en") return "";
    return nameDict()[englishName] || "";
  };

  if (document.readyState === "loading") {
    document.addEventListener("DOMContentLoaded", boot, { once: true });
  } else {
    boot();
  }
})();
