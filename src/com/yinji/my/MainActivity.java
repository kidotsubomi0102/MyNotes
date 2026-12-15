package com.yinji.my;

import android.app.Activity;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.graphics.Typeface;
import android.view.Gravity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Map;

/** MyNotes：OurNotes 档案同步（邮箱登录 → 换凭证 → 联网拉取 → 增量入库 → 导出 haneoka JSON） */
public class MainActivity extends Activity {

    private static final String APPEARANCE = "appearance";
    private static final String DARK_MODE = "dark_mode";
    private static final String NOTICE = "notice";
    private static final String NOTICE_ACCEPTED = "accepted_v1";
    private ImageButton themeButton;
    private boolean changingTheme;
    private TextView status, detail;
    private String summary;
    private EditText inEmail, inPwd, inId, inCred;
    private Button loginBtn, credBtn, logBtn, pairBtn, exportBtn, gachaExportBtn;
    private Button copyJsonBtn, copyGachaBtn;
    private Db db;
    private LinearLayout root;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private int BG, CARD, FIELD, TEXT, MUTED, ACCENT, EDGE, TONAL, ON_PRIMARY, ON_TONAL;
    private final TextView[] stats = new TextView[3];
    private final TextView[] counts = new TextView[6];
    private final String[] countTables = {"character","friendship","band_item","item","mission","live_music"};
    private LinearLayout inventory;
    private final LinearLayout[] panels = new LinearLayout[3];
    private final Button[] tabs = new Button[3];
    private int selectedTab;
    private LinearLayout columns, overview, actions;
    private TextView syncTime;
    private ScrollView scroll;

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
        db = new Db(this);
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
            changingTheme = true;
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
        status = text("尚未同步",23,Color.WHITE);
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

        detail = text("",13,MUTED);
        detail.setTextIsSelectable(true);
        detail.setPadding(dp(8), dp(6), dp(8), dp(2));
        detail.setVisibility(View.GONE);
        detail.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int start,int count,int after){}
            public void onTextChanged(CharSequence s,int start,int before,int count){}
            public void afterTextChanged(android.text.Editable s){
                detail.setVisibility(s.length()==0 ? View.GONE : View.VISIBLE);
            }
        });
        overview.addView(detail);

        LinearLayout sync = card(actions, "同步档案", R.drawable.ic_sync);
        LinearLayout modes = row();
        modes.setBackground(round(FIELD,24,0));
        modes.setPadding(dp(3),dp(3),dp(3),dp(3));
        sync.addView(modes,gap(14));
        String[] names = {"游戏日志","邮箱","已有凭证"};
        for(int i=0;i<3;i++){
            final int n = i;
            tabs[i] = button(names[i], FIELD, MUTED);
            tabs[i].setPadding(dp(2),dp(6),dp(2),dp(6));
            tabs[i].setTextSize(13);
            tabs[i].setOnClickListener(v -> selectTab(n));
            modes.addView(tabs[i],weight());
            panels[i]=stack();
            sync.addView(panels[i],gap(14));
        }
        LinearLayout logCard = panels[0];
        File keyDir = getExternalFilesDir(null);
        boolean importedKey = keyDir != null && AdbKey.imported(keyDir);
        logCard.addView(text(importedKey ? "已导入电脑密钥" : "通过本机无线调试读取游戏日志。",13,MUTED));
        logBtn = primary("读取并同步");
        logCard.addView(logBtn,gap(12));
        logBtn.setOnClickListener(v -> readLogAndSync());
        LinearLayout options = row();
        pairBtn = button("配对无线调试", TONAL, ON_TONAL);
        options.addView(pairBtn,weight());
        pairBtn.setOnClickListener(v -> startPairFlow());
        Button openDev = button("开发者选项", CARD, ACCENT);
        options.addView(openDev,weight());
        logCard.addView(options,gap(8));

        openDev.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
                } catch (Exception e) {
                    toast("打不开开发者选项，请手动到系统设置里找");
                }
            }
        });

        // ---- 邮箱登录 ----
        LinearLayout login = panels[1];
        inEmail = field("邮箱");
        inEmail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        login.addView(inEmail, gap(0));
        inPwd = field("密码");
        inPwd.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams plp = gap(0);
        plp.topMargin = dp(10);
        login.addView(inPwd, plp);

        loginBtn = primary("登录并同步");
        LinearLayout.LayoutParams blp = gap(0);
        blp.topMargin = dp(18);
        login.addView(loginBtn, blp);
        loginBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { loginAndSync(); }
        });

        // ---- 已有凭证 ----
        LinearLayout cred = panels[2];
        inId = field("玩家 ID");
        cred.addView(inId, gap(0));
        inCred = field("凭证");
        inCred.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        LinearLayout.LayoutParams clp = gap(0);
        clp.topMargin = dp(10);
        cred.addView(inCred, clp);

        credBtn = primary("用凭证同步");
        LinearLayout.LayoutParams cbp = gap(0);
        cbp.topMargin = dp(18);
        cred.addView(credBtn, cbp);
        credBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String id = inId.getText().toString().trim();
                String c = inCred.getText().toString().trim();
                if (id.isEmpty() || c.isEmpty()) {
                    toast("先填玩家 ID 和凭证");
                    return;
                }
                syncWith(id, c);
            }
        });

        // 分发版隐私：启动时清除历史遗留的邮箱/凭证，且不再回填到任何输入框。
        // 安装后所有账号字段一律为空，使用者需自行填写自己的账号信息。
        db.clearSensitiveMeta();

        selectTab(state == null ? 0 : state.getInt("mode",0));
        LinearLayout files = card(actions, "数据导出", R.drawable.ic_archive);
        ((LinearLayout.LayoutParams)files.getLayoutParams()).topMargin = dp(16);
        exportBtn = button("导出存档快照 JSON",FIELD,TEXT);
        gachaExportBtn = button("导出抽卡记录",FIELD,TEXT);
        exportBtn.setOnClickListener(v -> startExport());
        gachaExportBtn.setOnClickListener(v -> startGachaExport());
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
            cp.setOnClickListener(v -> copyJsonToClipboard(gachaOnly));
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
        String[] groups = {"角色","羁绊","乐队道具","物品","任务","乐曲"};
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
        restoreThemeDraft();
        if (noticeAccepted()) {
            handlePairIntent(getIntent());
        } else {
            showNoticeDialog();
        }
    }

    private boolean noticeAccepted() {
        return getSharedPreferences(NOTICE, MODE_PRIVATE).getBoolean(NOTICE_ACCEPTED, false);
    }

    /** 首次启动（或未同意过本版公告）时弹出使用告示，勾选同意后方可使用，之后不再显示。 */
    private void showNoticeDialog() {
        final String[] paragraphs = {
            "MyNotes为个人用于导出 Bang Dream! Our Notes 用户数据文件进行二次分析的项目",
            "本项目是一个本地运行的只读导出工具，目的是让使用者将自己账号下已经存在于设备本地的游戏数据，导出为结构化文件（JSON 等格式），以便进行个人层面的统计、归档或二次分析。",
            "项目不提供任何以下功能：修改游戏数据、生成虚假记录、绕过游戏正常流程、干扰其他玩家、向任何远端服务器上传或共享使用者的账号数据。",
            "本工具只用于读取使用者本人设备上、属于使用者本人账号的已存数据，输出到使用者自己指定的本地路径。",
            "本项目与任何运营方，官方无关联，未获其授权或认可。",
            "使用者需要了解本项目不能保证运营方不会对任何读取游戏本地文件的行为采取进一步解释或措施。使用本工具的风险由使用者自行判断和承担。",
            "使用者需遵循仅用于个人学习、技术研究或对自己账号数据的归档分析，不得用于商业目的。不得将本工具用于任何影响游戏公平性的场景。使用者应自行确认其使用行为符合所在地法律法规以及游戏的服务条款。",
            "本项目的作者与贡献者不对因使用本工具而产生的任何直接或间接后果承担责任，包括但不限于账号处罚、数据丢失、设备损坏或法律争议。本项目按“现状”提供，不作任何明示或默示的担保。该项目将由AI开发程序与运营。"
        };
        StringBuilder body = new StringBuilder();
        for (int i = 0; i < paragraphs.length; i++) {
            if (i > 0) body.append("\n\n");
            body.append(paragraphs[i]);
        }
        String version = "1.0.1";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (android.content.pm.PackageManager.NameNotFoundException ignored) { }

        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);

        LinearLayout card = stack();
        card.setBackground(round(CARD, 26, EDGE));
        card.setPadding(dp(20), dp(18), dp(20), dp(18));

        LinearLayout header = row();
        header.addView(icon(R.drawable.mynotes_logo, 0), new LinearLayout.LayoutParams(dp(40), dp(40)));
        LinearLayout titles = stack();
        titles.setPadding(dp(10), 0, 0, 0);
        titles.addView(heading("使用公告", 19));
        titles.addView(text(getString(R.string.app_name) + " · " + version + " · 使用前请阅读", 12, MUTED));
        header.addView(titles, weight());
        card.addView(header);

        ScrollView sv = new ScrollView(this);
        sv.setBackground(round(FIELD, 16, 0));
        sv.setFillViewport(true);
        TextView msg = text(body.toString(), 14, TEXT);
        msg.setTextIsSelectable(false);
        msg.setLineSpacing(dp(4), 1f);
        msg.setPadding(dp(14), dp(12), dp(14), dp(12));
        sv.addView(msg, new ScrollView.LayoutParams(-1, -2));
        int screenH = getResources().getDisplayMetrics().heightPixels;
        int bodyH = Math.min(dp(330), Math.max(dp(72), screenH - dp(290)));
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(-1, bodyH);
        svLp.topMargin = dp(12);
        card.addView(sv, svLp);

        CheckBox agree = new CheckBox(this);
        agree.setText("我已阅读、理解并同意上述全部内容。如果你不接受上述任何一条，请勿使用。");
        agree.setTextSize(14);
        agree.setTextColor(TEXT);
        agree.setLineSpacing(dp(3), 1f);
        agree.setPadding(dp(12), dp(11), dp(12), dp(11));
        agree.setBackground(ripple(TONAL, 16));
        agree.setButtonTintList(android.content.res.ColorStateList.valueOf(ACCENT));
        LinearLayout.LayoutParams agLp = new LinearLayout.LayoutParams(-1, -2);
        agLp.topMargin = dp(12);
        card.addView(agree, agLp);

        LinearLayout buttons = row();
        Button cancel = button("退出", FIELD, MUTED);
        cancel.setBackground(ripple(FIELD, 26));
        cancel.setOnClickListener(v -> {
            dialog.dismiss();
            finish();
        });
        final Button ok = primary("同意并继续");
        ok.setEnabled(false);
        ok.setAlpha(.38f);
        ok.setOnClickListener(v -> {
            if (!agree.isChecked()) return;
            getSharedPreferences(NOTICE, MODE_PRIVATE).edit().putBoolean(NOTICE_ACCEPTED, true).apply();
            dialog.dismiss();
            handlePairIntent(getIntent());
        });
        LinearLayout.LayoutParams cLp = weight();
        cLp.height = dp(48);
        buttons.addView(cancel, cLp);
        LinearLayout.LayoutParams oLp = weight();
        oLp.height = dp(48);
        oLp.setMarginStart(dp(10));
        buttons.addView(ok, oLp);
        LinearLayout.LayoutParams btLp = new LinearLayout.LayoutParams(-1, -2);
        btLp.topMargin = dp(14);
        card.addView(buttons, btLp);

        agree.setOnCheckedChangeListener(new CompoundButton.OnCheckedChangeListener() {
            @Override public void onCheckedChanged(CompoundButton buttonView, boolean isChecked) {
                ok.setEnabled(isChecked);
                ok.setAlpha(isChecked ? 1f : .38f);
            }
        });

        dialog.setContentView(card);
        android.view.Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = .55f;
            w.setAttributes(lp);
        }
        dialog.show();
        if (w != null) {
            int width = Math.min(getResources().getDisplayMetrics().widthPixels - dp(40), dp(440));
            w.setLayout(width, android.view.WindowManager.LayoutParams.WRAP_CONTENT);
        }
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

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handlePairIntent(intent);
    }

    /** 仅在用户点按配对成功通知后继续同步。 */
    private void handlePairIntent(Intent it) {
        if (it == null || !it.getBooleanExtra(PairNotifier.EXTRA_PAIR_DONE, false)) return;
        it.removeExtra(PairNotifier.EXTRA_PAIR_DONE);
        PairNotifier.cancel(this);
        ui.postDelayed(new Runnable() {
            @Override public void run() {
                readLogAndSync();
            }
        }, 500);
    }

    private static final int REQ_PAIR_NOTIFICATIONS = 0x50A2;

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != REQ_PAIR_NOTIFICATIONS) return;
        if (results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
            startPairFlow();
        } else {
            showNotificationSettings();
        }
    }

    private void showNotificationSettings() {
        new AlertDialog.Builder(this).setTitle("需要开启配对通知")
                .setMessage("请允许 MyNotes 发送通知，并开启「无线调试配对」类别，然后返回 MyNotes 重新点配对。")
                .setNegativeButton("取消", null)
                .setPositiveButton("通知设置", (dialog, which) -> {
                    Intent it = new Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS);
                    it.putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, getPackageName());
                    try {
                        startActivity(it);
                    } catch (android.content.ActivityNotFoundException e) {
                        toast("请在系统设置中打开 MyNotes 的通知权限");
                    }
                }).show();
    }

    private void refresh() {
        // 显示用游戏档案 ID（来自档案数据），不读取任何登录凭证。
        String account = db.getMeta("account");
        String player = account == null ? null : account.split(" ")[0];
        String last = db.getMeta("last_sync");
        File save = cacheFile(), history = gachaCacheFile();
        boolean ready = save != null && save.length() > 0;
        exportBtn.setEnabled(ready);
        exportBtn.setAlpha(ready ? 1f : .54f);
        copyJsonBtn.setEnabled(ready);
        copyJsonBtn.setAlpha(ready ? 1f : .54f);
        boolean hasHistory = ready && history != null && history.length()>0;
        gachaExportBtn.setEnabled(hasHistory);
        gachaExportBtn.setAlpha(hasHistory ? 1f : .54f);
        copyGachaBtn.setEnabled(hasHistory);
        copyGachaBtn.setAlpha(hasHistory ? 1f : .54f);
        detail.setText("");
        if (player == null) {
            status.setText("尚未同步");
            syncTime.setText("同步后可查看档案并导出");
            summary = "暂无本地档案";
            for(TextView stat:stats) stat.setText("—");
            for(TextView count:counts) count.setText("—");
            return;
        }
        String nick = db.playerName();
        String shortId = player.length() > 14 ? player.substring(0,6)+"…"+player.substring(player.length()-4) : player;
        status.setText(nick.isEmpty() ? "玩家档案" : nick);
        syncTime.setText("ID "+shortId+"\n" +
                (last == null ? "" : "上次同步  "+new SimpleDateFormat("MM/dd HH:mm", Locale.CHINA)
                .format(new Date(Long.parseLong(last)))));
        String[] tables={"member_card","support_card","live_score"};
        for(int i=0;i<tables.length;i++) stats[i].setText(String.valueOf(db.count(tables[i])));
        for(int i=0;i<counts.length;i++) counts[i].setText(String.valueOf(db.count(countTables[i])));
        summary = "ID  "+player+"\n\n"+db.describe();
    }

    // ---------- 邮箱登录 ----------

    private void loginAndSync() {
        final String email = inEmail.getText().toString().trim();
        final String pwd = inPwd.getText().toString();
        if (email.isEmpty() || pwd.isEmpty()) {
            toast("先填邮箱和密码");
            return;
        }
        busy(loginBtn, true, "登录中…");
        busy(credBtn, true, null);
        status.setText("正在登录…");
        detail.setText("");

        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    GsLogin.SdkSession s = GsLogin.sdkLogin(MainActivity.this, email, pwd);
                    final String s2 = "已登录 SDK（uid " + s.uid + "），正在换玩家凭证…";
                    ui.post(new Runnable() {
                        @Override public void run() { status.setText(s2); }
                    });
                    GsLogin.PlayerSession p = GsLogin.playerLogin(MainActivity.this, s);
                    // 分发版隐私：账号邮箱/凭证不写入本地存储。
                    final String cred = p.credential, pid = p.playerId;
                    ui.post(new Runnable() {
                        @Override public void run() {
                            inId.setText(pid);
                            inCred.setText(cred);
                            inPwd.setText("");
                        }
                    });
                    doSync(pid, cred, p.newUser ? "登录成功（新号）" : "登录成功");
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            idle();
                            status.setText("登录失败");
                            detail.setText(explain(t));
                            toast("登录失败");
                        }
                    });
                }
            }
        }).start();
    }

    // ---------- 凭证同步 ----------

    private void syncWith(final String id, final String cred) {
        busy(credBtn, true, "同步中…");
        busy(loginBtn, true, null);
        status.setText("正在联网拉取…");
        detail.setText("");
        new Thread(new Runnable() {
            @Override public void run() {
                try {
                    doSync(id, cred, null);
                } catch (final Throwable t) {
                    ui.post(new Runnable() {
                        @Override public void run() {
                            idle();
                            status.setText("同步失败");
                            detail.setText(explain(t));
                            toast("同步失败");
                        }
                    });
                }
            }
        }).start();
    }

    /** 拉取 + 入库 + 刷新界面；异常抛给调用方 */
    private void doSync(String id, String cred, String prefix) throws Exception {
        Api.Result r = Api.fetch(id, cred, db.getMeta("host"));
        cachePlayerData(r.playerData);
        if (r.gacha != null) cacheGacha(r.gacha);
        Box box = Box.parse(r.playerData);
        Map<String, Integer> counts = db.saveSnapshot(box);
        int added = r.gacha != null ? db.saveGacha(Gacha.parse(r.gacha)) : 0;
        db.setMeta("host", r.host);
        // 分发版隐私：玩家 ID / 凭证不写入本地存储。
        db.setMeta("master_version", r.version.master);
        db.setMeta("resource_version", r.version.resource);
        db.setMeta("last_sync", String.valueOf(System.currentTimeMillis()));
        db.setMeta("account", String.valueOf(box.profile.profileId));

        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, Integer> e : counts.entrySet()) {
            sb.append(e.getKey()).append(' ').append(e.getValue()).append("  ");
        }
        final String line = (prefix == null ? "" : prefix + "，") + "已入库：" + sb
                + (added > 0 ? "抽卡新增 " + added : "抽卡无新增");
        final String tail = r.gachaError == null ? "" : "抽卡记录未更新：" + r.gachaError;
        ui.post(new Runnable() {
            @Override public void run() {
                idle();
                detail.setText(tail);
                toast(line);
            }
        });
    }

    /** 把常见失败翻译成人话 */
    private static String explain(Throwable t) {
        switch (ConnectionNotice.classify(t, true)) {
            case HANDSHAKE_CLOSED:
            case HANDSHAKE_TIMEOUT:
            case HANDSHAKE_FAILED:
            case TLS_ERROR:
                return "加密连接未完成。无法据此判断设备授权状态。";
            default:
                break;
        }
        String m = String.valueOf(t.getMessage());
        String s = t.getClass().getSimpleName() + "：" + m + "\n\n";
        if (m.contains("账号不存在") || m.contains("500003")) {
            s += "这个邮箱不是该游戏的 SDK 账号：确认是游戏内「绑定」的那个邮箱，不是 B 站账号。";
        } else if (m.contains("密码") || m.contains("100002")) {
            s += "密码不对，或该账号是短信/第三方登录没设过密码。";
        } else if (m.contains("凭证已失效") || m.contains("TOKEN_ILLEGAL") || m.contains("UNAUTHENTICATED")
                || m.contains("grpc-status=16")) {
            s += "凭证会随每次进入游戏轮换：点「读取并同步」从游戏日志取最新一次，或重新登录一次。";
        } else if (m.contains("grpc-status=13") || m.contains("grpc-status=2")) {
            s += "服务端拒了这次请求，多半是凭证被轮换或客户端版本过期。";
        } else if (m.contains("Unable to resolve host") || m.contains("ConnectException")
                || m.contains("timeout") || m.contains("timed out")) {
            s += "网络不通：确认手机能上网，必要时换个网络再试。";
        } else {
            s += "请稍后重试。";
        }
        return s;
    }

    // ---------- 导出 haneoka JSON ----------

    private static final int REQ_EXPORT = 0x4a11;
    private static final int REQ_EXPORT_GACHA = 0x4a12;
    private String exportName = "export.json";

    private File cacheFile() {
        File dir = getExternalFilesDir(null);
        return dir == null ? null : new File(dir, "last-playerdata.bin");
    }

    private File gachaCacheFile() {
        File dir = getExternalFilesDir(null);
        return dir == null ? null : new File(dir, "last-gacha.bin");
    }

    private void cachePlayerData(byte[] data) {
        writeCache(cacheFile(), data);
    }

    private void cacheGacha(byte[] data) {
        writeCache(gachaCacheFile(), data);
    }

    private void writeCache(File f, byte[] data) {
        if (f == null || data == null) return;
        try {
            java.io.FileOutputStream out = new java.io.FileOutputStream(f);
            out.write(data);
            out.close();
        } catch (Exception ignored) {
            // 缓存失败不影响同步
        }
    }

    private static byte[] readAll(File f) throws Exception {
        byte[] raw = new byte[(int) f.length()];
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        int off = 0;
        while (off < raw.length) {
            int n = in.read(raw, off, raw.length - off);
            if (n <= 0) break;
            off += n;
        }
        in.close();
        return raw;
    }

    private void startExport() {
        File f = cacheFile();
        if (f == null || !f.exists() || f.length() == 0) {
            toast("先同步一次，导出用的是最近一次拉到的原始数据");
            return;
        }
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
        String name = "MYrecord-" + stamp + ".json";
        exportName = name;
        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("application/json");
        it.putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(it, REQ_EXPORT);
        } catch (Exception e) {
            toast("系统没有文件选择器，无法导出");
        }
    }

    private void startGachaExport() {
        File gf = gachaCacheFile();
        if (gf == null || !gf.exists() || gf.length() == 0) {
            toast("还没有抽卡数据：先同步一次");
            return;
        }
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(new Date());
        String name = "MYgacha-" + stamp + ".json";
        exportName = name;
        Intent it = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        it.addCategory(Intent.CATEGORY_OPENABLE);
        it.setType("application/json");
        it.putExtra(Intent.EXTRA_TITLE, name);
        try {
            startActivityForResult(it, REQ_EXPORT_GACHA);
        } catch (Exception e) {
            toast("系统没有文件选择器，无法导出");
        }
    }

    /** 把对应的 JSON 直接复制到系统剪贴板，无需经过文件选择器 */
    private void copyJsonToClipboard(final boolean gachaOnly) {
        File f = cacheFile();
        File gf = gachaCacheFile();
        if (gachaOnly) {
            if (gf == null || !gf.exists() || gf.length() == 0) {
                toast("还没有抽卡数据：先同步一次");
                return;
            }
        } else {
            if (f == null || !f.exists() || f.length() == 0) {
                toast("先同步一次，复制用的是最近一次拉到的原始数据");
                return;
            }
        }
        status.setText("正在生成 JSON…");
        new Thread(new Runnable() {
            @Override public void run() {
                String result;
                try {
                    byte[] raw = readAll(f);
                    byte[] gachaRaw = gf != null && gf.exists() && gf.length() > 0 ? readAll(gf) : null;
                    String json = gachaOnly
                            ? SaveExport.buildGacha(raw, gachaRaw, "intl")
                            : SaveExport.build(raw, "intl");
                    android.content.ClipboardManager cm =
                            (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText(
                            gachaOnly ? "MYgacha" : "MYrecord", json));
                    result = "已复制 " + (json.getBytes("UTF-8").length / 1024) + " KB 到剪贴板（"
                            + SaveExport.summary(json) + "）";
                } catch (Throwable e) {
                    result = "复制失败：" + e.getClass().getSimpleName() + " " + e.getMessage();
                }
                final String msg = result;
                ui.post(new Runnable() {
                    @Override public void run() { toast(msg); }
                });
            }
        }).start();
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if ((req != REQ_EXPORT && req != REQ_EXPORT_GACHA)
                || res != RESULT_OK || data == null || data.getData() == null) return;
        final android.net.Uri uri = data.getData();
        final boolean gachaOnly = req == REQ_EXPORT_GACHA;
        status.setText("正在生成 JSON…");
        new Thread(new Runnable() {
            @Override public void run() {
                String msg;
                try {
                    File f = cacheFile();
                    byte[] raw = readAll(f);
                    File gf = gachaCacheFile();
                    byte[] gachaRaw = gf != null && gf.exists() && gf.length() > 0 ? readAll(gf) : null;
                    String json = gachaOnly
                            ? SaveExport.buildGacha(raw, gachaRaw, "intl")
                            : SaveExport.build(raw, "intl");
                    // 先落一份在应用目录，方便用文件管理器/数据线取；再写用户选的位置
                    try {
                        File dir = new File(getExternalFilesDir(null), "export");
                        if (dir.exists() || dir.mkdirs()) {
                            java.io.FileOutputStream fout =
                                    new java.io.FileOutputStream(new File(dir, exportName));
                            fout.write(json.getBytes("UTF-8"));
                            fout.close();
                        }
                    } catch (Exception ignored) {
                        // 应用目录不可写不影响用户选择的位置
                    }
                    java.io.OutputStream out = getContentResolver().openOutputStream(uri, "wt");
                    out.write(json.getBytes("UTF-8"));
                    out.flush();
                    out.close();
                    msg = "已导出 " + (json.getBytes("UTF-8").length / 1024) + " KB（"
                            + SaveExport.summary(json) + "）";
                } catch (Throwable e) {
                    msg = "导出失败：" + e.getClass().getSimpleName() + " " + e.getMessage();
                }
                final String text = msg;
                ui.post(new Runnable() {
                    @Override public void run() {
                        refresh();
                        toast(text);
                        if (text.startsWith("导出失败")) detail.setText(text);
                    }
                });
            }
        }).start();
    }

    // ---------- 读日志拿凭证 ----------

    private void readLogAndSync() {
        final File dir = getExternalFilesDir(null);
        if (dir == null) return;
        busy(logBtn, true, "读取日志中…");
        status.setText("正在查找无线调试端口…");
        detail.setText("");
        AdbDiscovery.discover(this, 2800, new AdbDiscovery.Callback() {
            @Override public void onDone(final AdbDiscovery.Result disco) {
                startReadLogs(dir, disco);
            }
        });
    }

    /** 在后台线程尝试 TLS（无线调试连接端口）→ 明文（旧版 5555），失败时按异常类型展示提示 */
    private void startReadLogs(final File dir, final AdbDiscovery.Result disco) {
        new Thread(new Runnable() {
            @Override public void run() {
                final AdbKey key;
                try {
                    key = new AdbKey(dir);
                } catch (final Throwable t) {
                    fail("读取日志失败", t);
                    return;
                }
                AdbTunnel.Headers h = null;
                Throwable tlsErr = null;
                if (disco != null && disco.connect != null) {
                    String[] hosts = {disco.connect.host, "127.0.0.1"};
                    for (String host : hosts) {
                        AdbTunnel t = new AdbTunnel(key);
                        try {
                            t.connectTls(host, disco.connect.port, 8000);
                            h = AdbTunnel.readHeaders(t);
                            break;
                        } catch (Throwable te) {
                            tlsErr = te;
                        } finally {
                            t.close();
                        }
                        if (h != null) break;
                    }
                }
                if (h == null && (disco == null || disco.connect == null)) {
                    // 没有连接端口：走旧版明文 5555
                    try {
                        h = AdbTunnel.readLatestHeaders(dir);
                    } catch (Throwable ignored) {
                    }
                }
                if (h == null) {
                    final ConnectionNotice notice = ConnectionNotice.classify(
                            tlsErr, disco != null && disco.connect != null);
                    ui.post(() -> {
                        idle();
                        status.setText(notice.title);
                        detail.setText(notice.detail + "本次未更新档案。");
                        toast(notice.title);
                    });
                    return;
                }
                final String pid = h.playerId, cred = h.credential, log = h.logName;
                ui.post(new Runnable() {
                    @Override public void run() { inId.setText(pid); inCred.setText(cred); }
                });
                try {
                    doSync(pid, cred, "已读到日志 " + log);
                } catch (final Throwable t) {
                    fail("同步失败", t);
                }
            }
        }).start();
    }

    private void fail(final String title, final Throwable t) {
        ui.post(new Runnable() {
            @Override public void run() {
                idle();
                status.setText(title);
                detail.setText(explain(t));
                toast(title);
            }
        });
    }

    private void startPairFlow() {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            toast("无线调试配对需要 Android 11 或更高版本");
            return;
        }
        if (PairReplyReceiver.busy()) {
            toast("配对进行中，请查看 MyNotes 通知");
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)
                != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS}, REQ_PAIR_NOTIFICATIONS);
            return;
        }
        if (!PairNotifier.enabled(this) || !PairNotifier.show(this)) {
            showNotificationSettings();
            return;
        }
        boolean opened = openWirelessDebugSettings();
        String tip = (opened ? "" : "请打开「开发者选项 → 无线调试」。")
                + "选择「使用配对码配对设备」，保持窗口打开。展开 MyNotes 通知，点「输入配对码」，"
                + "填入 6 位数字并发送。配对成功后点通知返回。";
        detail.setText(tip);
    }

    /** 打开系统无线调试设置页；成功返回 true */
    private boolean openWirelessDebugSettings() {
        String[] actions = {
                "android.settings.WIRELESS_DEBUGGING_SETTINGS",
                "android.settings.APPLICATION_DEVELOPMENT_SETTINGS"
        };
        for (String a : actions) {
            try {
                Intent it = new Intent(a);
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(it);
                return true;
            } catch (Throwable ignored) {
            }
        }
        try {
            startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS));
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void busy(Button b, boolean on, String label) {
        // 同步回调仍由当前页面接收，完成后再允许重建页面。
        themeButton.setEnabled(!on);
        themeButton.setAlpha(on ? .54f : 1f);
        b.setEnabled(!on);
        if (label != null) b.setText(label);
    }

    private void idle() {
        themeButton.setEnabled(true);
        themeButton.setAlpha(1f);
        loginBtn.setEnabled(true);
        loginBtn.setText("登录并同步");
        credBtn.setEnabled(true);
        credBtn.setText("用凭证同步");
        logBtn.setEnabled(true);
        logBtn.setText("读取并同步");
        refresh();
    }

    // 切换外观时通过内存保留当前表单，不写入偏好设置或系统保存的 Bundle。
    @Override public Object onRetainNonConfigurationInstance() {
        if (!changingTheme) return null;
        return new String[] { inEmail.getText().toString(), inPwd.getText().toString(),
                inId.getText().toString(), inCred.getText().toString(), detail.getText().toString() };
    }

    private void restoreThemeDraft() {
        Object saved = getLastNonConfigurationInstance();
        if (!(saved instanceof String[])) return;
        String[] draft = (String[]) saved;
        EditText[] fields = {inEmail, inPwd, inId, inCred};
        for (int i = 0; i < fields.length; i++) fields[i].setText(draft[i]);
        detail.setText(draft[fields.length]);
        java.util.Arrays.fill(draft, null);
    }

    // ---------- 视图工具 ----------

    // Layout adapts without rebuilding the activity or losing input.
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

    private void selectTab(int n) {
        selectedTab = n;
        for(int i=0;i<3;i++) {
            boolean active = i == n;
            panels[i].setVisibility(active ? View.VISIBLE : View.GONE);
            tabs[i].setSelected(active);
            tabs[i].setTextColor(active ? ON_TONAL : MUTED);
            tabs[i].setBackground(ripple(active ? TONAL : FIELD,24));
        }
        if(getCurrentFocus() instanceof EditText) {
            android.view.inputmethod.InputMethodManager ime =
                    getSystemService(android.view.inputmethod.InputMethodManager.class);
            ime.hideSoftInputFromWindow(root.getWindowToken(),0);
            View focus = getCurrentFocus();
            if(focus!=null) focus.clearFocus();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putInt("mode",selectedTab);
        super.onSaveInstanceState(state);
    }

    private void showDetails(){
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("档案详情")
                .setMessage(summary+(detail.length()==0 ? "" : "\n\n"+detail.getText()))
                .setPositiveButton("关闭",null).create();
        dialog.setCanceledOnTouchOutside(false);
        dialog.show();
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

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setHintTextColor(getColor(R.color.hint));
        e.setTextColor(TEXT);
        e.setTextSize(15);
        e.setSingleLine(true);
        e.setMinHeight(dp(52));
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setBackground(round(FIELD,14,EDGE));
        e.setOnFocusChangeListener((v,active) -> v.setBackground(round(FIELD,14,active ? ACCENT : EDGE)));
        e.setPadding(dp(14),dp(10),dp(14),dp(10));
        return e;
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
