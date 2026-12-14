package dev.tinyasr.app;

import android.Manifest;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.inputmethodservice.InputMethodService;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.text.InputType;
import android.view.ContextThemeWrapper;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;

/** Voice-only IME. Audio is handled by our own offline RecognitionService. */
public final class TinyAsrVoiceIme extends InputMethodService {
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeechRecognizer recognizer;
    private TextView status, preview;
    private Button start, stop;
    private boolean visible, stopping;
    private long generation;
    private String language = "";
    private final Runnable timeout = () -> fail("Recognition timed out. Try again.");

    private ContextThemeWrapper themedContext() {
        boolean dark = (getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        return new ContextThemeWrapper(this, dark
                ? android.R.style.Theme_Material
                : android.R.style.Theme_Material_Light);
    }

    @Override public View onCreateInputView() {
        ContextThemeWrapper context = themedContext();
        LinearLayout panel = new LinearLayout(context);
        android.content.res.TypedArray colors = context.obtainStyledAttributes(
                new int[] { android.R.attr.colorBackground });
        try {
            boolean dark = (getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            panel.setBackgroundColor(colors.getColor(0, dark
                    ? android.graphics.Color.BLACK : android.graphics.Color.WHITE) | 0xFF000000);
        } finally {
            colors.recycle();
        }
        panel.setOrientation(LinearLayout.VERTICAL);
        int pad = (int)(12 * getResources().getDisplayMetrics().density);
        panel.setPadding(pad, pad, pad, pad);
        status = new TextView(context);
        status.setText("TinyASR — offline voice typing");
        panel.addView(status);
        preview = new TextView(context);
        preview.setMinLines(2);
        panel.addView(preview);
        LinearLayout languages = new LinearLayout(context);
        addLanguage(languages, "Auto", "");
        addLanguage(languages, "EN", "en");
        addLanguage(languages, "RU", "ru");
        panel.addView(languages);
        LinearLayout actions = new LinearLayout(context);
        start = button("Speak", () -> begin());
        stop = button("Done", () -> finishSpeech());
        actions.addView(start, weighted());
        actions.addView(stop, weighted());
        actions.addView(button("Cancel", () -> { abort(); returnToKeyboard(); }), weighted());
        panel.addView(actions);
        updateButtons();
        return panel;
    }

    private LinearLayout.LayoutParams weighted() {
        return new LinearLayout.LayoutParams(0, -2, 1f);
    }
    private Button button(String title, Runnable action) {
        Button b = new Button(themedContext());
        b.setText(title);
        b.setOnClickListener(v -> action.run());
        return b;
    }
    private void addLanguage(LinearLayout row, String label, String code) {
        row.addView(button(label, () -> {
            if (recognizer != null) {
                status.setText("Finish or cancel the current recording first.");
                return;
            }
            language = code;
            begin();
        }), weighted());
    }

    @Override public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        if (restarting && visible) return;
        abort();
        visible = true;
        InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        InputMethodSubtype previous = imm.getLastInputMethodSubtype();
        language = "";
        if (previous != null) {
            String locale = previous.getLocale();
            if (locale != null && locale.startsWith("ru")) language = "ru";
            else if (locale != null && locale.startsWith("en")) language = "en";
        }
        long ticket = generation;
        main.post(() -> { if (visible && generation == ticket) begin(); });
    }

    private boolean allowedEditor() {
        EditorInfo info = getCurrentInputEditorInfo();
        if (info == null || info.inputType == InputType.TYPE_NULL) return false;
        int type = info.inputType & InputType.TYPE_MASK_CLASS;
        int variation = info.inputType & InputType.TYPE_MASK_VARIATION;
        if (type == InputType.TYPE_CLASS_TEXT) {
            return variation != InputType.TYPE_TEXT_VARIATION_PASSWORD
                && variation != InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                && variation != InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD;
        }
        return !(type == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD);
    }

    private void begin() {
        if (!visible || recognizer != null || status == null) return;
        if (!allowedEditor()) { status.setText("Voice typing is unavailable in this field."); return; }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            status.setText("Open TinyASR and grant microphone permission first.");
            return;
        }
        if (ModelStore.packs(this).isEmpty() || !ModelStore.hasVad(this)) {
            status.setText("Open TinyASR once to install bundled models.");
            return;
        }
        InputConnection target = getCurrentInputConnection();
        if (target == null) { status.setText("No active text field."); return; }
        final long ticket = ++generation;
        try {
            // Explicit component: never fall back to Google or a network engine.
            recognizer = SpeechRecognizer.createSpeechRecognizer(this,
                    new ComponentName(this, TinyAsrRecognitionService.class));
            stopping = false;
            preview.setText("");
            status.setText("Loading model… " + (language.isEmpty() ? "Auto" : language.toUpperCase(java.util.Locale.ROOT)));
            recognizer.setRecognitionListener(new RecognitionListener() {
                private boolean current() { return visible && generation == ticket && recognizer != null; }
                @Override public void onReadyForSpeech(Bundle b) { if (current()) status.setText("Listening…"); }
                @Override public void onBeginningOfSpeech() { if (current()) status.setText("Listening…"); }
                @Override public void onRmsChanged(float rms) {}
                @Override public void onBufferReceived(byte[] buffer) {}
                @Override public void onEndOfSpeech() { if (current()) status.setText("Finishing…"); }
                @Override public void onError(int error) { if (current()) fail("Recognition error " + error + ". Tap Speak to retry."); }
                @Override public void onResults(Bundle b) {
                    if (!current()) return;
                    String text = first(b);
                    abort();
                    // The generation is invalidated on input/view changes. Never insert into a new editor.
                    if (text.isEmpty()) { status.setText("No speech detected. Tap Speak to retry."); return; }
                    if (getCurrentInputConnection() != target) { status.setText("Text field changed. Nothing inserted."); return; }
                    boolean inserted = target.commitText(text, 1);
                    if (inserted) returnToKeyboard();
                    else status.setText("The text field refused insertion. Try again.");
                }
                @Override public void onPartialResults(Bundle b) { if (current()) preview.setText(first(b)); }
                @Override public void onEvent(int eventType, Bundle params) {}
            });
            Intent request = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            request.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            request.putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true);
            request.putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true);
            if (!language.isEmpty()) request.putExtra(RecognizerIntent.EXTRA_LANGUAGE, language);
            recognizer.startListening(request);
            main.postDelayed(timeout, 90000);
            updateButtons();
        } catch (RuntimeException e) { fail("Could not start TinyASR: " + e.getClass().getSimpleName()); }
    }
    private static String first(Bundle b) {
        if (b == null) return "";
        ArrayList<String> list = b.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
        return list == null || list.isEmpty() || list.get(0) == null ? "" : list.get(0).trim();
    }
    private void finishSpeech() {
        if (recognizer == null || stopping) return;
        stopping = true;
        updateButtons();
        status.setText("Finishing…");
        try { recognizer.stopListening(); } catch (RuntimeException e) { fail("Could not finish recognition."); }
    }
    private void updateButtons() {
        if (start != null) start.setEnabled(recognizer == null);
        if (stop != null) stop.setEnabled(recognizer != null && !stopping);
    }
    private void abort() {
        generation++;
        main.removeCallbacks(timeout);
        SpeechRecognizer old = recognizer;
        recognizer = null;
        stopping = false;
        if (old != null) {
            try { old.cancel(); } catch (RuntimeException ignored) {}
            try { old.destroy(); } catch (RuntimeException ignored) {}
        }
        updateButtons();
    }
    private void fail(String message) {
        abort();
        if (status != null) status.setText(message);
    }
    @SuppressWarnings("deprecation")
    private void returnToKeyboard() {
        InputMethodManager imm = (InputMethodManager)getSystemService(INPUT_METHOD_SERVICE);
        try {
            boolean switched;
            if (Build.VERSION.SDK_INT >= 28) switched = switchToPreviousInputMethod();
            else switched = imm.switchToLastInputMethod(getWindow().getWindow().getAttributes().token);
            if (!switched) imm.showInputMethodPicker();
        } catch (RuntimeException e) { imm.showInputMethodPicker(); }
    }
    @Override public void onFinishInputView(boolean finishingInput) {
        visible = false;
        abort();
        super.onFinishInputView(finishingInput);
    }
    @Override public void onFinishInput() {
        visible = false;
        abort();
        super.onFinishInput();
    }
    @Override public void onDestroy() {
        visible = false;
        abort();
        super.onDestroy();
    }
}
