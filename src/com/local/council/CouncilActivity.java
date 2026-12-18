package com.local.council;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.RecognizerIntent;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Council: several AI agents (Claude, ChatGPT, Gemini) answer the same question, read each
 * other's answers, improve their own, and one of them writes the final best answer.
 */
public class CouncilActivity extends Activity {

    // Shared look with the phone's other local apps: black, cards, the system accent colour.
    private static final int BG = Color.BLACK;
    private static final int CARD = Color.parseColor("#161616");
    private static final int CARD2 = Color.parseColor("#222222");
    private static final int LINE = Color.parseColor("#262626");
    private static final int FG = Color.WHITE;
    private static final int TEXT = Color.parseColor("#DEDEDE");
    private static final int DIM = Color.parseColor("#9A9A9A");
    private static final int BAD = Color.parseColor("#FF6B6B");
    private static final int VOICE = 41;
    private static final int MAX_HISTORY = 40;
    private static final int BEST = -1;
    private int accent;

    private final ExecutorService pool = Executors.newFixedThreadPool(4);
    private final ExecutorService runner = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private float dp;
    private Vault vault;
    private TextView title;
    private TextView back;
    private LinearLayout content;
    private ScrollView scroll;
    private LinearLayout composer;
    private LinearLayout tabs;
    private int tab;              // 0 Ask, 1 Agents, 2 History
    private String sub;           // open sub-screen (edit agent, history item), or null

    private String draft = "";
    private int rounds = 2;
    private String judgeId;
    private volatile boolean running;
    private volatile int runToken;
    private JSONObject lastRun;   // the run shown on the Ask screen
    private int view = BEST;      // which part of the run is shown: BEST or a round index
    private boolean userPicked;   // the person chose a section; don't jump while answers arrive
    private EditText question;

    // ---- life cycle ------------------------------------------------------------------------------

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        dp = getResources().getDisplayMetrics().density;
        accent = Build.VERSION.SDK_INT >= 31 ? getColor(android.R.color.system_accent1_200) : Color.parseColor("#2FD3B5");
        vault = new Vault(this);
        Providers.ctx = getApplicationContext();
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(Color.parseColor("#0D0D0D"));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(BG);
        page.setFitsSystemWindows(true);

        // iOS-style: "‹ Previous screen" in the accent colour above a large bold title.
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setPaddingRelative(px(8), px(8), px(20), px(6));
        back = text(getString(R.string.back_to, getString(R.string.app_name)), 16, accent);
        back.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        back.setGravity(Gravity.CENTER_VERTICAL);
        back.setMinHeight(px(44));
        back.setPaddingRelative(px(8), 0, px(12), 0);
        back.setContentDescription(getString(R.string.back));
        back.setOnClickListener(v -> onBackPressed());
        back.setVisibility(View.GONE);
        head.addView(back, new LinearLayout.LayoutParams(-2, -2));
        title = text(getString(R.string.app_name), 30, FG);
        title.setTextDirection(View.TEXT_DIRECTION_LOCALE);   // a Latin app name still lines up with the language
        title.setPaddingRelative(px(12), px(8), 0, 0);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        head.addView(title, new LinearLayout.LayoutParams(-1, -2));
        page.addView(head);

        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(px(20), px(4), px(20), px(24));
        scroll.addView(content);
        page.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));

        composer = new LinearLayout(this);
        composer.setOrientation(LinearLayout.VERTICAL);
        composer.setPadding(px(12), px(6), px(12), px(8));
        composer.setBackgroundColor(BG);
        page.addView(composer, new LinearLayout.LayoutParams(-1, -2));

        tabs = new LinearLayout(this);
        tabs.setBackgroundColor(Color.parseColor("#0D0D0D"));
        tabs.setPadding(0, px(6), 0, px(6));
        page.addView(tabs, new LinearLayout.LayoutParams(-1, -2));
        setContentView(page);
        A11y.watch(this);

        seed();
        judgeId = prefs().getString("judge", null);
        rounds = prefs().getInt("rounds", 2);
        show(0);
    }

    @Override
    protected void onDestroy() {
        runToken++;
        pool.shutdownNow();
        runner.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (sub != null) {
            sub = null;
            show(tab);
        } else if (tab != 0) {
            show(0);
        } else {
            super.onBackPressed();
        }
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("council", MODE_PRIVATE);
    }

    // ---- agents store ----------------------------------------------------------------------------

    private void seed() {
        if (prefs().contains("agents")) return;
        JSONArray a = new JSONArray();
        try {
            a.put(agent("Claude", Providers.CLAUDE, "claude-opus-5-5", getString(R.string.role_claude)));
            a.put(agent("ChatGPT", Providers.OPENAI, "", getString(R.string.role_chatgpt)));
            a.put(agent("Gemini", Providers.GEMINI, "", getString(R.string.role_gemini)));
        } catch (Exception ignored) {
        }
        saveAgents(a);
    }

    private static JSONObject agent(String name, String provider, String model, String role) throws Exception {
        return new JSONObject().put("id", UUID.randomUUID().toString()).put("name", name)
                .put("provider", provider).put("model", model).put("role", role).put("on", true);
    }

    private JSONArray agents() {
        try {
            return new JSONArray(prefs().getString("agents", "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void saveAgents(JSONArray a) {
        prefs().edit().putString("agents", a.toString()).apply();
    }

    /** Why an agent can't run yet, or null if it's ready. */
    private String problem(JSONObject a) {
        if (!vault.has(a.optString("provider"))) return getString(R.string.needs_key, Providers.name(a.optString("provider")));
        if (a.optString("model").isEmpty()) return getString(R.string.pick_model);
        return null;
    }

    private List<JSONObject> readyAgents() {
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = agents();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && o.optBoolean("on") && problem(o) == null) out.add(o);
        }
        return out;
    }

    private String providerOf(String agentName) {
        JSONArray a = agents();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && agentName.equals(o.optString("name"))) return o.optString("provider");
        }
        return "";
    }

    // ---- helpers ---------------------------------------------------------------------------------

    private int px(float v) {
        return Math.round(v * dp);
    }

    private TextView text(String s, float size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private GradientDrawable round(int color, float r) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(r);
        return d;
    }

    private static int alpha(int c, float a) {
        return Color.argb(Math.round(a * 255), Color.red(c), Color.green(c), Color.blue(c));
    }

    /** Each provider has its own soft colour so answers are easy to tell apart. */
    private int tint(String provider) {
        switch (provider) {
            case Providers.CLAUDE: return Color.parseColor("#F0A07A");
            case Providers.OPENAI: return Color.parseColor("#7FD8A8");
            case Providers.GEMINI: return Color.parseColor("#8AB4FF");
            default: return accent;
        }
    }

    private TextView avatar(String name, String provider, int size) {
        TextView a = text(name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.ROOT), size * 0.42f, tint(provider));
        a.setTypeface(Typeface.DEFAULT_BOLD);
        a.setGravity(Gravity.CENTER);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(alpha(tint(provider), 0.18f));
        a.setBackground(d);
        a.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        a.setLayoutParams(new LinearLayout.LayoutParams(px(size), px(size)));
        return a;
    }

    private TextView label(String s) {
        TextView t = text(s, 13, DIM);
        t.setPaddingRelative(px(4), px(20), 0, px(8));
        content.addView(t);
        return t;
    }

    private TextView note(String s) {
        TextView t = text(s, 12, DIM);
        t.setPadding(px(4), px(12), px(4), 0);
        t.setLineSpacing(0, 1.15f);
        content.addView(t);
        return t;
    }

    private EditText input(String hint, String value, int minLines) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(value);
        e.setTextColor(FG);
        e.setHintTextColor(Color.parseColor("#8E8E93"));
        e.setTextSize(15);
        e.setBackground(round(CARD, px(16)));
        e.setPadding(px(14), px(12), px(14), px(12));
        if (minLines > 1) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                    | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(minLines);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        }
        return e;
    }

    private TextView button(String s, boolean primary) {
        TextView t = text(s, 14, primary ? Color.BLACK : FG);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(18), px(11), px(18), px(11));
        t.setBackground(round(primary ? accent : CARD2, px(22)));
        t.setMinHeight(px(44));
        return t;
    }

    private TextView chip(String s, boolean on) {
        TextView t = text(s, 13, on ? Color.BLACK : TEXT);
        t.setGravity(Gravity.CENTER);
        t.setPadding(px(14), px(8), px(14), px(8));
        t.setBackground(round(on ? accent : CARD2, px(18)));
        t.setMinHeight(px(38));
        if (on) t.setContentDescription(getString(R.string.selected_cd, s));
        return t;
    }

    private LinearLayout chipRow(ViewGroupAdder target, View... vs) {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        for (View v : vs) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(px(8));
            r.addView(v, lp);
        }
        hs.addView(r);
        target.add(hs);
        return r;
    }

    private interface ViewGroupAdder {
        void add(View v);
    }

    private void add(View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, px(8), 0, 0);
        content.addView(v, lp);
    }

    private LinearLayout card() {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setBackground(round(CARD, px(20)));
        b.setPadding(px(16), px(14), px(16), px(14));
        add(b);
        return b;
    }

    private View divider() {
        View d = new View(this);
        d.setBackgroundColor(LINE);
        d.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, px(0.7f))));
        return d;
    }

    private TextView md(String s, float size) {
        TextView t = text("", size, TEXT);
        t.setText(Markdown.render(s, accent, Color.parseColor("#262626"), dp));
        t.setLineSpacing(0, 1.2f);
        return t;
    }

    /** Copies s; done is the message shown afterwards (null for none). */
    private void copy(String s, String done) {
        getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), s));
        if (done != null) toast(done);
    }

    private void share(String s) {
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, s);
        startActivity(Intent.createChooser(i, getString(R.string.share_answer)));
    }

    /** A date format laid out the way the phone's language writes it (skeleton like "EEEdMMMHHmm"). */
    private static SimpleDateFormat dateFormat(String skeleton) {
        return new SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton),
                Locale.getDefault());
    }

    private void hideKeyboard() {
        View f = getCurrentFocus();
        if (f != null) getSystemService(InputMethodManager.class).hideSoftInputFromWindow(f.getWindowToken(), 0);
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    private void pick(String heading, String[] items, int selected, java.util.function.IntConsumer then) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(heading)
                .setSingleChoiceItems(items, selected, (d, w) -> {
                    d.dismiss();
                    then.accept(w);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ---- screens ---------------------------------------------------------------------------------

    private void show(int t) {
        dropDrafts();
        if (question != null) draft = question.getText().toString();
        question = null;
        tab = t;
        sub = null;
        content.removeAllViews();
        composer.removeAllViews();
        composer.setVisibility(View.GONE);
        back.setVisibility(View.GONE);
        drawTabs();
        if (t == 0) askScreen();
        else if (t == 1) agentsScreen();
        else historyScreen();
        scroll.scrollTo(0, 0);
    }

    private void openSub(String name, String heading) {
        if (question != null) draft = question.getText().toString();
        question = null;
        sub = name;
        hideKeyboard();
        content.removeAllViews();
        composer.removeAllViews();
        composer.setVisibility(View.GONE);
        back.setText(getString(R.string.back_to, tab == 0 ? getString(R.string.app_name) : tabNames()[tab]));
        back.setVisibility(View.VISIBLE);
        title.setText(heading);
        scroll.scrollTo(0, 0);
    }

    private String[] tabNames() {
        return new String[]{getString(R.string.tab_ask), getString(R.string.tab_agents), getString(R.string.tab_history)};
    }

    private void drawTabs() {
        tabs.removeAllViews();
        String[] names = tabNames();
        title.setText(tab == 0 ? getString(R.string.app_name) : names[tab]);
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            TextView b = text(names[i], 15, i == tab ? FG : DIM);
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, px(10), 0, px(10));
            if (i == tab) b.setTypeface(Typeface.DEFAULT_BOLD);
            View bar = new View(this);
            bar.setBackground(round(i == tab ? accent : Color.TRANSPARENT, px(2)));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setGravity(Gravity.CENTER_HORIZONTAL);
            col.addView(b, new LinearLayout.LayoutParams(-1, -2));
            col.addView(bar, new LinearLayout.LayoutParams(px(24), px(3)));
            TabIcons.apply(col, new String[]{"bubble", "people", "clock"}[i], accent);
            col.setContentDescription(i == tab ? getString(R.string.selected_cd, names[i]) : names[i]);
            col.setOnClickListener(v -> {
                if (idx != tab || sub != null) show(idx);
            });
            tabs.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        }
    }

    // ---- Ask -------------------------------------------------------------------------------------

    private void askScreen() {
        List<JSONObject> ready = readyAgents();
        if (ready.isEmpty()) {
            LinearLayout c = card();
            c.addView(text(getString(R.string.setup_title), 18, FG));
            TextView t = text(getString(R.string.setup_body), 14, DIM);
            t.setLineSpacing(0, 1.15f);
            t.setPadding(0, px(6), 0, px(14));
            c.addView(t);
            TextView go = button(getString(R.string.setup_button), true);
            go.setOnClickListener(v -> show(1));
            c.addView(go, new LinearLayout.LayoutParams(-2, -2));
            if (lastRun != null) renderRun(lastRun, true);
            return;
        }

        if (lastRun == null) welcome(ready);
        else renderRun(lastRun, true);
        drawComposer(ready);
    }

    private void welcome(List<JSONObject> ready) {
        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(px(4), px(28), px(4), px(8));
        LinearLayout faces = new LinearLayout(this);
        for (JSONObject a : ready) {
            TextView av = avatar(a.optString("name"), a.optString("provider"), 44);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(44), px(44));
            lp.setMarginEnd(px(8));
            faces.addView(av, lp);
        }
        hero.addView(faces);
        TextView h = text(getString(R.string.welcome_title), 26, FG);
        h.setPadding(0, px(18), 0, px(6));
        hero.addView(h);
        List<String> names = new ArrayList<>();
        for (JSONObject a : ready) names.add(a.optString("name"));
        String who = android.icu.text.ListFormatter.getInstance().format(names); // "A, B and C" in the phone's language
        TextView s = text(getString(ready.size() > 1 ? R.string.welcome_many : R.string.welcome_one, who), 15, DIM);
        s.setLineSpacing(0, 1.15f);
        hero.addView(s);
        add(hero);

        label(getString(R.string.try_asking));
        for (String ex : getResources().getStringArray(R.array.examples)) {
            TextView e = text(ex, 14, TEXT);
            e.setBackground(round(CARD, px(16)));
            e.setPadding(px(16), px(13), px(16), px(13));
            e.setOnClickListener(v -> {
                if (question != null) {
                    question.setText(ex);
                    question.setSelection(ex.length());
                    question.requestFocus();
                }
            });
            add(e);
        }
    }

    private void drawComposer(List<JSONObject> ready) {
        composer.setVisibility(View.VISIBLE);
        // Options: discussion depth and who writes the final answer.
        String[] rl = getResources().getStringArray(R.array.discussion_options);
        TextView r = chip(getString(R.string.discussion_chip, rl[rounds - 1]), false);
        r.setContentDescription(getString(R.string.discussion_cd, rl[rounds - 1]));
        r.setOnClickListener(v -> pick(getString(R.string.discussion_title), rl, rounds - 1, w -> {
            rounds = w + 1;
            prefs().edit().putInt("rounds", rounds).apply();
            show(0);
        }));
        List<View> opts = new ArrayList<>();
        opts.add(r);
        if (ready.size() > 1) {
            JSONObject j = judge(ready);
            String[] names = new String[ready.size()];
            int sel = 0;
            for (int i = 0; i < ready.size(); i++) {
                names[i] = ready.get(i).optString("name");
                if (ready.get(i).optString("id").equals(j.optString("id"))) sel = i;
            }
            TextView jc = chip(getString(R.string.final_by_chip, j.optString("name")), false);
            jc.setContentDescription(getString(R.string.final_by_cd, j.optString("name")));
            jc.setOnClickListener(v -> pick(getString(R.string.final_by_title), names, Math.max(0, java.util.Arrays.asList(names).indexOf(j.optString("name"))), w -> {
                judgeId = ready.get(w).optString("id");
                prefs().edit().putString("judge", judgeId).apply();
                show(0);
            }));
            opts.add(jc);
        }
        chipRow(v -> {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, 0, 0, px(8));
            lp.setMarginStart(px(4));
            composer.addView(v, lp);
        }, opts.toArray(new View[0]));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.BOTTOM);
        bar.setBackground(round(CARD, px(26)));
        bar.setPadding(px(6), px(4), px(6), px(4));
        TextView mic = icon("🎤", false);
        mic.setContentDescription(getString(R.string.mic_cd));
        mic.setOnClickListener(v -> listen());
        bar.addView(mic);
        question = new EditText(this);
        question.setHint(lastRun == null ? R.string.hint_ask : R.string.hint_ask_another);
        question.setText(draft);
        question.setTextColor(FG);
        question.setHintTextColor(Color.parseColor("#8E8E93"));
        question.setTextSize(15);
        question.setBackground(null);
        question.setPadding(px(6), px(10), px(6), px(10));
        question.setMaxLines(5);
        question.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        bar.addView(question, new LinearLayout.LayoutParams(0, -2, 1));
        TextView send = icon(running ? "■" : "↑", true);
        send.setContentDescription(getString(running ? R.string.stop : R.string.ask_council));
        send.setOnClickListener(v -> {
            if (running) {
                runToken++;
                running = false;
                toast(getString(R.string.stopped));
                show(0);
            } else {
                start();
            }
        });
        bar.addView(send);
        composer.addView(bar, new LinearLayout.LayoutParams(-1, -2));
    }

    private TextView icon(String s, boolean primary) {
        TextView t = text(s, primary ? 20 : 18, primary ? Color.BLACK : FG);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setGravity(Gravity.CENTER);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(primary ? accent : Color.TRANSPARENT);
        t.setBackground(d);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(44), px(44));
        lp.setMargins(px(2), px(2), px(2), px(2));
        t.setLayoutParams(lp);
        return t;
    }

    private JSONObject judge(List<JSONObject> ready) {
        for (JSONObject a : ready) if (a.optString("id").equals(judgeId)) return a;
        for (JSONObject a : ready) if (Providers.CLAUDE.equals(a.optString("provider"))) return a;
        return ready.get(0);
    }

    private void listen() {
        Intent i = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.ask_council));
        try {
            startActivityForResult(i, VOICE);
        } catch (ActivityNotFoundException e) {
            toast(getString(R.string.no_speech));
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != VOICE || res != RESULT_OK || data == null) return;
        ArrayList<String> r = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (r == null || r.isEmpty()) return;
        String said = r.get(0);
        if (question != null) {
            String now = question.getText().toString().trim();
            question.setText(now.isEmpty() ? said : now + " " + said);
            question.setSelection(question.getText().length());
        } else {
            draft = draft.isEmpty() ? said : draft + " " + said;
        }
    }

    // ---- running a discussion --------------------------------------------------------------------

    private static final String BASE =
            "You are %s, one of several AI agents in a council that answers a person's question together. "
            + "Your role: %s\nWrite in plain language. Use short Markdown (headings, bullets) only where it helps.\n"
            + "Reply in the same language as the person's question.";

    private void start() {
        String q = question == null ? draft : question.getText().toString().trim();
        if (q.isEmpty()) {
            toast(getString(R.string.empty_question));
            return;
        }
        hideKeyboard();
        draft = "";
        List<JSONObject> ready = readyAgents();
        JSONObject judge = judge(ready);
        final int token = ++runToken;
        running = true;
        view = 0;
        userPicked = false;
        try {
            lastRun = new JSONObject().put("time", System.currentTimeMillis()).put("question", q)
                    .put("rounds", rounds).put("judge", judge.optString("name")).put("transcript", new JSONArray());
        } catch (Exception ignored) {
        }
        final JSONObject run = lastRun;
        final int nRounds = rounds;
        show(0);
        runner.execute(() -> discuss(token, run, q, ready, judge, nRounds));
    }

    private void discuss(int token, JSONObject run, String q, List<JSONObject> agents, JSONObject judge, int nRounds) {
        try {
            JSONArray transcript = run.getJSONArray("transcript");
            JSONObject[] latest = new JSONObject[agents.size()]; // each agent's newest good answer
            for (int r = 1; r <= nRounds; r++) {
                if (token != runToken) return;
                JSONArray round = new JSONArray();
                for (JSONObject a : agents) round.put(new JSONObject().put("name", a.optString("name")).put("pending", true));
                synchronized (run) {
                    transcript.put(round);
                }
                if (!userPicked) view = r - 1;
                post(token);

                final JSONObject[] prev = latest.clone();
                final int roundNo = r;
                CountDownLatch done = new CountDownLatch(agents.size());
                for (int i = 0; i < agents.size(); i++) {
                    final int idx = i;
                    final JSONObject a = agents.get(i);
                    if (r > 1 && prev[i] == null) { // failed earlier: sit this round out
                        synchronized (run) {
                            round.put(idx, new JSONObject().put("name", a.optString("name")).put("error", getString(R.string.skipped)));
                        }
                        done.countDown();
                        continue;
                    }
                    pool.execute(() -> {
                        try {
                            String sys = String.format(BASE, a.optString("name"), a.optString("role"));
                            String user = roundNo == 1 ? q : reviewPrompt(q, idx, agents, prev);
                            Providers.Reply rep = Providers.ask(a.optString("provider"),
                                    vault.get(a.optString("provider")), a.optString("model"), sys, user);
                            JSONObject cell = new JSONObject().put("name", a.optString("name")).put("ms", rep.ms);
                            if (rep.error != null) cell.put("error", rep.error);
                            else cell.put("text", rep.text);
                            synchronized (run) {
                                round.put(idx, cell);
                            }
                            post(token);
                        } catch (Exception ignored) {
                        } finally {
                            done.countDown();
                        }
                    });
                }
                done.await();
                if (token != runToken) return;
                int good = 0;
                for (int i = 0; i < agents.size(); i++) {
                    JSONObject cell = round.optJSONObject(i);
                    if (cell != null && cell.has("text")) {
                        latest[i] = cell;
                        good++;
                    }
                }
                if (good == 0) break;
                if (good == 1 && agents.size() > 1 && r == 1) break; // nothing to discuss with one answer
            }

            if (token != runToken) return;
            List<String> answers = new ArrayList<>();
            for (int i = 0; i < agents.size(); i++) {
                if (latest[i] != null) answers.add("### " + agents.get(i).optString("name") + "\n" + latest[i].optString("text"));
            }
            if (!userPicked) view = BEST;
            if (answers.isEmpty()) {
                run.put("final_error", getString(R.string.no_agent_answered));
            } else if (answers.size() == 1) {
                for (JSONObject l : latest) if (l != null) {
                    run.put("final", finalText(l.optString("text")));
                    run.put("final_by", l.optString("name"));
                }
            } else {
                run.put("final_pending", true);
                post(token);
                String sys = String.format(BASE, judge.optString("name"), "Judge. " + judge.optString("role"));
                StringBuilder u = new StringBuilder();
                u.append("The person asked:\n\n").append(q).append("\n\nAfter discussing it, the council's final answers are:\n\n");
                for (String s : answers) u.append(s).append("\n\n");
                u.append("Write the single best answer for the person. Keep what the answers agree on and what is "
                        + "best argued; fix anything wrong; settle disagreements with a clear call. Do not mention the "
                        + "council or the agents in the answer itself. After the answer, add a short section titled "
                        + "\"Where they differed\" with at most 3 bullets, or \"They agreed\" if there were no real differences.");
                Providers.Reply rep = Providers.ask(judge.optString("provider"), vault.get(judge.optString("provider")),
                        judge.optString("model"), sys, u.toString());
                run.remove("final_pending");
                if (rep.error != null) run.put("final_error", getString(R.string.judge_failed, judge.optString("name"), rep.error));
                else run.put("final", rep.text).put("final_by", judge.optString("name")).put("final_ms", rep.ms);
            }
            if (token != runToken) return;
            saveHistory(run);
        } catch (InterruptedException e) {
            return;
        } catch (Exception e) {
            try {
                run.put("final_error", getString(R.string.went_wrong, String.valueOf(e.getMessage())));
            } catch (Exception ignored) {
            }
        }
        main.post(() -> {
            if (token != runToken) return;
            running = false;
            if (tab == 0 && sub == null) {
                show(0);
                scroll.performHapticFeedback(HapticFeedbackConstants.CONFIRM);
            }
        });
    }

    /** With one agent, its review-round answer has an "Improved answer" part: show just that. */
    private static String finalText(String s) {
        int i = s.indexOf("Improved answer");
        if (i < 0) return s;
        int nl = s.indexOf('\n', i);
        return nl < 0 ? s : s.substring(nl + 1).trim();
    }

    private static String reviewPrompt(String q, int myIdx, List<JSONObject> agents, JSONObject[] prev) {
        StringBuilder u = new StringBuilder();
        u.append("The person asked:\n\n").append(q).append("\n\nYour previous answer:\n\n")
                .append(prev[myIdx].optString("text")).append("\n\nThe other agents answered:\n\n");
        for (int i = 0; i < agents.size(); i++) {
            if (i == myIdx || prev[i] == null) continue;
            u.append("### ").append(agents.get(i).optString("name")).append("\n").append(prev[i].optString("text")).append("\n\n");
        }
        u.append("Read the other answers critically. First, in 2-4 bullets under \"Review\", say what they got right that you "
                + "missed and what they got wrong. Then, under \"Improved answer\", give your best complete answer, "
                + "keeping what was right in yours and adopting what was better in theirs. Don't agree just to agree. "
                + "Keep the two headings \"Review\" and \"Improved answer\" exactly as written, in English.");
        return u.toString();
    }

    private void post(int token) {
        main.post(() -> {
            if (token != runToken || tab != 0 || sub != null) return;
            int y = scroll.getScrollY(); // keep the reader's place while answers arrive
            show(0);
            scroll.post(() -> scroll.scrollTo(0, y));
        });
    }

    // ---- showing a run ---------------------------------------------------------------------------

    private void renderRun(JSONObject run, boolean live) {
        JSONArray t;
        synchronized (run) {
            try {
                t = new JSONArray(run.optJSONArray("transcript").toString()); // a stable copy to draw from
            } catch (Exception e) {
                return;
            }
        }

        // The question, as a message bubble.
        LinearLayout qwrap = new LinearLayout(this);
        qwrap.setGravity(Gravity.END);
        TextView qt = text(run.optString("question"), 15, FG);
        qt.setTextIsSelectable(true);
        qt.setLineSpacing(0, 1.15f);
        qt.setBackground(round(alpha(accent, 0.16f), px(20)));
        qt.setPadding(px(16), px(12), px(16), px(12));
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(-2, -2);
        qlp.setMarginStart(px(48));
        qwrap.addView(qt, qlp);
        add(qwrap);
        TextView when = text(dateFormat("EEEdMMMHHmm").format(new Date(run.optLong("time"))), 11, DIM);
        when.setGravity(Gravity.END);
        when.setPaddingRelative(0, px(4), px(6), 0);
        content.addView(when, new LinearLayout.LayoutParams(-1, -2));

        // Who is doing what, at a glance.
        JSONArray latest = t.length() > 0 ? t.optJSONArray(t.length() - 1) : null;
        if (latest != null) {
            LinearLayout strip = new LinearLayout(this);
            strip.setOrientation(LinearLayout.VERTICAL);
            strip.setBackground(round(CARD, px(18)));
            strip.setPadding(px(14), px(10), px(14), px(10));
            for (int i = 0; i < latest.length(); i++) {
                JSONObject cell = latest.optJSONObject(i);
                if (cell == null) continue;
                LinearLayout r = new LinearLayout(this);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(0, px(4), 0, px(4));
                r.addView(avatar(cell.optString("name"), providerOf(cell.optString("name")), 26));
                TextView n = text(cell.optString("name"), 14, FG);
                n.setPaddingRelative(px(10), 0, 0, 0);
                r.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
                String state;
                int color;
                if (cell.optBoolean("pending")) {
                    state = getString(t.length() == 1 ? R.string.answering : R.string.reviewing);
                    color = DIM;
                    ProgressBar p = new ProgressBar(this);
                    p.setIndeterminateTintList(ColorStateList.valueOf(accent));
                    r.addView(p, new LinearLayout.LayoutParams(px(16), px(16)));
                } else if (cell.has("error")) {
                    state = getString(R.string.failed);
                    color = BAD;
                } else {
                    state = getString(R.string.done_in, (cell.optLong("ms") / 100) / 10.0);
                    color = accent;
                }
                TextView st = text(state, 13, color);
                st.setPaddingRelative(px(8), 0, 0, 0);
                r.addView(st);
                strip.addView(r);
            }
            if (run.has("final_pending")) {
                TextView fp = text(getString(R.string.judge_writing, run.optString("judge")), 13, DIM);
                fp.setPadding(0, px(6), 0, px(2));
                strip.addView(fp);
            }
            add(strip);
        }

        // Sections: best answer and each round.
        boolean hasFinal = run.has("final") || run.has("final_pending") || run.has("final_error");
        int shown = live ? view : (hasFinal ? BEST : t.length() - 1);
        if (shown == BEST && !hasFinal) shown = Math.max(0, t.length() - 1);
        if (shown >= t.length()) shown = Math.max(0, t.length() - 1);
        List<View> segs = new ArrayList<>();
        if (hasFinal) {
            TextView s = chip(getString(R.string.best_answer), shown == BEST);
            s.setOnClickListener(v -> section(run, BEST, live));
            segs.add(s);
        }
        for (int r = 0; r < t.length(); r++) {
            final int rr = r;
            TextView s = chip(r == 0 ? getString(R.string.first_answers) : getString(R.string.review_n, Math.min(r, 2)), shown == r);
            s.setOnClickListener(v -> section(run, rr, live));
            segs.add(s);
        }
        if (segs.size() > 1) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(0, px(14), 0, px(2));
            chipRow(v -> content.addView(v, lp), segs.toArray(new View[0]));
        }

        if (shown == BEST) bestCard(run);
        else {
            JSONArray round = t.optJSONArray(shown);
            if (round != null) for (int i = 0; i < round.length(); i++) {
                JSONObject cell = round.optJSONObject(i);
                if (cell != null) answerCard(run, cell, shown, i);
            }
        }
    }

    private void section(JSONObject run, int which, boolean live) {
        if (live) {
            view = which;
            userPicked = true;
            int y = scroll.getScrollY();
            show(0);
            scroll.post(() -> scroll.scrollTo(0, y));
        } else {
            openRun(run, which);
        }
    }

    private void bestCard(JSONObject run) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = round(CARD, px(20));
        bg.setStroke(px(1.2f), alpha(accent, 0.7f));
        c.setBackground(bg);
        c.setPadding(px(16), px(14), px(16), px(14));
        add(c);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        String by = run.optString("final_by", run.optString("judge"));
        top.addView(avatar(by, providerOf(by), 26));
        TextView h = text(getString(run.has("final_by") && !by.equals(run.optString("judge")) ? R.string.answer_from : R.string.best_answer_by, by), 13, DIM);
        h.setPaddingRelative(px(10), 0, 0, 0);
        top.addView(h);
        c.addView(top);
        if (run.has("final")) {
            TextView ft = md(run.optString("final"), 15);
            ft.setTextIsSelectable(true);
            ft.setPadding(0, px(10), 0, 0);
            c.addView(ft);
            c.addView(divider(), dividerLp());
            LinearLayout acts = new LinearLayout(this);
            TextView cp = button(getString(R.string.copy), false);
            cp.setOnClickListener(v -> copy(Markdown.plain(run.optString("final")), getString(R.string.copied_answer)));
            TextView sh = button(getString(R.string.share), false);
            sh.setOnClickListener(v -> share(Markdown.plain(run.optString("final"))));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMarginEnd(px(8));
            acts.addView(cp, lp);
            acts.addView(sh, new LinearLayout.LayoutParams(lp));
            acts.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            acts.addView(reportLink(run, new JSONObject[]{run}, by, run.optString("final")), new LinearLayout.LayoutParams(-2, -2));
            c.addView(acts);
        } else if (run.has("final_pending")) {
            TextView p = text(getString(R.string.writing_best), 14, DIM);
            p.setPadding(0, px(10), 0, 0);
            c.addView(p);
        } else {
            TextView e = text(run.optString("final_error"), 14, BAD);
            e.setPadding(0, px(10), 0, 0);
            c.addView(e);
        }
    }

    // ---- reporting AI answers (Google Play's generative AI policy) ------------------------------

    /** Where reports go: the developer's public contact address (fill in before release). */
    static final String REPORT_TO = "mohdbasit972+apps@gmail.com";

    /**
     * Report reasons in English, for the email to the developer and the saved flag. The person picks from
     * R.array.report_reasons, which has the same reasons in the same order in their language.
     */
    private static final String[] REASONS = {"Harmful or dangerous", "Hateful or harassing", "Sexual content",
            "False or misleading", "Something else"};

    /** "Report" on an answer; after a report it reads "Reported". The flag is kept in the run's history. */
    private static JSONObject savedCell(JSONObject run, int round, int index) {
        synchronized (run) {
            JSONArray t = run.optJSONArray("transcript");
            JSONArray r = t == null ? null : t.optJSONArray(round);
            return r == null ? null : r.optJSONObject(index);
        }
    }

    private TextView reportLink(JSONObject run, JSONObject[] holders, String agent, String answer) {
        boolean done = holders[0].optBoolean("reported");
        TextView t = text(getString(done ? R.string.reported : R.string.report), 13, DIM);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setMinHeight(px(48));
        t.setPaddingRelative(px(12), 0, px(4), 0);
        t.setContentDescription(getString(done ? R.string.reported_cd : R.string.report_cd, agent));
        if (!done) t.setOnClickListener(v -> pick(getString(R.string.report_question),
                getResources().getStringArray(R.array.report_reasons), -1, w ->
                sendReport(run, holders, agent, answer, REASONS[w], t)));
        return t;
    }

    private void sendReport(JSONObject run, JSONObject[] holders, String agent, String answer, String reason, TextView link) {
        String body = "Reason: " + reason + "\n"
                + "Agent: " + agent + " (" + providerOf(agent) + ")\n\n"
                + "Question:\n" + run.optString("question") + "\n\n"
                + "Answer:\n" + Markdown.plain(answer) + "\n\n"
                + "Anything else you'd like to add:\n";
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.report_confirm_title)
                .setMessage(R.string.report_confirm_body)
                .setPositiveButton(R.string.write_email, (d, w) -> {
                    Intent i = new Intent(Intent.ACTION_SENDTO, android.net.Uri.parse("mailto:" + REPORT_TO))
                            .putExtra(Intent.EXTRA_SUBJECT, "Council: reported answer (" + reason + ")")
                            .putExtra(Intent.EXTRA_TEXT, body);
                    try {
                        startActivity(i);
                    } catch (android.content.ActivityNotFoundException e) {
                        copy(body, getString(R.string.no_email_app));
                    }
                    synchronized (run) {
                        for (JSONObject h : holders) {
                            if (h == null) continue;
                            try {
                                h.put("reported", true).put("reported_reason", reason);
                            } catch (org.json.JSONException e) {
                                // only the label is affected
                            }
                        }
                    }
                    updateHistory(run);
                    link.setText(R.string.reported);
                    link.setContentDescription(getString(R.string.reported_cd, agent));
                    link.setOnClickListener(null);
                    link.setClickable(false);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private LinearLayout.LayoutParams dividerLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, px(0.7f)));
        lp.setMargins(0, px(14), 0, px(10));
        return lp;
    }

    /** One agent's answer; round and index find the same answer in the saved run (cell is a drawing copy). */
    private void answerCard(JSONObject run, JSONObject cell, int round, int index) {
        LinearLayout c = card();
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(avatar(cell.optString("name"), providerOf(cell.optString("name")), 26));
        TextView n = text(cell.optString("name"), 15, FG);
        n.setTypeface(Typeface.DEFAULT_BOLD);
        n.setPaddingRelative(px(10), 0, 0, 0);
        top.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
        String meta = cell.optBoolean("pending") ? getString(R.string.working)
                : cell.has("ms") ? getString(R.string.seconds, (cell.optLong("ms") / 100) / 10.0) : "";
        top.addView(text(meta, 12, DIM));
        c.addView(top);
        if (cell.has("error")) {
            TextView e = text(cell.optString("error"), 14, BAD);
            e.setPadding(0, px(8), 0, 0);
            c.addView(e);
        } else if (cell.has("text")) {
            final String full = cell.optString("text");
            TextView body = md(full, 14);
            body.setPadding(0, px(8), 0, 0);
            body.setMaxLines(10);
            body.setEllipsize(TextUtils.TruncateAt.END);
            c.addView(body);
            LinearLayout foot = new LinearLayout(this);
            foot.setGravity(Gravity.CENTER_VERTICAL);
            TextView more = text(getString(R.string.show_more), 13, accent);
            more.setTypeface(Typeface.DEFAULT_BOLD);
            more.setGravity(Gravity.CENTER_VERTICAL);
            more.setMinHeight(px(48));
            foot.addView(more, new LinearLayout.LayoutParams(-2, -2));
            foot.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
            foot.addView(reportLink(run, new JSONObject[]{cell, savedCell(run, round, index)}, cell.optString("name"), full), new LinearLayout.LayoutParams(-2, -2));
            c.addView(foot);
            body.post(() -> {
                if (body.getLayout() == null || body.getLayout().getEllipsisCount(body.getLineCount() - 1) == 0
                        && body.getLineCount() < 10) more.setVisibility(View.INVISIBLE);
            });
            View.OnClickListener toggle = v -> {
                boolean open = body.getMaxLines() > 10;
                body.setMaxLines(open ? 10 : Integer.MAX_VALUE);
                body.setTextIsSelectable(!open);
                more.setText(open ? R.string.show_more : R.string.show_less);
            };
            more.setOnClickListener(toggle);
            c.setOnClickListener(toggle);
            c.setOnLongClickListener(v -> {
                copy(Markdown.plain(full), getString(R.string.copied_answer_from, cell.optString("name")));
                return true;
            });
        } else {
            TextView w = text("…", 14, DIM);
            w.setPadding(0, px(8), 0, 0);
            c.addView(w);
        }
    }

    // ---- Agents ----------------------------------------------------------------------------------

    private void agentsScreen() {
        label(getString(R.string.tab_agents));
        JSONArray a = agents();
        LinearLayout list = card();
        list.setPaddingRelative(px(14), px(4), px(10), px(4));
        boolean first = true;
        for (int i = 0; i < a.length(); i++) {
            final JSONObject o = a.optJSONObject(i);
            if (o == null) continue;
            if (!first) list.addView(divider());
            first = false;
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, px(12), 0, px(12));
            r.addView(avatar(o.optString("name"), o.optString("provider"), 40));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPaddingRelative(px(12), 0, px(8), 0);
            col.addView(text(o.optString("name"), 16, FG));
            String model = o.optString("model");
            TextView sub = text(model.isEmpty() ? Providers.name(o.optString("provider")) : model, 12, DIM);
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(sub);
            String prob = problem(o);
            if (o.optBoolean("on") && prob != null) col.addView(text(prob, 12, BAD));
            r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            Switch sw = new Switch(this);
            sw.setChecked(o.optBoolean("on"));
            sw.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{accent, Color.parseColor("#BDBDBD")}));
            sw.setTrackTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{alpha(accent, 0.5f), Color.parseColor("#444444")}));
            sw.setContentDescription(o.optString("name"));
            sw.setOnCheckedChangeListener((btn, on) -> updateAgent(o.optString("id"), x -> x.put("on", on)));
            r.addView(sw);
            r.setOnClickListener(v -> editAgent(o.optString("id")));
            list.addView(r);
        }
        TextView addB = button(getString(R.string.add_agent), false);
        addB.setOnClickListener(v -> {
            try {
                JSONArray all = agents();
                JSONObject n = agent(getString(R.string.agent_n, all.length() + 1), Providers.CLAUDE, "claude-opus-5-5",
                        getString(R.string.role_devil));
                n.put("draft", true);   // kept only if Save is tapped; leaving the screen discards it
                all.put(n);
                saveAgents(all);
                editAgent(n.optString("id"));
            } catch (Exception ignored) {
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, px(12), 0, 0);
        content.addView(addB, lp);

        label(getString(R.string.api_keys));
        LinearLayout keys = card();
        keys.setPaddingRelative(px(14), px(4), px(10), px(4));
        for (int i = 0; i < Providers.IDS.length; i++) {
            final String p = Providers.IDS[i];
            if (i > 0) keys.addView(divider());
            LinearLayout r = new LinearLayout(this);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(0, px(12), 0, px(12));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(text(Providers.NAMES[i], 15, FG));
            String h = vault.hint(p);
            col.addView(text(h != null ? getString(R.string.key_saved_as, h) : getString(R.string.key_not_added), 12, h != null ? accent : DIM));
            r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            TextView b = button(getString(h != null ? R.string.change : R.string.add_key), h == null);
            b.setOnClickListener(v -> keyDialog(p));
            r.addView(b);
            keys.addView(r);
        }
        note(getString(R.string.keys_note));
    }

    private interface Change {
        void apply(JSONObject o) throws Exception;
    }

    private void updateAgent(String id, Change ch) {
        JSONArray a = agents();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) {
                try {
                    ch.apply(o);
                } catch (Exception ignored) {
                }
            }
        }
        saveAgents(a);
    }

    private JSONObject findAgent(String id) {
        JSONArray a = agents();
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.optJSONObject(i);
            if (o != null && id.equals(o.optString("id"))) return o;
        }
        return null;
    }

    private void keyDialog(String p) {
        EditText e = input(getString(R.string.key_hint), "", 1);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        e.setTypeface(Typeface.DEFAULT);
        e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(px(20), px(8), px(20), 0);
        TextView help = text(getString(R.string.key_help, Providers.keyHelp(p)), 13, DIM);
        help.setPadding(0, 0, 0, px(10));
        box.addView(help);
        box.addView(e);
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(getString(R.string.key_title, Providers.name(p)))
                .setView(box)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String k = e.getText().toString().trim();
                    if (k.isEmpty()) return;
                    vault.put(p, k);
                    toast(getString(R.string.key_saved));
                    show(1);
                })
                .setNegativeButton(R.string.cancel, null);
        if (vault.has(p)) b.setNeutralButton(R.string.remove, (d, w) -> {
            vault.put(p, null);
            toast(getString(R.string.key_removed));
            show(1);
        });
        b.show();
    }

    /** A new agent left without tapping Save is thrown away, like an unsaved form on iOS. */
    private void dropDrafts() {
        JSONArray a = agents();
        JSONArray keep = new JSONArray();
        for (int i = 0; i < a.length(); i++) {
            JSONObject x = a.optJSONObject(i);
            if (x != null && !x.optBoolean("draft")) keep.put(x);
        }
        if (keep.length() != a.length()) saveAgents(keep);
    }

    private void editAgent(String id) {
        JSONObject o = findAgent(id);
        if (o == null) {
            show(1);
            return;
        }
        openSub("agent", o.optString("name"));

        LinearLayout hero = new LinearLayout(this);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPaddingRelative(px(4), px(8), 0, px(4));
        hero.addView(avatar(o.optString("name"), o.optString("provider"), 52));
        TextView pn = text(Providers.name(o.optString("provider")), 14, DIM);
        pn.setPaddingRelative(px(14), 0, 0, 0);
        hero.addView(pn);
        add(hero);

        label(getString(R.string.name));
        EditText name = input(getString(R.string.name), o.optString("name"), 1);
        add(name);

        label(getString(R.string.provider));
        TextView[] pc = new TextView[Providers.IDS.length];
        for (int i = 0; i < pc.length; i++) {
            final String p = Providers.IDS[i];
            pc[i] = chip(Providers.NAMES[i], p.equals(o.optString("provider")));
            pc[i].setOnClickListener(v -> {
                updateAgent(id, x -> {
                    x.put("name", name.getText().toString().trim());
                    if (!p.equals(x.optString("provider"))) x.put("provider", p).put("model", p.equals(Providers.CLAUDE) ? "claude-opus-5-5" : "");
                });
                editAgent(id);
            });
        }
        chipRow(this::add, pc);

        label(getString(R.string.model));
        EditText model = input(getString(R.string.model_hint), o.optString("model"), 1);
        add(model);
        LinearLayout modelChips = new LinearLayout(this);
        modelChips.setOrientation(LinearLayout.VERTICAL);
        TextView load = button(getString(R.string.show_models), false);
        load.setOnClickListener(v -> loadModels(o.optString("provider"), model, modelChips, load));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
        llp.setMargins(0, px(10), 0, 0);
        content.addView(load, llp);
        add(modelChips);

        label(getString(R.string.role_label));
        EditText role = input(getString(R.string.role_hint), o.optString("role"), 3);
        add(role);

        LinearLayout acts = new LinearLayout(this);
        TextView save = button(getString(R.string.save), true);
        save.setOnClickListener(v -> {
            String n = name.getText().toString().trim();
            updateAgent(id, x -> x.remove("draft"));
            updateAgent(id, x -> x.put("name", n.isEmpty() ? getString(R.string.agent_default_name) : n)
                    .put("model", model.getText().toString().trim())
                    .put("role", role.getText().toString().trim()));
            toast(getString(R.string.saved));
            sub = null;
            show(1);
        });
        TextView del = button(getString(R.string.delete), false);
        del.setTextColor(BAD);
        del.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(getString(R.string.delete_agent_title, o.optString("name")))
                .setPositiveButton(R.string.delete, (d, w) -> {
                    JSONArray a = agents();
                    JSONArray keep = new JSONArray();
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject x = a.optJSONObject(i);
                        if (x != null && !id.equals(x.optString("id"))) keep.put(x);
                    }
                    saveAgents(keep);
                    sub = null;
                    show(1);
                })
                .setNegativeButton(R.string.cancel, null).show());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, px(24), 0, 0);
        lp.setMarginEnd(px(10));
        acts.addView(save, lp);
        acts.addView(del, new LinearLayout.LayoutParams(lp));
        content.addView(acts);
    }

    private void loadModels(String provider, EditText model, LinearLayout out, TextView btn) {
        String key = vault.get(provider);
        if (key == null) {
            toast(getString(R.string.add_key_first, Providers.name(provider)));
            return;
        }
        btn.setText(R.string.loading);
        pool.execute(() -> {
            List<String> list = null;
            String err = null;
            try {
                list = Providers.models(provider, key);
            } catch (Providers.Failure f) {
                err = f.getMessage();
            } catch (Exception e) {
                err = getString(R.string.models_failed);
            }
            final List<String> fl = list;
            final String fe = err;
            main.post(() -> {
                btn.setText(R.string.show_models);
                out.removeAllViews();
                if (fe != null) {
                    TextView t = text(fe, 13, BAD);
                    t.setPaddingRelative(px(4), px(8), 0, 0);
                    out.addView(t);
                    return;
                }
                if (fl == null || fl.isEmpty()) {
                    out.addView(text(getString(R.string.no_models), 13, DIM));
                    return;
                }
                LinearLayout box = new LinearLayout(this);
                box.setOrientation(LinearLayout.VERTICAL);
                box.setBackground(round(CARD, px(16)));
                box.setPadding(px(6), px(4), px(6), px(4));
                int shown = 0;
                for (String m : fl) {
                    if (shown++ >= 20) break;
                    boolean cur = m.equals(model.getText().toString().trim());
                    TextView c = text((cur ? "✓  " : "") + m, 14, cur ? accent : TEXT);
                    c.setSelected(cur);
                    c.setMinHeight(px(48));
                    c.setPadding(px(10), px(11), px(10), px(11));
                    c.setOnClickListener(v -> {
                        model.setText(m);
                        for (int i = 0; i < box.getChildCount(); i++) {
                            TextView ch = (TextView) box.getChildAt(i);
                            String nm = ch.getText().toString().replace("✓  ", "");
                            ch.setText((nm.equals(m) ? "✓  " : "") + nm);
                            ch.setSelected(nm.equals(m));
                            ch.setTextColor(nm.equals(m) ? accent : TEXT);
                        }
                    });
                    box.addView(c);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                lp.setMargins(0, px(8), 0, 0);
                out.addView(box, lp);
                TextView hint = text(getString(R.string.models_hint), 12, DIM);
                hint.setPaddingRelative(px(4), px(6), 0, 0);
                out.addView(hint);
            });
        });
    }

    // ---- History ---------------------------------------------------------------------------------

    private File historyFile() {
        return new File(getFilesDir(), "history.json");
    }

    private synchronized JSONArray history() {
        try (FileInputStream in = new FileInputStream(historyFile())) {
            byte[] b = new byte[(int) historyFile().length()];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            return new JSONArray(new String(b, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private synchronized void writeHistory(JSONArray h) {
        try (FileOutputStream out = new FileOutputStream(historyFile())) {
            out.write(h.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Exception ignored) {
        }
    }

    /** Rewrites a run already in history (matched by its time); a run still going is saved when it ends. */
    private void updateHistory(JSONObject run) {
        JSONArray h = history();
        for (int i = 0; i < h.length(); i++) {
            JSONObject o = h.optJSONObject(i);
            if (o != null && o.optLong("time") == run.optLong("time")) {
                try {
                    h.put(i, run);
                } catch (org.json.JSONException e) {
                    return;
                }
                writeHistory(h);
                return;
            }
        }
    }

    private void saveHistory(JSONObject run) {
        JSONArray h = history();
        JSONArray n = new JSONArray().put(run);
        for (int i = 0; i < h.length() && n.length() < MAX_HISTORY; i++) n.put(h.opt(i));
        writeHistory(n);
    }

    private void historyScreen() {
        JSONArray h = history();
        if (h.length() == 0) {
            LinearLayout empty = new LinearLayout(this);
            empty.setOrientation(LinearLayout.VERTICAL);
            empty.setPadding(px(4), px(40), px(4), 0);
            empty.addView(text(getString(R.string.history_empty_title), 20, FG));
            TextView s = text(getString(R.string.history_empty_body), 14, DIM);
            s.setPadding(0, px(6), 0, 0);
            s.setLineSpacing(0, 1.15f);
            empty.addView(s);
            add(empty);
            return;
        }
        SimpleDateFormat f = dateFormat("dMMMHHmm");
        LinearLayout list = card();
        list.setPadding(px(16), px(2), px(16), px(2));
        for (int i = 0; i < h.length(); i++) {
            final JSONObject run = h.optJSONObject(i);
            if (run == null) continue;
            final int idx = i;
            if (i > 0) list.addView(divider());
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.VERTICAL);
            r.setPadding(0, px(13), 0, px(13));
            TextView q = text(run.optString("question"), 15, FG);
            q.setMaxLines(2);
            q.setEllipsize(TextUtils.TruncateAt.END);
            r.addView(q);
            String by = run.has("final_by") ? "  ·  ★ " + run.optString("final_by") : run.has("final_error") ? "  ·  " + getString(R.string.history_failed) : "";
            TextView m = text(f.format(new Date(run.optLong("time"))) + by, 12, run.has("final_error") && !run.has("final") ? BAD : DIM);
            m.setPadding(0, px(3), 0, 0);
            r.addView(m);
            r.setOnClickListener(v -> openRun(run, BEST));
            r.setOnLongClickListener(v -> {
                deleteRun(idx);
                return true;
            });
            list.addView(r);
        }
        TextView clear = button(getString(R.string.clear_all), false);
        clear.setTextColor(BAD);
        clear.setOnClickListener(v -> new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.clear_all_title)
                .setMessage(R.string.clear_all_body)
                .setPositiveButton(R.string.clear, (d, w) -> {
                    writeHistory(new JSONArray());
                    show(2);
                })
                .setNegativeButton(R.string.cancel, null).show());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, px(16), 0, 0);
        content.addView(clear, lp);
        note(getString(R.string.history_tip));
    }

    private void openRun(JSONObject run, int which) {
        openSub("run", getString(R.string.answer_title));
        JSONArray t = run.optJSONArray("transcript");
        boolean hasFinal = run.has("final") || run.has("final_error");
        view = which == BEST && !hasFinal && t != null ? t.length() - 1 : which;
        int saved = view;
        renderRunStatic(run, saved);
        LinearLayout acts = new LinearLayout(this);
        TextView again = button(getString(R.string.ask_again), false);
        again.setOnClickListener(x -> {
            draft = run.optString("question");
            lastRun = null;
            show(0);
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(0, px(18), 0, 0);
        lp.setMarginEnd(px(10));
        acts.addView(again, lp);
        content.addView(acts);
    }

    /** Draws a saved run, showing the chosen section. */
    private void renderRunStatic(JSONObject run, int which) {
        int keep = view;
        view = which;
        renderRun(run, true) ;
        view = keep;
        // Section chips on a saved run reopen it at that section instead of touching the Ask screen.
        rewireSections(run);
    }

    private void rewireSections(JSONObject run) {
        // The chips were drawn with live=true; redirect their clicks to openRun for saved runs.
        for (int i = 0; i < content.getChildCount(); i++) {
            View v = content.getChildAt(i);
            if (!(v instanceof HorizontalScrollView)) continue;
            LinearLayout r = (LinearLayout) ((HorizontalScrollView) v).getChildAt(0);
            boolean hasFinal = run.has("final") || run.has("final_error");
            int n = 0;
            for (int j = 0; j < r.getChildCount(); j++) {
                final int which = hasFinal ? (j == 0 ? BEST : j - 1) : j;
                r.getChildAt(j).setOnClickListener(x -> openRun(run, which));
                n++;
            }
        }
    }

    private void deleteRun(int idx) {
        new AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle(R.string.delete_question_title)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    JSONArray all = history();
                    all.remove(idx);
                    writeHistory(all);
                    show(2);
                })
                .setNegativeButton(R.string.cancel, null).show();
    }
}
