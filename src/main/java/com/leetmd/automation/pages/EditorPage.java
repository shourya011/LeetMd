package com.leetmd.automation.pages;

import com.leetmd.core.error.PageInteractionException;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import java.time.Duration;

/**
 * Editor interactions (TASKS P5-2, ADR-010 verification ladder).
 *
 * <p>Insertion ladder (first rung that round-trips wins): {@code fill} on textarea/input → focus +
 * {@code keyboard.insertText} (caret insertion, no clipboard) → clipboard write + paste. Every
 * attempt is verified by reading the code back and comparing — an unverified insert is an error,
 * never a silent success (NFR reliability; no fake implementations).
 *
 * <p>Selector candidates are fixture-verified; live Monaco/CodeMirror mapping is OQ-004.
 */
public final class EditorPage {

  private EditorPage() {}

  /** Which ladder rung inserted the code (surfaced in logs/UI for honest reporting). */
  public enum InsertMethod {
    FILL,
    INSERT_TEXT,
    CLIPBOARD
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

    if (isTextArea && tryFill(editor, code)) {
      return verifyOrThrow(page, code, InsertMethod.FILL);
    }
    // Paste before insertText on rich editors (Monaco): a paste is a single edit, so
    // auto-closing brackets/quotes cannot corrupt the code the way per-character typing can.
    if (tryClipboard(page, editor, code)) {
      return verifyOrThrow(page, code, InsertMethod.CLIPBOARD);
    }
    if (tryInsertText(page, editor, code)) {
      return verifyOrThrow(page, code, InsertMethod.INSERT_TEXT);
    }
    throw new PageInteractionException(
        "Could not insert code with any ladder rung (fill/insertText/clipboard). The editor "
            + "may be a non-text surface (canvas) or the page changed — see ADR-010; update "
            + "Selectors/EditorPage after the live checklist.");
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
   * Deletes existing editor content (e.g. the default Monaco template) before inserting. Primary
   * path is the Monaco model API (platform-independent — keyboard select-all is Cmd+A on macOS but
   * Ctrl+A elsewhere, and sending the wrong one silently clears nothing, which left the template in
   * place around the pasted code). Falls back to platform-aware keyboard selection.
   */
  private static void clearEditor(Page page) {
    try {
      Object cleared =
          page.evaluate(
              "() => { try { if (window.monaco && monaco.editor) { const models ="
                  + " monaco.editor.getModels(); let best = null; for (const m of models) { const"
                  + " v = m.getValue(); if (best === null || v.length > best.length) { best = m; }"
                  + " if (best) { best.setValue(''); return true; } } } catch (e) {} return false; }");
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
   * Monaco read-back via the model API (largest model = the code editor). Returns null when the
   * page has no {@code window.monaco} (plain textarea editors use the regular read path). Reading
   * the DOM text of a Monaco surface would include line numbers/decorations and never match.
   */
  private static String readMonacoModel(Page page) {
    try {
      Object v =
          page.evaluate(
              "() => { try { if (window.monaco && monaco.editor) { const models ="
                  + " monaco.editor.getModels(); let best = null; for (const m of models) { const"
                  + " val = m.getValue(); if (best === null || val.length > best.length) { best ="
                  + " val; } } return best; } } catch (e) { return null; } return null; }");
      return v == null ? null : v.toString();
    } catch (RuntimeException e) {
      return null;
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
      editor.click(new Locator.ClickOptions().setTimeout(3000));
      clearEditor(page);
      page.keyboard().insertText(code);
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static boolean tryClipboard(Page page, Locator editor, String code) {
    try {
      page.context().grantPermissions(java.util.List.of("clipboard-read", "clipboard-write"));
      editor.click(new Locator.ClickOptions().setTimeout(3000));
      clearEditor(page);
      page.evaluate("text => navigator.clipboard.writeText(text)", code);
      page.keyboard().press(primaryModifier() + "+V");
      return true;
    } catch (RuntimeException e) {
      return false;
    }
  }

  private static InsertMethod verifyOrThrow(Page page, String code, InsertMethod method)
      throws PageInteractionException {
    String readBack = readCode(page, Duration.ofSeconds(5));
    if (code.equals(readBack)) {
      return method;
    }
    throw new PageInteractionException(
        "Code insert via "
            + method
            + " did not round-trip (read back "
            + readBack.length()
            + " chars, expected "
            + code.length()
            + "). Refusing to continue with unverified code — see ADR-010.");
  }
}
