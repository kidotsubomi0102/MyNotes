package com.yinji.mynotes.offline;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.util.AtomicFile;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

import java.io.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Offline-only viewer. Storage access is limited to user-selected documents. */
public class MainActivity extends Activity {
    private static final String APPEARANCE = "appearance", DARK_MODE = "dark_mode";
    private static final int PICK = 1, SAVE = 2, HISTORY = 3;
    private static final ExecutorService IO = Executors.newSingleThreadExecutor();
    private TextView status, syncTime, historyText;
    private ImageButton themeButton;
    private Button openBtn, clearBtn, exportBtn, gachaExportBtn, copyJsonBtn, copyGachaBtn;
    private LinearLayout root, columns, overview, actions, inventory;
    private ScrollView scroll;
    private int BG, CARD, FIELD, TEXT, MUTED, ACCENT, EDGE, TONAL, ON_PRIMARY, ON_TONAL;
    private final TextView[] stats = new TextView[3], counts = new TextView[6];
    private Archive save, history;
    private boolean working;

    @Override protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        SharedPreferences prefs = base.getSharedPreferences(APPEARANCE, MODE_PRIVATE);
        if (prefs.contains(DARK_MODE)) {
            // 仅覆盖当前应用的夜间模式，其余配置继续跟随系统。
            Configuration override = new Configuration();
            override.uiMode = prefs.getBoolean(DARK_MODE, false)
                    ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO;
            applyOverrideConfiguration(override);
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);

        BG = getColor(R.color.page);
        CARD = getColor(R.color.panel);
        FIELD = getColor(R.color.field);
        TEXT = getColor(R.color.ink);
        MUTED = getColor(R.color.muted);
        EDGE = getColor(R.color.edge);
        TONAL = getColor(R.color.tonal);
        ACCENT = getColor(R.color.accent);
        ON_PRIMARY = getColor(R.color.on_accent);
        ON_TONAL = getColor(R.color.on_tonal);

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);
        scroll.setOnApplyWindowInsetsListener((v, insets) -> {
            int l=insets.getSystemWindowInsetLeft(), t=insets.getSystemWindowInsetTop();
            int r=insets.getSystemWindowInsetRight(), b=insets.getSystemWindowInsetBottom();
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets safe = insets.getInsets(android.view.WindowInsets.Type.systemBars()
                        | android.view.WindowInsets.Type.displayCutout() | android.view.WindowInsets.Type.ime());
                l = safe.left; t = safe.top; r = safe.right; b = safe.bottom;
            }
            v.setPadding(l,t,r,b);
            return insets;
        });
        root = stack();
        scroll.addView(root);
        root.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob) -> {
            if (r-l != or-ol) fitWidth(r-l);
        });
        LinearLayout bar = row();
        bar.addView(icon(R.drawable.mynotes_logo, 0), new LinearLayout.LayoutParams(dp(44), dp(44)));
        TextView title = heading("MY 档案", 21);
        title.setPadding(dp(6),0,0,0);
        bar.addView(title, weight());
        boolean dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
        themeButton = new ImageButton(this);
        themeButton.setBackground(ripple(TONAL,24));
        themeButton.setPadding(0,0,0,0);
        themeButton.setScaleType(ImageView.ScaleType.CENTER);
        themeButton.setImageResource(dark ? R.drawable.ic_light_mode : R.drawable.ic_dark_mode);
        themeButton.setColorFilter(ON_TONAL);
        themeButton.setContentDescription(dark ? "切换到浅色模式" : "切换到深色模式");
        themeButton.setOnClickListener(v -> {

            v.setEnabled(false);
            getSharedPreferences(APPEARANCE, MODE_PRIVATE).edit().putBoolean(DARK_MODE, !dark).apply();
            recreate();
        });
        bar.addView(themeButton, new LinearLayout.LayoutParams(dp(48),dp(48)));
        bar.setMinimumHeight(dp(64));
        root.addView(bar);

        columns = stack();
        overview = stack();
        actions = stack();
        columns.addView(overview);
        columns.addView(actions);
        root.addView(columns);

        LinearLayout head = stack();
        head.setBackground(round(getColor(R.color.orbit),24,0));
        head.setPadding(dp(20),dp(18),dp(20),dp(18));
        TextView label = text("BanG Dream! Our Notes",12,0xFFD6DAFF);
        label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        head.addView(label);
        status = text("未导入存档",23,Color.WHITE);
        status.setTypeface(Typeface.DEFAULT_BOLD);
        status.setPadding(0, dp(5), 0, 0);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        head.addView(status);
        syncTime = text("",12,0xFFE0E3FF);
        syncTime.setPadding(0,dp(4),0,0);
        head.addView(syncTime);
        LinearLayout numbers = row();
        numbers.setPadding(0,dp(18),0,0);
        String[] titles = {"成员卡","留影","谱面成绩"};
        for(int i=0;i<3;i++) {
            if(i>0) {
                View line = new View(this);
                line.setBackgroundColor(0x3FFFFFFF);
                numbers.addView(line,new LinearLayout.LayoutParams(dp(1),dp(28)));
            }
            LinearLayout cell = stack();
            cell.setGravity(Gravity.CENTER);
            stats[i] = text("—",22,Color.WHITE);
            stats[i].setTypeface(Typeface.DEFAULT_BOLD);
            stats[i].setGravity(Gravity.CENTER);
            cell.addView(stats[i]);
            TextView caption = text(titles[i],12,0xFFE3E6FF);
            caption.setGravity(Gravity.CENTER);
            cell.addView(caption);
            numbers.addView(cell,weight());
        }
        head.addView(numbers);
        head.setOnClickListener(v -> showDetails());
        head.setContentDescription("查看档案详情");
        overview.addView(head, gap(6));

        LinearLayout local = card(actions, "本地档案", R.drawable.ic_sync);
        local.addView(text("选择存档快照或抽卡记录 JSON，文件只在本机处理。",13,MUTED),gap(10));
        openBtn = primary("导入 JSON 文件");
        openBtn.setOnClickListener(v -> pick());
        local.addView(openBtn,gap(12));
        historyText = text("",13,MUTED);
        local.addView(historyText,gap(8));
        clearBtn = button("清除本地副本",FIELD,ON_TONAL);
        clearBtn.setOnClickListener(v -> confirmClear());
        local.addView(clearBtn,gap(8));

        LinearLayout files = card(actions, "数据导出", R.drawable.ic_archive);
        ((LinearLayout.LayoutParams)files.getLayoutParams()).topMargin = dp(16);
        exportBtn = button("导出存档快照 JSON",FIELD,TEXT);
        gachaExportBtn = button("导出抽卡记录",FIELD,TEXT);
        exportBtn.setOnClickListener(v -> exportFile(false));
        gachaExportBtn.setOnClickListener(v -> exportFile(true));
        Button[] exports = {exportBtn,gachaExportBtn};
        for(int i=0;i<exports.length;i++) {
            final boolean gachaOnly = i == 1;
            Button b = exports[i];
            b.setGravity(Gravity.CENTER_VERTICAL|Gravity.START);
            b.setMinHeight(dp(52));
            b.setPaddingRelative(dp(12),dp(12),dp(8),dp(12));
            b.setLetterSpacing(0f);
            b.setBackground(ripple(FIELD,14));
            decorate(b,R.drawable.ic_download,ACCENT,20);
            b.setCompoundDrawablePadding(dp(6));

            Button cp = button("复制",TONAL,ON_TONAL);
            cp.setBackground(ripple(TONAL,14));
            cp.setPadding(dp(12),0,dp(12),0);
            cp.setLetterSpacing(0f);
            cp.setGravity(Gravity.CENTER);
            decorate(cp,R.drawable.ic_copy,ON_TONAL,18);
            cp.setCompoundDrawablePadding(dp(4));
            cp.setContentDescription(gachaOnly ? "复制抽卡记录 JSON" : "复制存档快照 JSON");
            cp.setOnClickListener(v -> copyFile(gachaOnly));
            if (i == 0) copyJsonBtn = cp; else copyGachaBtn = cp;

            LinearLayout line = row();
            line.setBaselineAligned(false);
            line.addView(b,weight());
            // 导出文字换行时，右侧复制键随行高一起增长。
            LinearLayout.LayoutParams cpLp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.MATCH_PARENT);
            cpLp.setMarginStart(dp(8));
            line.addView(cp,cpLp);
            files.addView(line,gap(i==0 ? 14 : 8));
        }
        inventory = card(overview, "档案统计", R.drawable.ic_chart);
        ((LinearLayout.LayoutParams)inventory.getLayoutParams()).topMargin=dp(16);
        String[] groups = {"角色","羁绊","乐队道具","物品","普通任务","乐曲"};
        for (int i=0; i<groups.length; i+=2) {
            LinearLayout pair = row();
            for (int j=i; j<i+2; j++) {
                LinearLayout entry = row();
                entry.setBackground(round(FIELD,14,0));
                entry.setPadding(dp(12),dp(14),dp(12),dp(14));
                entry.addView(text(groups[j],14,MUTED),weight());
                counts[j] = heading("—",18);
                counts[j].setTextColor(ON_TONAL);
                entry.addView(counts[j]);
                LinearLayout.LayoutParams slot = weight();
                if(j>i) slot.setMarginStart(dp(8));
                pair.addView(entry,slot);
            }
            inventory.addView(pair,gap(i==0 ? 14 : 8));
        }
        TextView ver = text(versionLabel(),12,MUTED);
        ver.setGravity(Gravity.CENTER);
        root.addView(ver,gap(14));
        fitWidth(getResources().getDisplayMetrics().widthPixels);
        setContentView(scroll);
        refresh();
    }

    private AtomicFile local(boolean records) {
        return new AtomicFile(new File(getFilesDir(), records ? "history.json" : "save.json"));
    }

    private Archive load(boolean records) {
        try (InputStream in = local(records).openRead()) {
            Archive item = Archive.read(in);
            return item.isHistory == records ? item : null;
        } catch (Exception ignored) { return null; }
    }

    private void refresh() {
        busy(true);
        IO.execute(() -> {
            Archive a = load(false), b = load(true);
            finishTask(() -> { save = a; history = b; });
        });
    }

    private void finishTask(Runnable result) {
        runOnUiThread(() -> {
            if (isDestroyed() || isFinishing()) return;
            result.run();
            busy(false);
        });
    }

    private void enable(View v, boolean on) {
        v.setEnabled(on);
        v.setAlpha(on ? 1f : .54f);
    }

    private void busy(boolean on) {
        working = on;
        enable(themeButton,!on);
        enable(openBtn,!on);
        enable(clearBtn,!on);
        enable(exportBtn,!on && save != null);
        enable(copyJsonBtn,!on && save != null);
        enable(gachaExportBtn,!on && history != null);
        enable(copyGachaBtn,!on && history != null);
        openBtn.setText(on ? "正在处理…" : "导入 JSON 文件");
        status.setText(save == null ? "未导入存档" : "玩家档案");
        syncTime.setText(save == null ? "导入存档快照后可查看统计" :
                (save.id.isEmpty() ? "已载入本地快照" : "ID " + save.id));
        for (int i = 0; i < stats.length; i++)
            stats[i].setText(save == null ? "—" : String.valueOf(save.numbers[i]));
        for (int i = 0; i < counts.length; i++)
            counts[i].setText(save == null ? "—" : String.valueOf(save.numbers[i+3]));
        historyText.setText(history == null ? "未导入抽卡记录" : "抽卡记录 · " + history.batches + " 批");
        clearBtn.setVisibility(save == null && history == null ? View.GONE : View.VISIBLE);
    }

    private void pick() {
        Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("*/*");
        try { startActivityForResult(pick, PICK); }
        catch (ActivityNotFoundException e) { toast("系统没有可用的文件选择器"); }
    }

    private void exportFile(boolean records) {
        Intent create = new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType("application/json")
                .putExtra(Intent.EXTRA_TITLE, records ? "MYgacha.json" : "MYrecord.json");
        try { startActivityForResult(create, records ? HISTORY : SAVE); }
        catch (ActivityNotFoundException e) { toast("系统没有可用的文件选择器"); }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (!"content".equals(uri.getScheme())) { toast("请选择系统文件管理器中的文档"); return; }
        if (request == PICK) {
            busy(true);
            IO.execute(() -> {
                try (InputStream in = getContentResolver().openInputStream(uri)) {
                    Archive a = Archive.read(in);
                    finishTask(() -> confirmImport(a));
                } catch (Exception e) {
                    finishTask(() -> toast("无法导入。请选择有效的存档或抽卡 JSON，大小不超过 12 MiB。"));
                }
            });
        } else if (request == SAVE || request == HISTORY) {
            boolean records = request == HISTORY;
            busy(true);
            IO.execute(() -> {
                try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                    Archive a = load(records);
                    if (a == null) throw new IOException();
                    a.write(out);
                } catch (Exception e) { finishTask(() -> toast("导出失败，请检查保存位置")); return; }
                finishTask(() -> toast("已导出 JSON"));
            });
        }
    }

    private void confirmImport(Archive a) {
        String type = a.isHistory ? "抽卡记录" : "存档快照";
        boolean replace = (a.isHistory ? history : save) != null;
        new AlertDialog.Builder(this).setTitle("导入" + type)
                .setMessage((replace ? "将替换同类本地副本。" : "将在应用内保存一份副本。")
                        + "原文件不会被修改。请只导入自己的档案。")
                .setPositiveButton(replace ? "替换" : "导入", (dialog, which) -> store(a))
                .setNegativeButton("取消", null).show();
    }

    private void store(Archive a) {
        busy(true);
        IO.execute(() -> {
            AtomicFile file = local(a.isHistory);
            FileOutputStream out = null;
            try {
                out = file.startWrite();
                a.write(out);
                file.finishWrite(out);
            } catch (Exception e) {
                if (out != null) file.failWrite(out);
                finishTask(() -> toast("保存副本失败，请检查可用空间"));
                return;
            }
            finishTask(() -> {
                if (a.isHistory) history = a; else save = a;
                toast("已导入");
            });
        });
    }

    private void copyFile(boolean records) {
        Archive a = records ? history : save;
        if (a == null) return;
        try {
            String json = new String(a.bytes, java.nio.charset.StandardCharsets.UTF_8);
            ClipData clip = ClipData.newPlainText(records ? "抽卡记录" : "存档快照", json);
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                android.os.PersistableBundle extras = new android.os.PersistableBundle();
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
            }
            getSystemService(ClipboardManager.class).setPrimaryClip(clip);
            toast("已复制，请注意档案隐私");
        } catch (Exception e) { toast("剪贴板无法接收此内容，请改用导出文件"); }
    }

    private void confirmClear() {
        new AlertDialog.Builder(this).setTitle("清除本地副本？")
                .setMessage("移除应用内的存档和抽卡记录副本。原文件和已导出的文件会保留。")
                .setNegativeButton("取消", null)
                .setPositiveButton("清除", (dialog, which) -> {
                    busy(true);
                    IO.execute(() -> {
                        local(false).delete();
                        local(true).delete();
                        finishTask(() -> { save = null; history = null; });
                    });
                }).show();
    }

    private void showDetails() {
        if (working) return;
        StringBuilder info = new StringBuilder(syncTime.getText());
        if (save != null) {
            String[] labels = {"成员卡","留影","谱面成绩","角色","羁绊","乐队道具","物品","普通任务","乐曲"};
            for (int i=0; i<labels.length; i++) info.append("\n").append(labels[i]).append("  ").append(save.numbers[i]);
        }
        info.append("\n\n").append(historyText.getText());
        new AlertDialog.Builder(this).setTitle("档案详情").setMessage(info)
                .setPositiveButton("关闭",null).show();
    }

    private String versionLabel() {
        String name = getString(R.string.app_name);
        try {
            String version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
            return name + "   ·   " + version;
        } catch (android.content.pm.PackageManager.NameNotFoundException e) {
            return name;
        }
    }

    private void fitWidth(int width) {
        boolean wide = width >= dp(740);
        inventory.setVisibility(wide ? View.VISIBLE : View.GONE);
        int padding = Math.max(dp(wide ? 26 : 16), (width-dp(wide ? 1040 : 520))/2);
        root.setPadding(padding,dp(wide ? 16 : 4),padding,dp(28));
        columns.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        overview.setLayoutParams(wide ? weight() : gap(0));
        LinearLayout.LayoutParams right = wide ? weight() : gap(0);
        right.setMarginStart(wide ? dp(16) : 0);
        actions.setLayoutParams(right);
        actions.setPadding(0,wide ? 0 : dp(10),0,0);
    }

    private LinearLayout stack() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private LinearLayout row() {
        LinearLayout box = new LinearLayout(this);
        box.setGravity(Gravity.CENTER_VERTICAL);
        return box;
    }

    private LinearLayout.LayoutParams weight() { return new LinearLayout.LayoutParams(0,-2,1f); }
    private LinearLayout.LayoutParams gap(int top) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin = dp(top);
        return lp;
    }

    private ImageView icon(int id,int color) {
        ImageView v = new ImageView(this);
        v.setImageResource(id);
        if(color!=0)v.setColorFilter(color);
        v.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    private LinearLayout card(LinearLayout parent, String title, int id) {
        LinearLayout box = stack();
        box.setPadding(dp(16),dp(17),dp(16),dp(16));
        box.setBackground(round(CARD,22,EDGE));
        LinearLayout header = row();
        header.addView(icon(id,ACCENT),new LinearLayout.LayoutParams(dp(22),dp(22)));
        TextView name = heading(title,17);
        name.setPadding(dp(9),0,0,0);
        header.addView(name,weight());
        box.addView(header);
        parent.addView(box,gap(6));
        return box;
    }

    private GradientDrawable round(int fill,int radius,int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        if(stroke!=0)d.setStroke(dp(1),stroke);
        return d;
    }

    private android.graphics.drawable.RippleDrawable ripple(int fill,int r) {
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x355E73C9),round(fill,r,0),null);
    }

    private Button button(String label,int bg,int fg) {
        Button b = new Button(this);
        b.setStateListAnimator(null);
        b.setAllCaps(false);
        b.setText(label);
        b.setTextColor(fg);
        b.setTextSize(14);
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        b.setMinHeight(dp(48));
        b.setMinimumHeight(dp(48));
        b.setPadding(dp(10),dp(8),dp(10),dp(8));
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));
        b.setBackground(ripple(bg,26));
        return b;
    }

    private void decorate(TextView target,int id,int color,int size) {
        android.graphics.drawable.Drawable mark = getDrawable(id).mutate();
        mark.setTint(color);
        mark.setBounds(0,0,dp(size),dp(size));
        target.setCompoundDrawablesRelative(mark,null,null,null);
        target.setCompoundDrawablePadding(dp(8));
    }

    private Button primary(String label) {
        Button b = button(label,ACCENT,ON_PRIMARY);
        b.setTextSize(15);
        return b;
    }

    private TextView heading(String title, int sp) {
        TextView v = text(title,sp,TEXT);
        v.setTypeface(Typeface.DEFAULT_BOLD);
        return v;
    }

    private TextView text(String s, int sp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(dp(4), 1f);
        return t;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
