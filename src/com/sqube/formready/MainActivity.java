package com.sqube.formready;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.KeyguardManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.OpenableColumns;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.MimeTypeMap;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;
import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/** The one window: the tools, the page of each tool, and the result. */
public final class MainActivity extends Activity {
    private static final int PICTURE = 1, PAPERS = 2, SMALL_PDF = 3, PICTURES = 4, PAGES_OF_PDF = 5, SHOT = 6, FOLDER = 7, JOIN = 8, KEEP = 9, UNLOCK = 10, ZIP_TO = 11, ZIP_FROM = 12;
    private static final long LOCKS_AFTER = 60_000;
    private static final String[] UNITS = {"px", "cm", "mm", "inch"};
    private static final ExecutorService JOBS = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** My documents was unlocked, and when the user left the app. */
    private static boolean unlocked;
    private static long left;

    private SharedPreferences prefs;
    private Work w;
    /** What the photo from the camera is for, and where the camera writes it. */
    private int shotFor;
    private String shot;

    private FrameLayout frame;
    private LinearLayout top, body, bottom;
    private ScrollView scroll;
    private Work.Page shown;
    private Dialog dialog, busy;
    private TextView busyText;
    private Object backCallback;
    private EditText[] fields;
    private CropView crop;
    private TextView inPixels;

    /** With the language that was chosen in the app. */
    static Context local(Context c) {
        String language = c.getSharedPreferences("formready", MODE_PRIVATE).getString("language", "");
        if (!language.isEmpty()) {
            Configuration conf = new Configuration(c.getResources().getConfiguration());
            conf.setLocale(Locale.forLanguageTag(language));
            c = c.createConfigurationContext(conf);
        }
        return c;
    }

    static boolean hasLock(Context c) {
        return c.getSharedPreferences("formready", MODE_PRIVATE).getBoolean("lock", false);
    }

    @Override protected void attachBaseContext(Context c) {
        super.attachBaseContext(local(c));
    }

    @SuppressWarnings("deprecation") // the simplest way to keep opened pictures when the phone is turned
    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("formready", MODE_PRIVATE);
        w = (Work) getLastNonConfigurationInstance();
        if (w == null) {
            w = new Work();
            if (saved == null) take(getIntent());
            else w.sign = saved.getBoolean("sign");
        }
        if (saved != null) {
            shotFor = saved.getInt("shotFor");
            shot = saved.getString("shot");
        }
        w.window = this;
        int look = prefs.getInt("look", 0);
        boolean night = look == 2 || look == 0 && (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        Look.now = night ? Look.NIGHT : Look.DAY;
        build();
        refresh();
        if (w.after != null) {
            Consumer<MainActivity> then = w.after;
            w.after = null;
            then.accept(this);
        } else if (w.busy) {
            showBusy();
        }
    }

    @SuppressWarnings("deprecation")
    @Override public Object onRetainNonConfigurationInstance() {
        return w;
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putBoolean("sign", w.sign);
        out.putInt("shotFor", shotFor);
        out.putString("shot", shot);
    }

    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        if (busy != null) {
            busy.setOnDismissListener(null); // turning the phone doesn't stop the work
            busy.dismiss();
        }
        if (w.window == this) w.window = null;
        if (isFinishing()) w.stop = true;
        super.onDestroy();
    }

    @Override protected void onStop() {
        super.onStop();
        if (!isChangingConfigurations()) left = SystemClock.elapsedRealtime();
    }

    @Override protected void onStart() {
        super.onStart();
        if (!unlocked || !hasLock(this) || left == 0 || SystemClock.elapsedRealtime() - left < LOCKS_AFTER) return;
        unlocked = false;
        if (w.page != Work.Page.BOX && w.page != Work.Page.DOC) return;
        if (dialog != null) dialog.dismiss();
        refresh();
    }

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private String s(int id, Object... with) {
        return with.length == 0 ? getString(id) : getString(id, with);
    }

    private void show(Dialog d) {
        dialog = d;
        d.show();
    }

    private void say(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    // ---- frame

    private void build() {
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            int bars = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS | WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS;
            getWindow().getDecorView().getWindowInsetsController().setSystemBarsAppearance(Look.now.light ? bars : 0, bars);
        } else if (Look.now.light) {
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        }
        getWindow().setStatusBarColor(Look.now.back);
        getWindow().setNavigationBarColor(Look.now.back);

        frame = new FrameLayout(this);
        frame.setBackgroundColor(Look.now.back);
        top = Ui.line(this);
        top.setPadding(dp(16), dp(8), dp(8), dp(8));
        body = Ui.column(this);
        body.setPadding(dp(16), dp(4), dp(16), dp(24));
        scroll = new ScrollView(this);
        scroll.addView(body);
        bottom = Ui.column(this);
        bottom.setPadding(dp(16), dp(8), dp(16), dp(12));
        LinearLayout page = Ui.column(this);
        page.addView(top);
        page.addView(scroll, new LinearLayout.LayoutParams(Ui.FILL, 0, 1));
        page.addView(bottom);
        int wide = Math.min(getResources().getConfiguration().screenWidthDp, 640);
        frame.addView(page, new FrameLayout.LayoutParams(dp(wide), Ui.FILL, Gravity.CENTER_HORIZONTAL));
        if (Build.VERSION.SDK_INT >= 30) frame.setOnApplyWindowInsetsListener((v, in) -> {
            android.graphics.Insets bars = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            return in;
        });
        setContentView(frame);
    }

    /** Draws the page again and stays at the same place in it. */
    private void refresh() {
        if (isDestroyed()) return;
        int at = w.page == shown ? scroll.getScrollY() : 0;
        shown = w.page;
        top.removeAllViews();
        body.removeAllViews();
        bottom.removeAllViews();
        crop = null;
        inPixels = null;
        Parts p = new Parts(this, body);
        switch (w.page) {
            case EDIT -> edit(p);
            case PAPERS -> papers(p);
            case CUT -> cut(p);
            case SHRINK -> shrink(p);
            case JOIN -> join(p);
            case CONVERT -> convert(p);
            case BOX -> box(p);
            case DOC -> doc(p);
            case DONE -> done(p);
            default -> home(p);
        }
        bottom.setVisibility(bottom.getChildCount() == 0 ? View.GONE : View.VISIBLE);
        scroll.post(() -> scroll.scrollTo(0, at));
        listenForBack(w.page != Work.Page.HOME || !w.given.isEmpty());
        boolean secret = hasLock(this) && (w.page == Work.Page.BOX || w.page == Work.Page.DOC); // not in the list of recent apps
        getWindow().setFlags(secret ? WindowManager.LayoutParams.FLAG_SECURE : 0, WindowManager.LayoutParams.FLAG_SECURE);
    }

    private void go(Work.Page page) {
        w.page = page;
        refresh();
    }

    private void back() {
        if (w.page == Work.Page.DONE) {
            w.page = w.before;
        } else if (w.page == Work.Page.CUT) {
            w.page = Work.Page.PAPERS;
        } else if (w.page == Work.Page.DOC) {
            w.page = Work.Page.BOX;
            w.docPicture = null;
        } else if (w.page == Work.Page.BOX && w.arrange) {
            w.arrange = false;
        } else if (w.page == Work.Page.BOX) {
            w.page = w.boxBefore;
            w.adding = new ArrayList<>();
        } else if (w.page == Work.Page.HOME) { // the files that were waiting are not wanted
            w.given = new ArrayList<>();
            if (w.givenOurs) w.page = Work.Page.BOX;
        } else {
            w.page = Work.Page.HOME;
        }
        if (w.page == Work.Page.HOME) w.picture = w.preview = null;
        refresh();
    }

    private void listenForBack(boolean want) {
        if (Build.VERSION.SDK_INT < 33) return;
        if (want && backCallback == null) {
            OnBackInvokedCallback c = this::back;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, c);
            backCallback = c;
        } else if (!want && backCallback != null) {
            getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback((OnBackInvokedCallback) backCallback);
            backCallback = null;
        }
    }

    /** For Android 12 and older. Newer ones call the callback above. */
    @android.annotation.SuppressLint("GestureBackNavigation") @SuppressWarnings("deprecation")
    @Override public void onBackPressed() {
        if (w.page != Work.Page.HOME || !w.given.isEmpty()) back();
        else super.onBackPressed();
    }

    private void title(int name) {
        title(s(name));
    }

    private void title(String name) {
        top.addView(Ui.icon(this, R.drawable.ic_back, s(R.string.back), Look.now.text, this::back));
        TextView t = Ui.heading(this, name, 22);
        t.setPadding(dp(6), 0, 0, 0);
        top.addView(t, Ui.share());
        top.setPadding(dp(4), dp(8), dp(8), dp(8));
    }

    private Parts card(Parts in, float space) {
        LinearLayout card = Ui.card(this);
        in.add(card, space);
        return new Parts(this, card);
    }

    // ---- jobs away from the screen

    private interface Job {
        /** Works, and returns what the window shows afterwards. */
        Consumer<MainActivity> run(Context c) throws Exception;
    }

    private void work(Job job) {
        if (w.busy) return;
        Work mine = w;
        Context c = getApplicationContext();
        w.busy = true;
        w.stop = false;
        showBusy();
        JOBS.execute(() -> {
            Consumer<MainActivity> then;
            try {
                then = job.run(c);
            } catch (CancellationException e) {
                then = a -> {};
            } catch (OutOfMemoryError e) {
                then = a -> a.say(a.s(R.string.e_large));
            } catch (Exception e) {
                android.util.Log.w("Form Ready", "a job failed", e);
                then = a -> a.say(a.s(R.string.e_open));
            }
            Consumer<MainActivity> last = then;
            MAIN.post(() -> {
                mine.busy = false;
                MainActivity a = mine.window;
                if (a == null) {
                    mine.after = last; // the phone is being turned
                    return;
                }
                if (a.busy != null) a.busy.dismiss();
                a.busy = null;
                last.accept(a);
            });
        });
    }

    private void showBusy() {
        Sheet s = new Sheet(this, s(R.string.working));
        s.setCancelable(false);
        busyText = s.parts.note(" ");
        s.parts.button(s(R.string.cancel), false, () -> w.stop = true);
        s.setOnDismissListener(d -> w.stop = true); // the cross stops the work too
        busy = s;
        // Quick jobs are done before anyone could read it
        MAIN.postDelayed(() -> {
            if (busy == s && w.busy && !isDestroyed()) s.show();
        }, 350);
    }

    private static Pdfs.Progress progress(Work w) {
        return (at, all) -> {
            if (w.stop) throw new CancellationException();
            MAIN.post(() -> {
                if (w.window != null && w.window.busyText != null) w.window.busyText.setText(String.format(Locale.ROOT, "%d / %d", at + 1, all));
            });
        };
    }

    // ---- first page

    private void home(Parts p) {
        top.setPadding(dp(16), dp(8), dp(8), dp(8));
        top.addView(Ui.heading(this, "Form Ready", 26), Ui.share());
        top.addView(Ui.icon(this, R.drawable.ic_settings, s(R.string.settings), Look.now.soft, this::settings));
        boolean given = !w.given.isEmpty();
        if (given) card(p, 0).note(s(R.string.given, String.valueOf(w.given.size())));
        if (!given || !w.givenPdf) {
            tool(p, R.drawable.ic_photo, R.string.photo, R.string.photo_more, () -> start(PICTURE, false));
            tool(p, R.drawable.ic_edit, R.string.sign, R.string.sign_more, () -> start(PICTURE, true));
            tool(p, R.drawable.ic_pages, R.string.papers, R.string.papers_more, () -> start(PAPERS, false));
        }
        boolean some = w.given.size() > 1;
        if (!given || w.givenPdf) tool(p, R.drawable.ic_join, R.string.join, R.string.join_more, () -> start(JOIN, false));
        if (!given || w.givenPdf && !some) tool(p, R.drawable.ic_shrink, R.string.shrink, R.string.shrink_more, () -> start(SMALL_PDF, false));
        if (!w.givenPdf || !some) tool(p, R.drawable.ic_convert, R.string.convert, R.string.convert_more, () -> start(PICTURES, false));
        if (!given || !w.givenOurs) tool(p, R.drawable.ic_box, R.string.box, R.string.box_more, () -> {
            List<Uri> files = w.given;
            w.given = new ArrayList<>();
            openBox(files, Work.Page.HOME);
        });
        TextView t = Ui.text(this, s(R.string.stays), 14, Look.now.soft, 400);
        t.setGravity(Gravity.CENTER);
        p.add(t, 18);
    }

    private void tool(Parts p, int picture, int name, int more, Runnable tap) {
        LinearLayout box = Ui.line(this), words = Ui.column(this);
        box.setPadding(dp(14), dp(14), dp(14), dp(14));
        box.setBackground(Ui.press(Ui.shape(Look.now.card, dp(18))));
        ImageView i = new ImageView(this);
        i.setImageResource(picture);
        i.setImageTintList(ColorStateList.valueOf(Look.now.accent));
        i.setPadding(dp(11), dp(11), dp(11), dp(11));
        i.setBackground(Ui.shape(Look.now.field, dp(14)));
        box.addView(i, Ui.size(this, 48, 48));
        words.setPadding(dp(14), 0, 0, 0);
        words.addView(Ui.text(this, s(name), 18, Look.now.text, 600));
        words.addView(Ui.text(this, s(more), 14, Look.now.soft, 400));
        box.addView(words, Ui.share());
        Ui.role(box);
        box.setOnClickListener(v -> tap.run());
        p.add(box, 10);
    }

    /** Files from another app, only from outside: nobody may point the app at its own files. */
    private void take(Intent in) {
        if (in == null) return;
        List<Uri> all = new ArrayList<>();
        try {
            if (Intent.ACTION_SEND.equals(in.getAction())) all.add(stream(in));
            if (Intent.ACTION_SEND_MULTIPLE.equals(in.getAction())) all.addAll(streams(in));
        } catch (RuntimeException e) {
            return; // not what it says it is
        }
        for (Uri u : all) if (u != null && "content".equals(u.getScheme()) && !String.valueOf(u.getAuthority()).startsWith(getPackageName() + ".")) w.given.add(u);
        w.givenPdf = String.valueOf(in.getType()).equals("application/pdf");
    }

    @SuppressWarnings("deprecation") // the newer call exists only from Android 13 on
    private static Uri stream(Intent in) {
        return in.getParcelableExtra(Intent.EXTRA_STREAM);
    }

    @SuppressWarnings("deprecation")
    private static List<Uri> streams(Intent in) {
        List<Uri> l = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
        return l == null ? List.of() : l;
    }

    private void start(int tool, boolean sign) {
        w.sign = sign;
        if (tool == PICTURE) remember(sign);
        if (tool == PAPERS) w.papers.clear();
        if (tool == JOIN) w.parts.clear();
        if (!w.given.isEmpty()) {
            List<Uri> files = w.given;
            w.given = new ArrayList<>();
            opened(tool == PICTURES && w.givenPdf ? PAGES_OF_PDF : tool, files);
        } else if (tool == SMALL_PDF || tool == JOIN) {
            pick(tool);
        } else if (tool == PICTURES) {
            Sheet c = new Sheet(this, s(R.string.convert));
            c.parts.row(s(R.string.pick_photos), "HEIC, JPG, PNG, WEBP", () -> close(c, () -> pick(PICTURES)));
            c.parts.row(s(R.string.pick_pdf), null, () -> close(c, () -> pick(PAGES_OF_PDF)));
            show(c);
        } else {
            choose(tool);
        }
    }

    private static void close(Sheet s, Runnable then) {
        s.dismiss();
        then.run();
    }

    private void choose(int tool) {
        Sheet c = new Sheet(this, s(tool == PAPERS ? R.string.papers : w.sign ? R.string.sign : R.string.photo));
        c.parts.row(s(tool == PAPERS ? R.string.pick_photos : R.string.pick_photo), null, () -> close(c, () -> pick(tool)));
        c.parts.row(s(R.string.take_photo), null, () -> close(c, () -> shoot(tool)));
        show(c);
    }

    private void open(Intent i, int code) {
        try {
            startActivityForResult(i, code);
        } catch (ActivityNotFoundException e) {
            say(s(R.string.no_app));
        }
    }

    private void pick(int tool) {
        String type = tool == SMALL_PDF || tool == PAGES_OF_PDF || tool == JOIN ? "application/pdf" : tool == KEEP ? "*/*" : tool == ZIP_FROM ? "application/zip" : "image/*";
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType(type);
        if (tool == PAPERS || tool == PICTURES || tool == JOIN || tool == KEEP) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        open(i, tool);
    }

    private void shoot(int tool) {
        File f = new File(Shared.folder(this, Shared.CAMERA), now() + ".jpg");
        try {
            Files.createFile(f.toPath());
        } catch (IOException e) {
            say(s(R.string.e_save));
            return;
        }
        shotFor = tool;
        shot = f.getPath();
        Uri to = Shared.uri(this, f);
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, to)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri(null, to));
        open(i, SHOT);
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (result != RESULT_OK) return;
        if (code == UNLOCK) {
            unlocked = true;
            refresh();
            return;
        }
        if (code == SHOT) {
            if (shot != null && new File(shot).length() > 0) opened(shotFor, List.of(Shared.uri(this, new File(shot))));
            return;
        }
        if (data == null) return;
        if (code == FOLDER) {
            if (data.getData() != null) keep(data.getData());
            return;
        }
        if (code == ZIP_TO || code == ZIP_FROM) {
            if (data.getData() != null) zip(data.getData(), code == ZIP_TO);
            return;
        }
        List<Uri> all = new ArrayList<>();
        ClipData many = data.getClipData();
        for (int i = 0; many != null && i < many.getItemCount(); i++) if (many.getItemAt(i).getUri() != null) all.add(many.getItemAt(i).getUri());
        if (all.isEmpty() && data.getData() != null) all.add(data.getData());
        if (!all.isEmpty()) opened(code, all);
    }

    private void opened(int tool, List<Uri> files) {
        Work w = this.w;
        if (tool == PICTURE) {
            boolean sign = w.sign;
            if (w.typed[4].isEmpty()) remember(sign);
            work(c -> {
                Bitmap b = Pictures.flat(Pictures.open(c, files.get(0), Pictures.LARGE), false);
                RectF at = sign ? Pictures.signature(b) : null;
                return a -> {
                    w.picture = b;
                    w.part.set(at == null ? new RectF(0, 0, 1, 1) : at);
                    a.go(Work.Page.EDIT);
                };
            });
        } else if (tool == PAPERS) {
            work(c -> {
                List<Work.Paper> more = new ArrayList<>();
                for (Uri u : files) {
                    Work.Paper p = new Work.Paper(u);
                    p.small = Pictures.open(c, u, 60_000);
                    more.add(p);
                    progress(w).at(more.size() - 1, files.size());
                }
                return a -> {
                    w.papers.addAll(more);
                    a.go(Work.Page.PAPERS);
                };
            });
        } else if (tool == KEEP) {
            openBox(files, w.boxBefore);
        } else if (tool == JOIN) {
            work(c -> {
                List<Work.Part> more = new ArrayList<>();
                for (Uri u : files) {
                    progress(w).at(more.size(), files.size());
                    String name = name(c, u);
                    File f = Pdfs.copy(c, u, "join-" + UUID.randomUUID());
                    try (Pdfs p = new Pdfs(f)) {
                        more.add(new Work.Part(f, name, p.pages, p.draw(0, 24)));
                    } catch (SecurityException e) {
                        return a -> a.say(name + ".pdf: " + a.s(R.string.e_locked));
                    }
                }
                return a -> {
                    w.parts.addAll(more);
                    a.go(Work.Page.JOIN);
                };
            });
        } else if (tool == PICTURES) {
            w.files = files;
            w.filesArePdf = false;
            w.to = 0;
            go(Work.Page.CONVERT);
        } else {
            work(c -> {
                String name = name(c, files.get(0));
                File f = Pdfs.copy(c, files.get(0), "open");
                int pages;
                try (Pdfs p = new Pdfs(f)) {
                    pages = p.pages;
                } catch (SecurityException e) {
                    return a -> a.say(a.s(R.string.e_locked));
                }
                return a -> {
                    w.pdf = f;
                    w.pdfName = name;
                    w.pdfPages = pages;
                    w.filesArePdf = true;
                    w.to = 0;
                    a.go(tool == SMALL_PDF ? Work.Page.SHRINK : Work.Page.CONVERT);
                };
            });
        }
    }

    /** The name another app gives a file, or null. */
    private static String display(Context c, Uri u) {
        try (Cursor q = c.getContentResolver().query(u, new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst()) return q.getString(0);
        } catch (RuntimeException e) {
            // some apps give a file but not its name
        }
        return null;
    }

    /** The name of a file without its ending, with only signs that every form takes. */
    private static String name(Context c, Uri u) {
        String s = String.valueOf(display(c, u)).replaceFirst("\\.[A-Za-z0-9]{1,5}$", "").replaceAll("[^\\p{L}\\p{M}\\p{N}_-]+", "-").replaceAll("^-+|-+$", "");
        if (s.matches("\\d+")) s = "photo-" + s; // the picker of Android gives numbers in place of names
        return s.isEmpty() || s.equals("null") ? "file" : s.substring(0, Math.min(60, s.length()));
    }

    private static File fresh(Context c, String name, String kind) {
        return new File(Shared.folder(c, Shared.DONE), name + "." + kind);
    }

    private static String now() {
        return LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.ROOT));
    }

    /** 1 KB is 1000 bytes here, as Android shows it. */
    private static String size(long bytes) {
        return bytes < 1_000_000 ? String.format(Locale.ROOT, "%.1f KB", bytes / 1000.0) : String.format(Locale.ROOT, "%.2f MB", bytes / 1e6);
    }

    // ---- photo and signature

    /** The limits that were used last, or the most common ones. */
    private void remember(boolean sign) {
        String[] l = prefs.getString(sign ? "sign" : "photo", sign ? "140|60|200|10|20|0" : "200|230|200|20|50|0").split("\\|", -1);
        System.arraycopy(l, 0, w.typed, 0, 5);
        w.unit = Integer.parseInt(l[5]);
    }

    private void edit(Parts p) {
        title(w.sign ? R.string.sign : R.string.photo);
        crop = new CropView(this, w.picture, w.part);
        crop.setContentDescription(s(R.string.crop));
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(Ui.FILL, dp(320));
        body.addView(crop, place);
        LinearLayout under = Ui.line(this);
        under.addView(Ui.text(this, s(R.string.crop), 14, Look.now.soft, 400), Ui.share());
        under.addView(Ui.icon(this, R.drawable.ic_turn, s(R.string.turn), Look.now.accent, () -> {
            w.picture = Pictures.turn(w.picture, 1);
            w.part.set(1 - w.part.bottom, w.part.left, 1 - w.part.top, w.part.right);
            refresh();
        }));
        p.add(under, 0);

        Parts c = card(p, 6);
        c.list.addView(Ui.heading(this, s(R.string.asks), 18));
        c.button(s(R.string.common), false, this::common);
        Parts[] two = c.columns(2);
        fields = new EditText[5];
        int number = InputType.TYPE_CLASS_NUMBER, parts = number | InputType.TYPE_NUMBER_FLAG_DECIMAL;
        fields[0] = two[0].field(s(R.string.width), w.typed[0], parts, 6);
        fields[1] = two[1].field(s(R.string.height), w.typed[1], parts, 6);
        c.segments(4, UNITS, w.unit, i -> {
            w.unit = i;
            reshape();
        });
        inPixels = c.note("");
        Parts[] three = c.columns(3);
        fields[3] = three[0].field(s(R.string.least), w.typed[3], number, 5);
        fields[4] = three[1].field(s(R.string.most), w.typed[4], number, 5);
        fields[2] = three[2].field("DPI", w.typed[2], number, 4);
        for (int i = 0; i < 5; i++) {
            int at = i;
            typing(fields[i], t -> {
                w.typed[at] = t;
                reshape();
            });
        }

        Parts d = card(p, 12);
        if (w.sign) {
            d.toggle(s(R.string.white), s(R.string.white_more), w.white, on -> {
                w.white = on;
                refresh();
            });
            if (w.white) {
                d.label(s(R.string.ink));
                d.segments(3, new String[] {s(R.string.as_is), s(R.string.black), s(R.string.blue)}, w.ink, i -> w.ink = i);
            }
        } else {
            d.toggle(s(R.string.named), null, w.named, on -> {
                w.named = on;
                refresh();
            });
            if (w.named) {
                EditText name = d.field(s(R.string.name), w.name, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PERSON_NAME | InputType.TYPE_TEXT_FLAG_CAP_WORDS, 40);
                typing(name, t -> w.name = t);
                d.row(s(R.string.date), date(), () -> show(new DatePickerDialog(this, (v, y, m, day) -> {
                    w.date = LocalDate.of(y, m + 1, day);
                    refresh();
                }, w.date.getYear(), w.date.getMonthValue() - 1, w.date.getDayOfMonth())));
            }
        }
        bottom.addView(Ui.button(this, s(R.string.make), true, this::makePicture));
        reshape();
    }

    private String date() {
        return w.date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.ROOT));
    }

    private static void typing(EditText e, Consumer<String> typed) {
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int at, int n, int more) {}

            @Override public void onTextChanged(CharSequence s, int at, int n, int more) {}

            @Override public void afterTextChanged(Editable s) {
                typed.accept(s.toString().trim());
            }
        });
    }

    private static double number(String s) {
        try {
            return s.isEmpty() ? 0 : Double.parseDouble(s.replace(',', '.'));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private int dpi() {
        return w.typed[2].isEmpty() ? 200 : (int) number(w.typed[2]);
    }

    /** Pixels of the width (0) or height (1) as typed. */
    private int side(int i) {
        return Fit.pixels(Math.max(0, number(w.typed[i])), w.unit, dpi());
    }

    /** Gives the frame the shape the form asks for, and says how many pixels that is. */
    private void reshape() {
        int wide = side(0), high = side(1);
        boolean both = wide >= 8 && high >= 8 && wide <= 8000 && high <= 8000;
        inPixels.setText(s(R.string.pixels, String.valueOf(wide), String.valueOf(high)));
        inPixels.setVisibility(w.unit != 0 && both ? View.VISIBLE : View.GONE);
        crop.shape(!both || w.sign && w.white ? 0 : wide / (float) (w.named && !w.sign ? high - Pictures.strip(high) : high));
    }

    private void common() {
        String[][] all = w.sign ? new String[][] {{"140", "60", "200", "10", "20", "0"}, {"6", "2", "200", "10", "20", "1"}, {"3.5", "1.5", "200", "10", "50", "1"}, {"", "", "200", "", "50", "0"}}
            : new String[][] {{"200", "230", "200", "20", "50", "0"}, {"3.5", "4.5", "200", "20", "50", "1"}, {"3.5", "4.5", "300", "10", "200", "1"}, {"2", "2", "300", "10", "240", "3"}, {"", "", "200", "", "100", "0"}};
        Sheet c = new Sheet(this, s(R.string.common));
        c.parts.note(s(R.string.common_note));
        for (String[] l : all) {
            String px = l[0].isEmpty() ? s(R.string.any_size) : l[0] + " × " + l[1] + " " + UNITS[Integer.parseInt(l[5])];
            c.parts.row(px, l[3].isEmpty() ? s(R.string.at_most, l[4]) : l[3] + "–" + l[4] + " KB, " + l[2] + " DPI", () -> close(c, () -> {
                System.arraycopy(l, 0, w.typed, 0, 5);
                w.unit = Integer.parseInt(l[5]);
                refresh();
            }));
        }
        show(c);
    }

    private boolean within(int field, double value, int from, int to) {
        if (value >= from && value <= to) return true;
        fields[field].requestFocus();
        fields[field].setError(s(R.string.e_number, String.valueOf(from), String.valueOf(to)));
        return false;
    }

    private void makePicture() {
        boolean free = w.typed[0].isEmpty() && w.typed[1].isEmpty();
        double most = number(w.typed[4]), least = number(w.typed[3]);
        if (!within(2, dpi(), 30, 1200)) return;
        for (int i = 0; i < 2 && !free; i++) { // the error is in the unit that was typed
            double px = side(i);
            if (px < 16 || px > 6000) {
                double one = Fit.pixels(1000, w.unit, dpi()) / 1000.0;
                within(i, -1, (int) Math.ceil(16 / one), (int) (6000 / one));
                return;
            }
        }
        if (!w.typed[4].isEmpty() && !within(4, most, 3, 50_000) || !w.typed[3].isEmpty() && !within(3, least, 0, most == 0 ? 20_000 : (int) most)) return;
        prefs.edit().putString(w.sign ? "sign" : "photo", String.join("|", w.typed) + "|" + w.unit).apply();

        Work w = this.w;
        Fit.Limits l = new Fit.Limits(free ? 0 : side(0), free ? 0 : side(1), dpi(), (int) least, (int) most);
        boolean named = w.named && !w.sign && !(w.name.isEmpty() && w.date == null), clean = w.sign && w.white;
        String name = w.name, date = date(), file = (w.sign ? "signature-" : "photo-") + now();
        int ink = new int[] {0, 0xFF111111, 0xFF14339B}[w.ink];
        RectF part = new RectF(w.part);
        Bitmap all = w.picture;
        work(c -> {
            Bitmap some = Pictures.cut(all, part);
            double by = Math.sqrt(4e6 / (some.getWidth() * (double) some.getHeight()));
            if (clean && by < 1) some = Pictures.size(some, (int) (some.getWidth() * by), (int) (some.getHeight() * by));
            Bitmap cut = clean ? Pictures.clean(some, ink) : some;
            Bitmap[] last = {null};
            Fit.Maker maker = (mw, mh, q) -> {
                if (w.stop) throw new CancellationException();
                if (last[0] == null || last[0].getWidth() != mw || last[0].getHeight() != mh)
                    last[0] = named ? Pictures.named(c, cut, mw, mh, name, date) : clean ? Pictures.within(cut, mw, mh) : Pictures.size(cut, mw, mh);
                return Jpeg.density(Pictures.pack(last[0], "jpg", q), l.dpi);
            };
            int high = named ? Math.round(cut.getHeight() / 0.83f) : cut.getHeight();
            Fit.Made m = l.fixed() ? Fit.best(l, l.w, l.h, maker) : Fit.best(l, cut.getWidth(), high, maker);
            if (m == null) return a -> a.say(a.s(R.string.e_fit, String.valueOf(l.max)));
            File f = fresh(c, file, "jpg");
            Files.write(f.toPath(), m.bytes);
            Bitmap preview = android.graphics.BitmapFactory.decodeByteArray(m.bytes, 0, m.bytes.length);
            boolean soft = m.w > cut.getWidth() * 1.3 && m.h > cut.getHeight() * 1.3;
            return a -> {
                w.result(List.of(f), preview);
                w.soft = soft;
                w.poor = m.quality < 30;
                w.facts.add(new String[] {size(m.bytes.length), l.max == 0 ? null : l.min == 0 ? a.s(R.string.at_most, String.valueOf(l.max)) : a.s(R.string.between, String.valueOf(l.min), String.valueOf(l.max))});
                w.facts.add(new String[] {m.w + " × " + m.h + " px", l.dpi + " DPI"});
                w.facts.add(new String[] {"JPG", a.s(R.string.clean_file)});
                a.refresh();
            };
        });
    }

    // ---- photos to one PDF

    private void papers(Parts p) {
        title(R.string.papers);
        for (int i = 0; i < w.papers.size(); i++) {
            Work.Paper paper = w.papers.get(i);
            int at = i;
            LinearLayout line = Ui.line(this);
            line.setBackground(Ui.shape(Look.now.card, dp(16)));
            line.setPadding(dp(10), dp(8), dp(4), dp(8));
            ImageView v = new ImageView(this);
            v.setImageBitmap(Pictures.cut(Pictures.turn(paper.small, paper.turns), paper.part));
            v.setBackground(Ui.press(Ui.shape(Look.now.field, dp(8))));
            v.setContentDescription(s(R.string.crop_page, String.valueOf(i + 1)));
            v.setOnClickListener(x -> work(c -> {
                Bitmap b = Pictures.turn(Pictures.open(c, paper.uri, 3_000_000), paper.turns);
                return a -> {
                    a.w.cutting = paper;
                    a.w.picture = b;
                    a.go(Work.Page.CUT);
                };
            }));
            line.addView(v, Ui.size(this, 64, 76));
            TextView n = Ui.text(this, String.valueOf(i + 1), 18, Look.now.text, 600);
            n.setPadding(dp(14), 0, 0, 0);
            line.addView(n, Ui.share());
            if (i > 0) line.addView(Ui.icon(this, R.drawable.ic_up, s(R.string.up, String.valueOf(i + 1)), Look.now.text, () -> {
                w.papers.add(at - 1, w.papers.remove(at));
                refresh();
            }));
            line.addView(Ui.icon(this, R.drawable.ic_turn, s(R.string.turn) + " " + (i + 1), Look.now.text, () -> {
                paper.turns++;
                paper.part.set(1 - paper.part.bottom, paper.part.left, 1 - paper.part.top, paper.part.right);
                refresh();
            }));
            line.addView(Ui.icon(this, R.drawable.ic_close, s(R.string.remove, String.valueOf(i + 1)), Look.now.text, () -> {
                w.papers.remove(at);
                if (w.papers.isEmpty()) back();
                else refresh();
            }));
            p.add(line, i == 0 ? 0 : 8);
        }
        p.button(s(R.string.more), false, () -> choose(PAPERS));

        Parts c = card(p, 14);
        c.label(s(R.string.paper));
        c.segments(2, new String[] {"A4", s(R.string.like_photo)}, w.a4 ? 0 : 1, i -> w.a4 = i == 0);
        c.toggle(s(R.string.white), s(R.string.white_more), w.whitePapers, on -> w.whitePapers = on);
        c.toggle(s(R.string.gray), null, w.gray, on -> w.gray = on);
        EditText most = c.field(s(R.string.most_free), w.mostPapers, InputType.TYPE_CLASS_NUMBER, 6);
        typing(most, t -> w.mostPapers = t);
        bottom.addView(Ui.button(this, s(R.string.make), true, () -> {
            double kb = number(w.mostPapers);
            if (!w.mostPapers.isEmpty() && kb < 5) {
                most.requestFocus();
                most.setError(s(R.string.e_number, "5", "100000"));
                return;
            }
            makePapers((long) kb);
        }));
    }

    private void makePapers(long kb) {
        Work w = this.w;
        List<Work.Paper> papers = new ArrayList<>(w.papers);
        boolean a4 = w.a4, white = w.whitePapers, gray = w.gray;
        String name = "papers-" + now();
        work(c -> {
            File f = fresh(c, name, "pdf");
            boolean fits = Pdfs.write(f, papers.size(), kb == 0 ? Long.MAX_VALUE : kb * 1000, new Pdfs.Source() {
                @Override public Bitmap picture(int page, int dpi) throws IOException {
                    Work.Paper p = papers.get(page);
                    double longest = dpi * 11.69, shortest = dpi * 8.27, need = longest * shortest * 2 / Math.max(0.02, p.part.width() * p.part.height());
                    Bitmap b = Pictures.cut(Pictures.turn(Pictures.open(c, p.uri, (int) Math.min(Pictures.LARGE, need)), p.turns), p.part);
                    double by = Math.min(longest / Math.max(b.getWidth(), b.getHeight()), shortest / Math.min(b.getWidth(), b.getHeight()));
                    if (by < 1) b = Pictures.size(b, Math.max(1, (int) (b.getWidth() * by)), Math.max(1, (int) (b.getHeight() * by)));
                    b = Pictures.flat(b, false);
                    return Pictures.flat(white ? Pictures.clean(b, 0) : b, gray);
                }

                @Override public float[] paper(int page, Bitmap b) {
                    boolean lies = b.getWidth() > b.getHeight();
                    if (a4) return lies ? new float[] {Pdfs.A4_HIGH, Pdfs.A4_WIDE, 18} : new float[] {Pdfs.A4_WIDE, Pdfs.A4_HIGH, 18};
                    float by = Pdfs.A4_HIGH / Math.max(b.getWidth(), b.getHeight());
                    return new float[] {b.getWidth() * by, b.getHeight() * by, 0};
                }
            }, progress(w));
            return pdfDone(w, f, fits, kb, papers.size());
        });
    }

    private static Consumer<MainActivity> pdfDone(Work w, File f, boolean fits, long kb, int pages) throws IOException {
        if (!fits) return a -> a.say(a.s(R.string.e_fit, String.valueOf(kb)));
        Bitmap first;
        try (Pdfs p = new Pdfs(f)) {
            first = p.draw(0, 100);
        }
        return a -> {
            w.result(List.of(f), first);
            w.facts.add(new String[] {size(f.length()), kb == 0 ? null : a.s(R.string.at_most, String.valueOf(kb))});
            w.facts.add(new String[] {"PDF", a.s(R.string.pages, String.valueOf(pages))});
            a.refresh();
        };
    }

    private void cut(Parts p) {
        title(R.string.cut);
        crop = new CropView(this, w.picture, w.cutting.part);
        crop.setContentDescription(s(R.string.crop));
        body.addView(crop, new LinearLayout.LayoutParams(Ui.FILL, dp(440)));
        p.note(s(R.string.crop));
        bottom.addView(Ui.button(this, s(R.string.ready), true, this::back));
    }

    // ---- a smaller PDF

    private void shrink(Parts p) {
        title(R.string.shrink);
        Parts c = card(p, 0);
        c.row(w.pdfName + ".pdf", s(R.string.pages, String.valueOf(w.pdfPages)) + " · " + size(w.pdf.length()), null);
        if (w.mostPdf.isEmpty()) w.mostPdf = prefs.getString("pdf", "200");
        EditText most = c.field(s(R.string.most), w.mostPdf, InputType.TYPE_CLASS_NUMBER, 6);
        typing(most, t -> w.mostPdf = t);
        c.toggle(s(R.string.gray), null, w.gray, on -> w.gray = on);
        TextView note = c.note(s(R.string.shrink_note));
        note.setPadding(0, dp(8), 0, 0);
        bottom.addView(Ui.button(this, s(R.string.make), true, () -> {
            long kb = (long) number(w.mostPdf);
            most.requestFocus();
            if (kb < 5) {
                most.setError(s(R.string.e_number, "5", "100000"));
                return;
            }
            if (w.pdf.length() <= kb * 1000) {
                most.setError(s(R.string.small_already, String.valueOf(kb)));
                return;
            }
            prefs.edit().putString("pdf", String.valueOf(kb)).apply();
            makeSmall(kb);
        }));
    }

    private void makeSmall(long kb) {
        Work w = this.w;
        File from = w.pdf;
        boolean gray = w.gray;
        String name = w.pdfName + "-" + kb + "KB";
        work(c -> {
            File f = fresh(c, name, "pdf");
            try (Pdfs in = new Pdfs(from)) {
                boolean fits = Pdfs.write(f, in.pages, kb * 1000, new Pdfs.Source() {
                    @Override public Bitmap picture(int page, int dpi) {
                        return Pictures.flat(in.draw(page, dpi), gray);
                    }

                    @Override public float[] paper(int page, Bitmap b) {
                        float[] s = in.size(page);
                        return new float[] {s[0], s[1], 0};
                    }
                }, progress(w));
                return pdfDone(w, f, fits, kb, in.pages);
            }
        });
    }

    // ---- several PDFs to one

    private void join(Parts p) {
        title(R.string.join);
        for (int i = 0; i < w.parts.size(); i++) {
            Work.Part part = w.parts.get(i);
            int at = i;
            String name = part.name + ".pdf";
            LinearLayout line = Ui.line(this), words = Ui.column(this);
            line.setBackground(Ui.shape(Look.now.card, dp(16)));
            line.setPadding(dp(10), dp(8), dp(4), dp(8));
            ImageView v = new ImageView(this);
            v.setImageBitmap(part.first);
            v.setBackground(Ui.shape(Look.now.field, dp(8)));
            line.addView(v, Ui.size(this, 52, 64));
            words.setPadding(dp(14), 0, dp(4), 0);
            words.addView(Ui.text(this, name, 16, Look.now.text, 600));
            words.addView(Ui.text(this, s(R.string.pages, String.valueOf(part.pages)) + " · " + size(part.file.length()), 14, Look.now.soft, 400));
            line.addView(words, Ui.share());
            if (i > 0) line.addView(Ui.icon(this, R.drawable.ic_up, s(R.string.file_up, name), Look.now.text, () -> {
                w.parts.add(at - 1, w.parts.remove(at));
                refresh();
            }));
            line.addView(Ui.icon(this, R.drawable.ic_close, s(R.string.file_remove, name), Look.now.text, () -> {
                w.parts.remove(at);
                if (w.parts.isEmpty()) back();
                else refresh();
            }));
            p.add(line, i == 0 ? 0 : 8);
        }
        p.button(s(R.string.add_pdfs), false, () -> pick(JOIN));
        Parts c = card(p, 14);
        EditText most = c.field(s(R.string.most_free), w.mostJoined, InputType.TYPE_CLASS_NUMBER, 6);
        typing(most, t -> w.mostJoined = t);
        c.note(s(R.string.join_note)).setPadding(0, dp(8), 0, 0);
        if (w.parts.size() > 1) bottom.addView(Ui.button(this, s(R.string.join), true, () -> {
            double kb = number(w.mostJoined);
            if (!w.mostJoined.isEmpty() && kb < 5) {
                most.requestFocus();
                most.setError(s(R.string.e_number, "5", "100000"));
                return;
            }
            makeJoined((long) kb);
        }));
    }

    /** Copies the pages as they are. Only if that can't be done, or is more than the form allows, they become pictures. */
    private void makeJoined(long kb) {
        Work w = this.w;
        List<Work.Part> parts = new ArrayList<>(w.parts);
        String name = "joined-" + now();
        work(c -> {
            File f = fresh(c, name, "pdf");
            List<Pdfs> in = new ArrayList<>();
            List<int[]> pages = new ArrayList<>(); // the file and the page in it
            try {
                for (Work.Part p : parts) {
                    in.add(new Pdfs(p.file));
                    for (int i = 0; i < p.pages; i++) pages.add(new int[] {in.size() - 1, i});
                }
                boolean same = copied(parts, f, pages.size()) && (kb == 0 || f.length() <= kb * 1000) && same(f, in, pages, progress(w));
                boolean fits = same || Pdfs.write(f, pages.size(), kb == 0 ? Long.MAX_VALUE : kb * 1000, new Pdfs.Source() {
                    @Override public Bitmap picture(int page, int dpi) {
                        return in.get(pages.get(page)[0]).draw(pages.get(page)[1], dpi);
                    }

                    @Override public float[] paper(int page, Bitmap b) {
                        float[] s = in.get(pages.get(page)[0]).size(pages.get(page)[1]);
                        return new float[] {s[0], s[1], 0};
                    }
                }, progress(w));
                Consumer<MainActivity> done = pdfDone(w, f, fits, kb, pages.size());
                return a -> {
                    done.accept(a);
                    if (!fits) return;
                    w.pictures = !same;
                    a.refresh();
                };
            } finally {
                for (Pdfs p : in) p.close();
            }
        });
    }

    private static boolean copied(List<Work.Part> parts, File to, int pages) {
        List<ByteBuffer> all = new ArrayList<>();
        try (OutputStream out = new java.io.BufferedOutputStream(Files.newOutputStream(to.toPath()))) {
            for (Work.Part p : parts) try (FileChannel c = FileChannel.open(p.file.toPath())) {
                all.add(c.map(FileChannel.MapMode.READ_ONLY, 0, c.size()));
            }
            return Merge.join(all, out) == pages;
        } catch (IOException | RuntimeException e) {
            android.util.Log.i("Form Ready", "pages can't be copied: " + e.getMessage());
            return false;
        }
    }

    private static boolean same(File joined, List<Pdfs> in, List<int[]> pages, Pdfs.Progress progress) {
        try (Pdfs p = new Pdfs(joined)) {
            if (p.pages != pages.size()) return false;
            for (int i = 0; i < p.pages; i++) {
                progress.at(i, p.pages);
                if (!p.same(i, in.get(pages.get(i)[0]), pages.get(i)[1])) return false;
            }
            return true;
        } catch (IOException | SecurityException e) {
            return false;
        }
    }

    // ---- my documents

    /** Changes the box, and shows the page again. */
    private interface Change {
        void run(Box b) throws IOException;
    }

    private void change(Change c) {
        try {
            c.run(Box.of(this));
        } catch (IOException e) {
            say(s(R.string.e_save));
        }
        Picker.changed(this);
        refresh();
    }

    private boolean locked() {
        return hasLock(this) && !unlocked;
    }

    @SuppressWarnings("deprecation") // the newer way needs a permission
    private void unlock() {
        Intent i = getSystemService(KeyguardManager.class).createConfirmDeviceCredentialIntent(s(R.string.box), null);
        if (i != null) {
            open(i, UNLOCK);
            return;
        }
        unlocked = true; // the phone has no lock any more, and removing it took the PIN
        refresh();
    }

    /** Opens My documents, with files that shall go in or none. */
    private void openBox(List<Uri> files, Work.Page before) {
        w.boxBefore = before;
        w.adding = files;
        w.arrange = false;
        go(Work.Page.BOX);
        if (locked()) unlock();
    }

    /** Shows a button in place of the documents. */
    private boolean closed(Parts p) {
        if (!locked()) return false;
        p.button(s(R.string.unlock), true, this::unlock);
        return true;
    }

    private void box(Parts p) {
        title(w.arrange ? R.string.arrange : R.string.box);
        if (closed(p)) return;
        Box box = Box.of(this);
        List<Box.Label> labels = box.labels();
        if (!w.arrange) {
            if (box.count() + labels.size() > 0) top.addView(Ui.icon(this, R.drawable.ic_sort, s(R.string.arrange), Look.now.soft, () -> {
                w.arrange = true;
                refresh();
            }));
            top.addView(Ui.icon(this, R.drawable.ic_more, s(R.string.settings), Look.now.soft, this::boxSettings));
        }
        if (box.count() == 0) p.note(s(R.string.box_empty));
        for (int i = 0; i < labels.size(); i++) label(p, box, labels.get(i), i == 0);
        List<Box.Doc> rest = box.docs("");
        if (!rest.isEmpty() && labels.isEmpty()) docs(p, rest);
        else if (!rest.isEmpty()) label(p, box, new Box.Label("", s(R.string.no_label)), true);
        p.button("+ " + s(R.string.label_new), false, () -> nameLabel(null));
        bottom.addView(w.arrange ? Ui.button(this, s(R.string.ready), true, this::back) : Ui.button(this, s(R.string.box_add), true, () -> pick(KEEP)));
        if (!w.adding.isEmpty()) scroll.post(() -> { // after the page is there
            if (!w.adding.isEmpty() && !isDestroyed() && (dialog == null || !dialog.isShowing())) describe(null);
        });
    }

    private void label(Parts p, Box box, Box.Label l, boolean first) {
        List<Box.Doc> docs = box.docs(l.id());
        boolean open = w.arrange || !w.closed.contains(l.id());
        LinearLayout line = Ui.line(this);
        line.setMinimumHeight(dp(48));
        TextView name = Ui.heading(this, l.name(), 18), n = Ui.text(this, String.valueOf(docs.size()), 14, Look.now.soft, 500);
        name.setPadding(dp(4), dp(6), dp(8), dp(6));
        line.addView(name, Ui.share());
        if (!w.arrange) {
            line.addView(n);
            ImageView v = new ImageView(this);
            v.setImageResource(R.drawable.ic_up);
            v.setImageTintList(ColorStateList.valueOf(Look.now.soft));
            v.setRotation(open ? 0 : 180);
            line.addView(v, Ui.size(this, 40, 24));
            line.setBackground(Ui.press(null));
            Ui.role(line);
            line.setOnClickListener(x -> {
                if (!w.closed.remove(l.id())) w.closed.add(l.id());
                refresh();
            });
        } else if (!l.id().isEmpty()) {
            if (!first) line.addView(Ui.icon(this, R.drawable.ic_up, s(R.string.file_up, l.name()), Look.now.text, () -> change(b -> b.upLabel(l.id()))));
            line.addView(Ui.icon(this, R.drawable.ic_edit, s(R.string.label) + ": " + l.name(), Look.now.text, () -> nameLabel(l)));
        }
        p.add(line, 8);
        if (open) docs(p, docs);
    }

    private void docs(Parts p, List<Box.Doc> docs) {
        for (int i = 0; i < docs.size(); i++) {
            Box.Doc d = docs.get(i);
            LinearLayout line = Ui.line(this), words = Ui.column(this);
            line.setBackground(Ui.press(Ui.shape(Look.now.card, dp(16))));
            line.setPadding(dp(12), dp(10), dp(4), dp(10));
            ImageView v = new ImageView(this);
            v.setImageResource(Shared.type(d.title()).startsWith("image/") ? R.drawable.ic_photo : R.drawable.ic_pages);
            v.setImageTintList(ColorStateList.valueOf(Look.now.accent));
            line.addView(v, Ui.size(this, 28, 28));
            words.setPadding(dp(12), 0, dp(4), 0);
            words.addView(Ui.text(this, d.name(), 16, Look.now.text, 600));
            words.addView(Ui.text(this, facts(d), 14, Look.now.soft, 400));
            line.addView(words, Ui.share());
            if (!w.arrange) {
                Ui.role(line);
                line.setOnClickListener(x -> openDoc(d.id(), 0));
                line.addView(Ui.icon(this, R.drawable.ic_share, s(R.string.send) + ": " + d.name(), Look.now.text, () -> send(d)));
            } else {
                if (i > 0) line.addView(Ui.icon(this, R.drawable.ic_up, s(R.string.file_up, d.name()), Look.now.text, () -> change(b -> b.up(d.id()))));
                line.addView(Ui.icon(this, R.drawable.ic_edit, s(R.string.edit_doc) + ": " + d.name(), Look.now.text, () -> describe(d)));
            }
            p.add(line, i == 0 ? 2 : 8);
        }
    }

    private String facts(Box.Doc d) {
        String day = Instant.ofEpochMilli(d.added()).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.ROOT));
        return (d.kind().isEmpty() ? "" : d.kind().toUpperCase(Locale.ROOT) + " · ") + size(Box.of(this).file(d).length()) + " · " + day;
    }

    private void send(Box.Doc d) {
        send(new ArrayList<>(List.of(Shared.uri(this, d))), Shared.type(d.title()));
    }

    private void nameLabel(Box.Label l) {
        Sheet c = new Sheet(this, s(l == null ? R.string.label_new : R.string.label));
        EditText name = c.parts.field(s(R.string.name), l == null ? "" : l.name(), WORDS, 40);
        if (l == null) ideas(c.parts, name);
        c.parts.button(s(R.string.save), true, () -> {
            if (Box.clean(name.getText().toString()).isEmpty()) {
                Parts.wrong(name, R.string.e_empty);
                return;
            }
            close(c, () -> change(b -> {
                if (l == null) b.addLabel(name.getText().toString());
                else b.renameLabel(l.id(), name.getText().toString());
            }));
        });
        if (l != null) {
            c.parts.add(Ui.button(this, s(R.string.delete), Look.now.bad, Look.now.field, () -> close(c, () -> change(b -> b.deleteLabel(l.id())))), 10);
            c.parts.note(s(R.string.delete_label)).setGravity(Gravity.CENTER);
        }
        show(c);
    }

    private static final int WORDS = InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;

    /** Common labels that are not there yet, to tap in place of typing. */
    private void ideas(Parts p, EditText name) {
        List<String> all = new ArrayList<>(List.of(s(R.string.l_id), s(R.string.l_study), s(R.string.l_money), s(R.string.l_photos)));
        for (Box.Label l : Box.of(this).labels()) all.remove(l.name());
        if (!all.isEmpty()) p.segments(2, all.toArray(new String[0]), -1, i -> {
            name.setText(all.get(i));
            name.setSelection(name.length());
        });
    }

    /** Asks for the name and the label of a document, or of the files that wait. */
    private void describe(Box.Doc d) {
        List<Uri> files = w.adding;
        boolean one = d != null || files.size() == 1;
        Sheet c = new Sheet(this, s(d == null ? R.string.box_add : R.string.edit_doc));
        String title = d != null ? d.title() : title(this, files.get(0)), kind = Box.kind(title);
        EditText name = one ? c.parts.field(s(R.string.name), d != null ? d.name() : bare(title), WORDS, 80) : null;
        if (!one) c.parts.note(s(R.string.files, String.valueOf(files.size())));
        String[] chosen = {d != null && Box.of(this).label(d.label()) != null ? d.label() : ""};
        List<Box.Label> labels = Box.of(this).labels();
        List<ImageView> ticks = new ArrayList<>();
        if (!labels.isEmpty()) {
            c.parts.label(s(R.string.label));
            labels.add(new Box.Label("", s(R.string.no_label)));
        }
        EditText[] fresh = {null};
        for (Box.Label l : labels) {
            ImageView tick = new ImageView(this);
            tick.setImageResource(R.drawable.ic_tick);
            tick.setImageTintList(ColorStateList.valueOf(Look.now.accent));
            tick.setVisibility(l.id().equals(chosen[0]) ? View.VISIBLE : View.INVISIBLE);
            ticks.add(tick);
            LinearLayout row = c.parts.row(l.name(), null, () -> {
                chosen[0] = l.id();
                fresh[0].setText("");
                for (ImageView t : ticks) t.setVisibility(t == tick ? View.VISIBLE : View.INVISIBLE);
            });
            row.addView(tick);
        }
        fresh[0] = c.parts.field(s(R.string.label_new), "", WORDS, 40);
        if (labels.isEmpty()) ideas(c.parts, fresh[0]);
        c.parts.button(s(R.string.save), true, () -> {
            String called = one ? name.getText().toString() : "", label = fresh[0].getText().toString();
            if (one && Box.clean(called).isEmpty()) {
                Parts.wrong(name, R.string.e_empty);
                return;
            }
            close(c, () -> {
                if (d != null) change(b -> b.change(d.id(), called, Box.clean(label).isEmpty() ? chosen[0] : b.addLabel(label)));
                else add(files, called, label, chosen[0]);
            });
        });
        c.setOnDismissListener(x -> {
            if (!isChangingConfigurations() && !locked() && w.adding == files) w.adding = new ArrayList<>();
        });
        show(c);
    }

    /** The name of a file with its ending, also for apps that leave one of them out. */
    private static String title(Context c, Uri u) {
        String s = display(c, u);
        if (s == null || s.isBlank()) s = "file";
        if (Box.kind(s).isEmpty()) {
            String more = MimeTypeMap.getSingleton().getExtensionFromMimeType(c.getContentResolver().getType(u));
            if (more != null) s += "." + more;
        }
        return s;
    }

    private static String bare(String title) {
        String kind = Box.kind(title), s = kind.isEmpty() ? title : title.substring(0, title.length() - kind.length() - 1);
        return s.replace('_', ' ');
    }

    private void add(List<Uri> files, String called, String newLabel, String chosen) {
        Work w = this.w;
        work(c -> {
            Box box = Box.of(c);
            int at = 0;
            try {
                String label = Box.clean(newLabel).isEmpty() ? chosen : box.addLabel(newLabel);
                w.closed.remove(label);
                for (Uri u : files) {
                    progress(w).at(at++, files.size());
                    String title = title(c, u);
                    try (InputStream in = c.getContentResolver().openInputStream(u)) {
                        if (in == null) throw new FileNotFoundException();
                        box.add(in, called.isEmpty() ? bare(title) : called, Box.kind(title), label);
                    }
                }
            } catch (FileNotFoundException | SecurityException e) {
                return a -> a.say(a.s(R.string.e_open));
            } catch (IOException e) {
                return a -> a.say(a.s(R.string.e_save));
            } finally {
                Picker.changed(c);
                MAIN.post(() -> {
                    if (w.window != null) w.window.refresh();
                });
            }
            return a -> a.say(a.s(R.string.saved));
        });
    }

    private void openDoc(String id, int page) {
        Work w = this.w;
        Box.Doc d = Box.of(this).doc(id);
        if (d == null) return;
        File f = Box.of(this).file(d);
        String type = Shared.type(d.title());
        Uri uri = Shared.uri(this, d);
        work(c -> {
            Bitmap b = null;
            int pages = 0;
            try {
                if (type.startsWith("image/")) {
                    b = Pictures.open(c, uri, 2_000_000);
                } else if (type.equals("application/pdf")) {
                    try (Pdfs p = new Pdfs(f)) {
                        pages = p.pages;
                        b = p.draw(page, 130);
                    }
                }
            } catch (IOException | RuntimeException e) {
                // it can still be shared, only not shown here
            }
            Bitmap picture = b;
            int all = pages;
            return a -> {
                if (!id.equals(w.doc) || w.page != Work.Page.DOC) {
                    w.saved = false;
                    w.where = null;
                }
                w.doc = id;
                w.docPage = page;
                w.docPages = all;
                w.docPicture = picture;
                a.go(Work.Page.DOC);
            };
        });
    }

    private void doc(Parts p) {
        Box box = Box.of(this);
        Box.Doc d = box.doc(w.doc);
        title(locked() || d == null ? s(R.string.box) : d.name());
        if (closed(p) || d == null) return;
        String type = Shared.type(d.title());
        if (w.docPicture != null) {
            ImageView v = new ImageView(this);
            v.setImageBitmap(w.docPicture);
            v.setContentDescription(d.name());
            v.setAdjustViewBounds(true);
            v.setMaxHeight(dp(520));
            v.setBackground(Ui.shape(Look.now.field, dp(14)));
            v.setPadding(dp(8), dp(8), dp(8), dp(8));
            body.addView(v, new LinearLayout.LayoutParams(Ui.FILL, Ui.WRAP));
        }
        if (w.docPages > 1) {
            LinearLayout line = Ui.line(this);
            line.setGravity(Gravity.CENTER);
            View back = Ui.icon(this, R.drawable.ic_back, s(R.string.page_back), Look.now.text, () -> openDoc(d.id(), w.docPage - 1));
            View next = Ui.icon(this, R.drawable.ic_back, s(R.string.page_next), Look.now.text, () -> openDoc(d.id(), w.docPage + 1));
            next.setRotation(180);
            back.setVisibility(w.docPage > 0 ? View.VISIBLE : View.INVISIBLE);
            next.setVisibility(w.docPage < w.docPages - 1 ? View.VISIBLE : View.INVISIBLE);
            TextView n = Ui.text(this, (w.docPage + 1) + " / " + w.docPages, 16, Look.now.text, 600);
            n.setPadding(dp(14), 0, dp(14), 0);
            line.addView(back);
            line.addView(n);
            line.addView(next);
            p.add(line, 4);
        }
        Box.Label l = box.label(d.label());
        Parts c = card(p, 10);
        LinearLayout row = c.row(d.name(), (l == null ? s(R.string.no_label) : l.name()) + "\n" + facts(d), () -> describe(d));
        ImageView edit = new ImageView(this);
        edit.setImageResource(R.drawable.ic_edit);
        edit.setImageTintList(ColorStateList.valueOf(Look.now.soft));
        row.addView(edit, Ui.size(this, 24, 24));
        if (type.startsWith("image/") || type.equals("application/pdf")) c.button(s(R.string.use), false, () -> {
            w.given = new ArrayList<>(List.of(Shared.uri(this, d)));
            w.givenPdf = type.equals("application/pdf");
            w.givenOurs = true;
            go(Work.Page.HOME);
        });
        c.button(s(R.string.open), false, () -> open(new Intent(Intent.ACTION_VIEW).setDataAndType(Shared.uri(this, d), type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), 0));
        c.add(Ui.button(this, s(R.string.delete), Look.now.bad, Look.now.field, () -> {
            Sheet sure = new Sheet(this, s(R.string.delete));
            sure.parts.note(s(R.string.delete_doc, d.name()));
            sure.parts.add(Ui.button(this, s(R.string.delete), Look.now.bad, Look.now.field, () -> close(sure, () -> {
                w.page = Work.Page.BOX;
                w.docPicture = null;
                change(b -> b.delete(d.id()));
            })), 12);
            show(sure);
        }), 12);
        if (!hasLock(this)) {
            Parts where = card(p, 12);
            where.note(s(R.string.pick_box));
            path(where, "Form Ready › " + (l == null ? "" : l.name() + " › ") + d.title());
        }
        place(p);
        bottom.addView(Ui.button(this, s(R.string.send), true, () -> send(d)));
        boolean direct = Build.VERSION.SDK_INT >= 29;
        LinearLayout two = new LinearLayout(this);
        if (direct) two.addView(Ui.button(this, s(w.saved ? R.string.saved : R.string.save), false, () -> {
            if (!w.saved) keep(null);
        }), new LinearLayout.LayoutParams(0, Ui.FILL, 1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, Ui.FILL, 1);
        right.leftMargin = direct ? dp(10) : 0;
        two.addView(Ui.button(this, s(R.string.save_other), false, this::folder), right);
        bottom.addView(two, Ui.below(this, 10));
    }

    private void boxSettings() {
        Sheet c = new Sheet(this, s(R.string.box));
        c.parts.toggle(s(R.string.lock), s(R.string.lock_more), hasLock(this), on -> {
            c.dismiss();
            if (on && !getSystemService(KeyguardManager.class).isDeviceSecure()) {
                say(s(R.string.lock_none));
                return;
            }
            unlocked = true;
            prefs.edit().putBoolean("lock", on).apply();
            Picker.changed(this);
            refresh();
        });
        if (Box.of(this).count() > 0) c.parts.row(s(R.string.zip_save), s(R.string.zip_note), () -> close(c, () ->
            open(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/zip").putExtra(Intent.EXTRA_TITLE, "form-ready-" + now() + ".zip"), ZIP_TO)));
        c.parts.row(s(R.string.zip_back), null, () -> close(c, () -> pick(ZIP_FROM)));
        show(c);
    }

    private void zip(Uri file, boolean save) {
        Work w = this.w;
        work(c -> {
            if (save) {
                try (OutputStream out = c.getContentResolver().openOutputStream(file)) {
                    Box.of(c).zip(out, progress(w));
                } catch (IOException | RuntimeException e) {
                    try {
                        DocumentsContract.deleteDocument(c.getContentResolver(), file); // half a ZIP helps nobody
                    } catch (IOException | RuntimeException again) {
                        // the place doesn't allow it
                    }
                    if (e instanceof CancellationException) throw e;
                    return a -> a.say(a.s(R.string.e_save));
                }
                return a -> a.say(a.s(R.string.saved));
            }
            int n;
            try (InputStream in = c.getContentResolver().openInputStream(file)) {
                n = Box.of(c).unzip(in, (at, all) -> {
                    if (w.stop) throw new CancellationException();
                });
            } finally {
                Picker.changed(c);
                MAIN.post(() -> {
                    if (w.window != null) w.window.refresh();
                });
            }
            return a -> a.say(a.s(R.string.zip_done, String.valueOf(n)));
        });
    }

    // ---- other kinds of files

    private void convert(Parts p) {
        title(R.string.convert);
        Parts c = card(p, 0);
        c.row(w.filesArePdf ? w.pdfName + ".pdf" : s(R.string.photos, String.valueOf(w.files.size())), w.filesArePdf ? s(R.string.pages, String.valueOf(w.pdfPages)) : null, null);
        c.label(s(R.string.to));
        String[] kinds = w.filesArePdf ? new String[] {"JPG", "PNG"} : new String[] {"JPG", "PNG", "WEBP", "PDF"};
        c.segments(kinds.length, kinds, w.to, i -> w.to = i);
        TextView note = c.note(s(R.string.clean_file));
        note.setPadding(0, dp(8), 0, 0);
        bottom.addView(Ui.button(this, s(R.string.convert), true, () -> {
            if (w.to == 3) {
                w.papers.clear();
                opened(PAPERS, w.files);
            } else {
                makeKinds(new String[] {"jpg", "png", "webp"}[w.to]);
            }
        }));
    }

    private void makeKinds(String kind) {
        Work w = this.w;
        List<Uri> files = w.files;
        boolean pdf = w.filesArePdf;
        File from = w.pdf;
        String pdfName = w.pdfName;
        work(c -> {
            List<File> made = new ArrayList<>();
            Set<String> names = new HashSet<>();
            Bitmap first = null;
            long bytes = 0;
            String px = null;
            try (Pdfs in = pdf ? new Pdfs(from) : null) {
                int all = pdf ? in.pages : files.size();
                for (int i = 0; i < all; i++) {
                    progress(w).at(i, all);
                    Bitmap b = pdf ? in.draw(i, 200) : Pictures.open(c, files.get(i), Pictures.HUGE);
                    String name = pdf ? pdfName + "-" + (i + 1) : name(c, files.get(i)), base = name;
                    for (int n = 2; !names.add(name); n++) name = base + "-" + n;
                    File f = fresh(c, name, kind);
                    Files.write(f.toPath(), Pictures.pack(kind.equals("jpg") ? Pictures.flat(b, false) : b, kind, 94));
                    made.add(f);
                    bytes += f.length();
                    if (i == 0) {
                        px = b.getWidth() + " × " + b.getHeight() + " px";
                        double by = Math.min(1, 900.0 / Math.max(b.getWidth(), b.getHeight()));
                        first = Pictures.size(b, Math.max(1, (int) (b.getWidth() * by)), Math.max(1, (int) (b.getHeight() * by)));
                    }
                }
            }
            Bitmap preview = first;
            String size = size(bytes), pixels = px;
            return a -> {
                w.result(made, preview);
                w.facts.add(new String[] {size, made.size() == 1 ? pixels : a.s(R.string.files, String.valueOf(made.size()))});
                w.facts.add(new String[] {kind.toUpperCase(Locale.ROOT), a.s(R.string.clean_file)});
                a.refresh();
            };
        });
    }

    // ---- the result

    private void done(Parts p) {
        title(R.string.ready);
        top.addView(Ui.icon(this, R.drawable.ic_close, s(R.string.close), Look.now.soft, () -> {
            w.picture = w.preview = null;
            go(Work.Page.HOME);
        }));
        ImageView v = new ImageView(this);
        v.setImageBitmap(w.preview);
        v.setContentDescription(w.done.get(0).getName());
        v.setScaleType(ImageView.ScaleType.FIT_CENTER);
        v.setAdjustViewBounds(true);
        v.setBackground(Ui.shape(Look.now.field, dp(18)));
        v.setPadding(dp(14), dp(14), dp(14), dp(14));
        boolean wide = w.preview != null && w.preview.getWidth() > w.preview.getHeight() * 1.5;
        body.addView(v, new LinearLayout.LayoutParams(Ui.FILL, dp(wide ? 190 : 300)));
        Parts c = card(p, 12);
        for (String[] fact : w.facts) {
            LinearLayout row = c.row(fact[0], fact[1], null);
            ImageView tick = new ImageView(this);
            tick.setImageResource(R.drawable.ic_tick);
            tick.setImageTintList(ColorStateList.valueOf(Look.now.good));
            row.addView(tick, 0, Ui.size(this, 36, 24));
        }
        if (w.soft) c.note(s(R.string.soft)).setTextColor(Look.now.bad);
        if (w.poor) c.note(s(R.string.poor)).setTextColor(Look.now.bad);
        if (w.pictures) c.note(s(R.string.shrink_note));
        place(p);
        p.button(s(R.string.box_keep), false, () -> {
            List<Uri> files = new ArrayList<>();
            for (File f : w.done) files.add(Shared.uri(this, f));
            openBox(files, Work.Page.DONE);
        });
        boolean direct = Build.VERSION.SDK_INT >= 29; // older ones ask for the folder
        bottom.addView(Ui.button(this, s(w.saved ? R.string.saved : R.string.save), !w.saved, () -> {
            if (!direct) folder();
            else if (!w.saved) keep(null);
        }));
        LinearLayout two = new LinearLayout(this);
        if (direct) two.addView(Ui.button(this, s(R.string.save_other), false, this::folder), new LinearLayout.LayoutParams(0, Ui.FILL, 1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, Ui.FILL, 1);
        right.leftMargin = direct ? dp(10) : 0;
        two.addView(Ui.button(this, s(R.string.send), false, this::send), right);
        bottom.addView(two, Ui.below(this, 10));
    }

    /** The path of the file that was just saved. */
    private void place(Parts p) {
        if (w.where == null) return;
        Parts c = card(p, 12);
        c.list.addView(Ui.text(this, s(R.string.saved_in), 14, Look.now.good, 600));
        path(c, w.where);
        c.note(s(R.string.pick_there));
    }

    private void path(Parts p, String path) {
        TextView t = Ui.text(this, path, 16, Look.now.text, 600);
        t.setTextIsSelectable(true);
        p.add(t, 4);
    }

    private void folder() {
        open(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), FOLDER);
    }

    private void keep(Uri folder) {
        Work w = this.w;
        List<Save.Item> files = new ArrayList<>();
        Box.Doc d = w.page == Work.Page.DOC ? Box.of(this).doc(w.doc) : null;
        if (d != null) files.add(new Save.Item(Box.of(this).file(d), d.title()));
        else if (w.page == Work.Page.DONE) for (File f : w.done) files.add(new Save.Item(f, f.getName()));
        if (files.isEmpty()) return;
        work(c -> {
            String where;
            try {
                where = folder == null ? Save.downloads(c, files) : Save.folder(c, folder, files);
            } catch (IOException | RuntimeException e) {
                return a -> a.say(a.s(R.string.e_save));
            }
            return a -> {
                if (folder == null) w.saved = true;
                w.where = where;
                a.refresh();
                a.scroll.post(() -> a.scroll.fullScroll(View.FOCUS_DOWN));
            };
        });
    }

    private void send() {
        ArrayList<Uri> all = new ArrayList<>();
        for (File f : w.done) all.add(Shared.uri(this, f));
        send(all, Shared.type(w.done.get(0).getName()));
    }

    private void send(ArrayList<Uri> all, String type) {
        Intent i = new Intent(all.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE).setType(type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        if (all.size() == 1) i.putExtra(Intent.EXTRA_STREAM, all.get(0));
        else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, all);
        ClipData d = ClipData.newRawUri(null, all.get(0));
        for (int n = 1; n < all.size(); n++) d.addItem(new ClipData.Item(all.get(n)));
        i.setClipData(d);
        startActivity(Intent.createChooser(i, null).putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new android.content.ComponentName[] {getComponentName()}));
    }

    // ---- settings

    private void settings() {
        Sheet sheet = new Sheet(this, s(R.string.settings));
        String[] codes = {"", "en", "kn", "hi", "te", "ta", "ml", "mr", "gu", "bn", "pa", "or"};
        String[] languages = {s(R.string.like_phone), "English", "ಕನ್ನಡ", "हिन्दी", "తెలుగు", "தமிழ்", "മലയാളം", "मराठी", "ગુજરાતી", "বাংলা", "ਪੰਜਾਬੀ", "ଓଡ଼ିଆ"};
        String[] looks = {s(R.string.like_phone), s(R.string.light), s(R.string.dark)};
        int language = Math.max(0, List.of(codes).indexOf(prefs.getString("language", ""))), look = prefs.getInt("look", 0);
        sheet.parts.row(s(R.string.language), languages[language], () -> close(sheet, () -> show(Sheet.choose(this, s(R.string.language), languages, language, i -> {
            prefs.edit().putString("language", codes[i]).apply();
            recreate();
        }))));
        sheet.parts.row(s(R.string.look), looks[look], () -> close(sheet, () -> show(Sheet.choose(this, s(R.string.look), looks, look, i -> {
            prefs.edit().putInt("look", i).apply();
            recreate();
        }))));
        sheet.parts.row(s(R.string.privacy), null, () -> close(sheet, () -> {
            Sheet p = new Sheet(this, s(R.string.privacy));
            p.parts.note(s(R.string.privacy_text));
            show(p);
        }));
        sheet.parts.note("Form Ready " + BuildConfig.VERSION_NAME + " · Sqube");
        show(sheet);
    }
}
