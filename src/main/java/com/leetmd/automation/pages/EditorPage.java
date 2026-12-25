package com.leetmd.automation.pages;

import com.leetmd.core.error.PageInteractionException;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import java.time.Duration;

/**
 * Editor interactions (TASKS P5-2, ADR-010 verification ladder).
 *
 * <p>Insertion ladder (first rung that round-trips wins): Monaco model API {@code setValue} (when
 * {@code window.monaco} is present — bypasses clipboard/focus/keyboard/auto-close entirely, the
 * reliable path on macOS where synthetic paste often lands nowhere) → {@code fill} on
 * textarea/input → clipboard write + paste → synthetic {@code ClipboardEvent} paste on the
 * editor textarea → focus + {@code keyboard.insertText}. Every attempt is verified by polling
 * the read-back until it matches — an unverified insert is an error, never a silent success
 * (NFR reliability; no fake implementations). A rung whose read-back mismatches falls through
 * to the next rung instead of failing the whole insert.
 *
 * <p>Selector candidates are fixture-verified; live Monaco/CodeMirror mapping is OQ-004.
 */
public final class EditorPage {

  private EditorPage() {}

  /** Which ladder rung inserted the code (surfaced in logs/UI for honest reporting). */
  public enum InsertMethod {
    MONACO_API,
    FILL,
    CLIPBOARD,
    PASTE_EVENT,
    INSERT_TEXT
  }

  /**
   * Opens the language dropdown and picks {@code languageLabel} (canonical name from
   * LanguageRegistry), verifying the indicator afterwards. One retry on stale/miss (TASKS P6-2);
   * the second failure propagates as {@link PageInteractionException}, which the orchestrator maps
   * to FAILED_PRE_SUBMIT.
   */
  public static void selectLanguage(Page page, String languageLabel, Duration timeout)
      throws PageInteractionException {
    PageInteractionException last = null;
    for (int attempt = 1; attempt <= 2; attempt++) {
      try {
        selectLanguageOnce(page, languageLabel, timeout);
        return;
      } catch (PageInteractionException e) {
        last = e;
        if (attempt == 1) {
          try {
            Thread.sleep(250);
          } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw e;
          }
        }
      }
    }
    throw last;
  }

  private static void selectLanguageOnce(Page page, String languageLabel, Duration timeout)
      throws PageInteractionException {
    Locator dropdown = findLanguageDropdown(page, languageLabel, timeout);
    try {
      dropdown.click();
    } catch (RuntimeException e) {
      throw new PageInteractionException(
          "Could not open the language dropdown: " + e.getMessage(), e);
    }
    Locator option =
        PageSupport.firstPresent(
            page,
            java.util.List.of(
                "li[data-lang='" + languageLabel + "']",
                "[role='option']:has-text('" + languageLabel + "')",
                ".ant-select-item-option:has-text('" + languageLabel + "')"),
            Duration.ofSeconds(3));
    if (option == null) {
      // Live markup: options are often plain buttons/items showing only the language name.
      // Exact-text match so "Java" never clicks a "JavaScript" option.
      option =
          pollByExactText(
              page,
              languageLabel,
              "button, li, [role='option'], [role='menuitem']",
              Duration.ofSeconds(3));
    }
    if (option == null) {
      // fall back to a text search over whatever option list is open
      option =
          page.locator("li, [role='option'], .ant-select-item-option, button")
              .filter(new Locator.FilterOptions().setHasText(languageLabel))
              .first();
      if (!PageSupport.isVisible(option)) {
        throw new PageInteractionException(
            "Language \""
                + languageLabel
                + "\" not found in the open dropdown (selectors tried: data-lang/role=option/"
                + ".ant-select-item-option/exact button or item text). The list may be "
                + "virtualised or the label differs from the canonical name — update "
                + "EditorPage after the live checklist.");
      }
    }
    try {
      option.click();
    } catch (RuntimeException e) {
      throw new PageInteractionException(
          "Could not select language \"" + languageLabel + "\": " + e.getMessage(), e);
    }
    // Verify the indicator actually changed. The clicked control may show the choice as button
    // text, as a combobox <input> value, or as a <select> value — indicatorShows reads all three
    // (innerText-only checks false-fail on combobox-style selectors).
    boolean updated =
        PageSupport.waitUntil(
            () ->
                indicatorShows(dropdown, languageLabel)
                    || indicatorShows(
                        PageSupport.firstPresent(
                            page, Selectors.LANG_DROPDOWN, Duration.ofMillis(300)),
                        languageLabel),
            Duration.ofSeconds(5));
    if (!updated) {
      String shown = indicatorText(dropdown).trim().replaceAll("\\s+", " ");
      if (shown.length() > 80) {
        shown = shown.substring(0, 80) + "...";
      }
      throw new PageInteractionException(
          "Language indicator did not show \""
              + languageLabel
              + "\" after selection (indicator now shows: '"
              + shown
              + "', page URL: "
              + PageSupport.safeUrl(page)
              + ").");
    }
  }

  /** Language names a live language-selector button may currently display. */
  private static final java.util.List<String> CURRENT_LANGUAGE_LABELS =
      java.util.List.of(
          "Python3",
          "Python",
          "Java",
          "C++",
          "C#",
          "C",
          "JavaScript",
          "TypeScript",
          "Go",
          "Rust",
          "Kotlin",
          "Swift",
          "PHP",
          "Ruby",
          "Scala",
          "Perl",
          "R");

  /**
   * Locates the language selector: known selector candidates first (fast path), then a button
   * displaying a known current-language label (live LeetCode shape — the guessed {@code data-e2e}
   * candidates do not match there). Exact-text matching avoids "Java" matching "JavaScript".
   */
  private static Locator findLanguageDropdown(Page page, String languageLabel, Duration timeout)
      throws PageInteractionException {
    Locator dropdown =
        PageSupport.firstPresent(page, Selectors.LANG_DROPDOWN, Duration.ofSeconds(5));
    if (dropdown != null) {
      return dropdown;
    }
    java.util.List<String> labels = new java.util.ArrayList<>();
    labels.add(languageLabel);
    for (String l : CURRENT_LANGUAGE_LABELS) {
      if (!labels.contains(l)) {
        labels.add(l);
      }
    }
    java.util.concurrent.atomic.AtomicReference<Locator> found =
        new java.util.concurrent.atomic.AtomicReference<>();
    boolean ok =
        PageSupport.waitUntil(
            () -> {
              for (String l : labels) {
                Locator b = findByExactText(page, l, "button");
                if (b != null) {
                  found.set(b);
                  return true;
                }
              }
              return false;
            },
            Duration.ofSeconds(10));
    if (ok && found.get() != null) {
      return found.get();
    }
    throw new PageInteractionException(
        "Language dropdown not found within "
            + timeout.toMillis()
            + "ms. Tried selectors: "
            + Selectors.LANG_DROPDOWN
            + " and a button showing a known language label "
            + labels
            + " — page URL: "
            + PageSupport.safeUrl(page)
            + ". If the site layout changed, update Selectors after re-running the manual "
            + "checklist (TESTING.md M-IDs).");
  }

  /** First visible element matching {@code css} whose whole trimmed text equals {@code label}. */
  private static Locator findByExactText(Page page, String label, String css) {
    try {
      Locator loc = page.locator(css).filter(new Locator.FilterOptions().setHasText(label));
      for (int i = 0; i < loc.count(); i++) {
        Locator el = loc.nth(i);
        if (PageSupport.isVisible(el)) {
          String t = el.innerText();
          if (t != null && t.trim().equalsIgnoreCase(label.trim())) {
            return el;
          }
        }
      }
    } catch (RuntimeException e) {
      return null;
    }
    return null;
  }

  /** Polls {@link #findByExactText} until found or the timeout elapses. */
  private static Locator pollByExactText(Page page, String label, String css, Duration timeout) {
    java.util.concurrent.atomic.AtomicReference<Locator> found =
        new java.util.concurrent.atomic.AtomicReference<>();
    boolean ok =
        PageSupport.waitUntil(
            () -> {
              Locator el = findByExactText(page, label, css);
              if (el != null) {
                found.set(el);
                return true;
              }
              return false;
            },
            timeout);
    return ok ? found.get() : null;
  }

  /**
   * Reads a selector control's displayed value: the contained {@code <input>}/{@code <select>}
   * value if any (combobox-style selectors show the choice there, NOT in innerText), followed by
   * its innerText, one per line. Returns "" when unreadable.
   */
  private static String indicatorText(Locator loc) {
    if (loc == null) {
      return "";
    }
    try {
      Object v =
          loc.evaluate(
              "(el) => { const inp = (el.tagName === 'INPUT' || el.tagName === 'SELECT')"
                  + " ? el : el.querySelector('input, select');"
                  + " const val = inp ? (inp.value || '') : '';"
                  + " return val + '\\n' + (el.innerText || el.textContent || ''); }");
      return v == null ? "" : v.toString();
    } catch (RuntimeException e) {
      return "";
    }
  }

  /** True when any line of {@link #indicatorText} exactly equals the label (case-insensitive). */
  private static boolean indicatorShows(Locator loc, String label) {
    String shown = indicatorText(loc);
    for (String line : shown.split("\\R")) {
      if (line.trim().equalsIgnoreCase(label.trim())) {
        return true;
      }
    }
    return shown.trim().equalsIgnoreCase(label.trim());
  }

  /**
   * Inserts {@code code} via the ADR-010 ladder and verifies it by reading it back.
   *
   * @return which rung succeeded
   */
  public static InsertMethod insertCode(Page page, String code, Duration timeout)
      throws PageInteractionException {
    Locator editor = PageSupport.requirePresent(page, Selectors.EDITOR, timeout, "Code editor");
    String tag;
    try {
      tag = (String) editor.evaluate("el => el.tagName.toLowerCase()");
    } catch (RuntimeException e) {
      throw new PageInteractionException("Editor became unreachable: " + e.getMessage(), e);
    }
    boolean isTextArea = "textarea".equals(tag) || "input".equals(tag);
    boolean monaco = hasMonaco(page);

    // Ladder: first rung whose read-back matches wins. A rung that "succeeds" (no exception)
    // but whose read-back mismatches must NOT fail the insert — fall through to the next rung.
    // (Live Mac failure: CLIPBOARD cleared the editor then pasted into the void, read back 0
    // chars, and the old code threw immediately without ever trying insertText.)
    java.util.List<String> failures = new java.util.ArrayList<>();

    if (monaco) {
      InsertMethod m =
          tryRung(
              page, code, InsertMethod.MONACO_API, failures, () -> tryMonacoApi(page, code));
      if (m != null) {
        return m;
      }
    }
    if (isTextArea) {
      // Plain textarea: fill is the reliable rung. Monaco's hidden textarea also matches
      // "textarea" — fill there is unreliable on the live site, so on Monaco pages it is only
      // reached after the model API above. Either way the read-back decides.
      InsertMethod m =
          tryRung(page, code, InsertMethod.FILL, failures, () -> tryFill(editor, code));
      if (m != null) {
        return m;
      }
    }
    // Paste before insertText on rich editors (Monaco): a paste is a single edit, so
    // auto-closing brackets/quotes cannot corrupt the code the way per-character typing can.
    InsertMethod clip =
        tryRung(
            page, code, InsertMethod.CLIPBOARD, failures, () -> tryClipboard(page, editor, code));
    if (clip != null) {
      return clip;
    }
    // Direct ClipboardEvent dispatch: bypasses OS clipboard permissions and the Cmd/Ctrl+V
    // shortcut entirely (Monaco listens for 'paste' on its textarea). The fallback for the
    // live macOS failure where the synthetic shortcut pasted into the void.
    InsertMethod paste =
        tryRung(
            page,
            code,
            InsertMethod.PASTE_EVENT,
            failures,
            () -> tryPasteEvent(page, editor, code));
    if (paste != null) {
      return paste;
    }
    InsertMethod ins =
        tryRung(
            page,
            code,
            InsertMethod.INSERT_TEXT,
            failures,
            () -> tryInsertText(page, editor, code));
    if (ins != null) {
      return ins;
    }
    throw new PageInteractionException(
        "Could not insert code with any ladder rung "
            + "(monaco-api/fill/clipboard/paste-event/insertText). "
            + "Per-rung read-back: ["
            + String.join("; ", failures)
            + "]. The editor may be a non-text surface (canvas) or the page changed — see ADR-010; "
            + "update Selectors/EditorPage after the live checklist. Refusing to continue with "
            + "unverified code — see ADR-010.");
  }

  /** One ladder rung: run the insert, then poll the read-back. Returns the method on match. */
  private static InsertMethod tryRung(
      Page page,
      String code,
      InsertMethod method,
      java.util.List<String> failures,
      java.util.function.BooleanSupplier insert) {
    boolean inserted;
    try {
      inserted = insert.getAsBoolean();
    } catch (RuntimeException e) {
      failures.add(method + ": threw " + e.getClass().getSimpleName());
      return null;
    }
    if (!inserted) {
      failures.add(method + ": insert action failed");
      return null;
    }
    String readBack = pollReadBack(page, code, Duration.ofSeconds(3));
    if (code.equals(readBack)) {
      return method;
    }
    failures.add(
        method
            + ": did not round-trip (read back "
            + (readBack == null ? "unreadable" : readBack.length() + " chars")
            + ", expected "
            + code.length()
            + ")");
    return null;
  }

  /** Polls {@link #readCode} until it equals {@code code} or the deadline passes. */
  private static String pollReadBack(Page page, String code, Duration timeout) {
    long deadline = System.nanoTime() + timeout.toNanos();
    String last = null;
    while (System.nanoTime() < deadline) {
      try {
        last = readCode(page, Duration.ofSeconds(2));
        if (code.equals(last)) {
          return last;
        }
      } catch (PageInteractionException e) {
        last = null;
      }
      try {
        Thread.sleep(120);
      } catch (InterruptedException ie) {
        Thread.currentThread().interrupt();
        return last;
      }
    }
    try {
      last = readCode(page, Duration.ofSeconds(2));
    } catch (PageInteractionException ignored) {
      // keep last value for diagnostics
    }
    return last;
  }

  /** Reads the current editor content (round-trip verification and P6-2 diffing). */
  public static String readCode(Page page, Duration timeout) throws PageInteractionException {
    Locator editor = PageSupport.requirePresent(page, Selectors.EDITOR, timeout, "Code editor");
    try {
      String monacoValue = readMonacoModel(page);
      if (monacoValue != null) {
        return monacoValue;
      }
      String tag = (String) editor.evaluate("el => el.tagName.toLowerCase()");
      if ("textarea".equals(tag) || "input".equals(tag)) {
        return editor.inputValue();
      }
      Object v =
          editor.evaluate(
              "el => (el.value !== undefined && el.value !== '') ? el.value"
                  + " : (el.innerText !== undefined ? el.innerText : '')");
      return v == null ? "" : v.toString();
    } catch (RuntimeException e) {
      throw new PageInteractionException("Could not read the editor content: " + e.getMessage(), e);
    }
  }

  /**
   * JS snippet defining {@code pickMonacoModel()}: the model of the first registered editor when
   * available, else the largest model from {@code getModels()}. Read, clear and setValue must all
   * pick the SAME model — picking differently was one way the template stayed behind / the read-back
   * came from a model the insert never touched.
   */
  private static final String MONACO_PICK =
      "function pickMonacoModel() { try {"
          + " if (!window.monaco || !monaco.editor) return null;"
          + " try { const eds = monaco.editor.getEditors ? monaco.editor.getEditors() : [];"
          + " for (const ed of eds) { try { const m = ed && ed.getModel ? ed.getModel() : null;"
          + " if (m) return m; } catch (e) {} } } catch (e) {}"
          + " const models = monaco.editor.getModels ? monaco.editor.getModels() : [];"
          + " let best = null; let bestLen = -1;"
          + " for (const m of models) { try { const v = m.getValue(); const l = v ? v.length : 0;"
          + " if (l > bestLen) { bestLen = l; best = m; } } catch (e) {} }"
          + " return best; } catch (e) { return null; } }";

  /** True when the page exposes a usable Monaco API with at least one editor/model. */
  private static boolean hasMonaco(Page page) {
    try {
      Object v =
          page.evaluate(
              "() => { try { if (!window.monaco || !monaco.editor) return false;"
                  + " const eds = monaco.editor.getEditors ? monaco.editor.getEditors() : [];"
                  + " if (eds.length > 0) return true;"
                  + " const ms = monaco.editor.getModels ? monaco.editor.getModels() : [];"
                  + " return ms.length > 0; } catch (e) { return false; } }");
      return Boolean.TRUE.equals(v);
    } catch (RuntimeException e) {
      return false;
    }
  }

  /**
   * Monaco model-API rung: {@code model.setValue(code)} on the editor's own model. Bypasses
   * clipboard permissions, OS paste shortcuts, DOM focus and bracket auto-close — every one of
   * which can silently no-op on macOS. Read-back verification still applies.
   */
  private static boolean tryMonacoApi(Page page, String code) {
    try {
      Object ok =
          page.evaluate(
              "code => { try {"
                  + MONACO_PICK
                  + " const m = pickMonacoModel(); if (!m) return false;"
                  + " m.setValue(code); return true; } catch (e) { return false; } }",
              code);
      if (!Boolean.TRUE.equals(ok)) {
        return false;
      }
      // Give Monaco a tick to sync its view/textarea, then focus the editor for later steps.
      try {
        page.evaluate(
            "() => { const ta = document.querySelector('.monaco-editor textarea');"
                + " if (ta) ta.focus(); return true; }");
      } catch (RuntimeException ignored) {
        // focus is best-effort; the read-back decides whether this rung worked
      }
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  /**
   * Deletes existing editor content (e.g. the default Monaco template) before inserting. Primary
   * path is the Monaco model API (platform-independent — keyboard select-all is Cmd+A on macOS but
   * Ctrl+A elsewhere, and sending the wrong one silently clears nothing, which left the template in
   * place around the pasted code). Falls back to platform-aware keyboard selection.
   */
  private static void clearEditor(Page page) {
    try {
      Object cleared =
          page.evaluate(
              "() => { try {"
                  + MONACO_PICK
                  + " const m = pickMonacoModel(); if (m) { m.setValue(''); return true; }"
                  + " return false; } catch (e) { return false; } }");
      if (Boolean.TRUE.equals(cleared)) {
        return;
      }
    } catch (RuntimeException e) {
      // fall through to keyboard clearing
    }
    String mod = primaryModifier();
    page.keyboard().press(mod + "+A");
    page.keyboard().press("Backspace");
  }

  /** Platform primary modifier: Command on macOS (Monaco select-all/paste), Control elsewhere. */
  private static String primaryModifier() {
    return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac")
        ? "Meta"
        : "Control";
  }

  /**
   * Monaco read-back via the model API, using the same model {@link #tryMonacoApi} writes to.
   * Returns null when the page has no {@code window.monaco} (plain textarea editors use the regular
   * read path). Reading the DOM text of a Monaco surface would include line numbers/decorations and
   * never match.
   */
  private static String readMonacoModel(Page page) {
    try {
      Object v =
          page.evaluate(
              "() => { try {"
                  + MONACO_PICK
                  + " const m = pickMonacoModel(); return m ? m.getValue() : null;"
                  + " } catch (e) { return null; } }");
      return v == null ? null : v.toString();
    } catch (RuntimeException e) {
      return null;
    }
  }

  /**
   * Puts keyboard focus where Monaco actually listens: clicking the hidden {@code .inputarea}
   * textarea can "succeed" without focusing the editor view, after which Cmd/Ctrl+V and insertText
   * go nowhere (the live macOS 0-char read-back). Click best-effort, then JS-focus the real
   * textarea inside the Monaco surface.
   */
  private static void focusEditor(Page page, Locator editor) {
    try {
      editor.click(new Locator.ClickOptions().setTimeout(2000));
    } catch (RuntimeException ignored) {
      // JS focus below is the reliable path; a failed click must not abort the rung
    }
    try {
      page.evaluate(
          "() => { const ta = document.querySelector('.monaco-editor textarea')"
              + " || document.querySelector('.CodeMirror textarea')"
              + " || document.querySelector('textarea');"
              + " if (ta) { ta.focus(); return true; } return false; }");
    } catch (RuntimeException ignored) {
      // read-back verification decides whether focus actually worked
    }
  }

  private static boolean tryFill(Locator editor, String code) {
    try {
      editor.fill(code, new Locator.FillOptions().setTimeout(3000));
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static boolean tryInsertText(Page page, Locator editor, String code) {
    try {
      focusEditor(page, editor);
      clearEditor(page);
      focusEditor(page, editor);
      page.keyboard().insertText(code);
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static boolean tryClipboard(Page page, Locator editor, String code) {
    try {
      // Permission grant is best-effort on its own: a failure here (e.g. API shape differs)
      // must not abort the rung before focus/clear/write are even attempted.
      try {
        page.context().grantPermissions(java.util.List.of("clipboard-read", "clipboard-write"));
      } catch (RuntimeException ignored) {
        // writeText below still gets its chance; read-back verification decides
      }
      focusEditor(page, editor);
      clearEditor(page);
      focusEditor(page, editor);
      page.evaluate("text => navigator.clipboard.writeText(text)", code);
      page.keyboard().press(primaryModifier() + "+V");
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  /**
   * Synthetic paste rung: dispatch a {@code ClipboardEvent} carrying the code directly on the
   * editor textarea. Monaco's own paste handler reads {@code clipboardData} and inserts it as a
   * single edit — no OS clipboard permission, no Cmd/Ctrl+V shortcut translation, no per-character
   * auto-close corruption. This is the rung that covers the live failure where the real shortcut
   * paste landed nowhere (and where {@code window.monaco} may not even be exposed).
   */
  private static boolean tryPasteEvent(Page page, Locator editor, String code) {
    try {
      focusEditor(page, editor);
      clearEditor(page);
      Object ok =
          page.evaluate(
              "code => { try {"
                  + " const ta = document.querySelector('.monaco-editor textarea')"
                  + " || document.querySelector('.CodeMirror textarea')"
                  + " || document.querySelector('textarea');"
                  + " if (!ta) return false;"
                  + " ta.focus();"
                  + " try { ta.select(); } catch (e) {}"
                  + " const dt = new DataTransfer();"
                  + " dt.setData('text/plain', code);"
                  + " const ev = new ClipboardEvent('paste',"
                  + " { clipboardData: dt, bubbles: true, cancelable: true });"
                  // dispatchEvent returns false when a handler preventDefault()s — and Monaco's
                  // paste handler always does (it inserts the text itself). Report "dispatched"
                  // instead, and let the read-back verification judge the rung.
                  + " ta.dispatchEvent(ev); return true;"
                  + " } catch (e) { return false; } }",
              code);
      return Boolean.TRUE.equals(ok);
    } catch (RuntimeException e) {
      return false;
    }
  }
}
