package com.local.tvboot;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * TV-friendly dashboard to inspect ADB/accessibility status, one-click enable
 * accessibility via local ADB, open Developer Options, and pick any boot app.
 */
public class MainActivity extends Activity {

    private static final String TAG = "TVBoot";
    private static final int LOCAL_ADB_PORT = 5555;
    private static final int LOCAL_ADB_TIMEOUT_MS = 30000;

    private TextView adbBadgeView;
    private TextView a11yBadgeView;
    private TextView targetSummaryView;
    private Button btnOneClickA11y;
    private Button btnDebugSettings;
    private Button btnLaunchNow;
    private ListView listView;

    private final List<AppEntry> entries = new ArrayList<>();
    private ArrayAdapter<AppEntry> adapter;
    private boolean autoEnableInProgress = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout frameRoot = new FrameLayout(this);
        frameRoot.setBackgroundColor(Color.parseColor("#0B0F17"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.parseColor("#0B0F17"));
        root.setPadding(dp(36), dp(28), dp(36), dp(24));

        // Header row: Logo + Title + Status Badges
        LinearLayout headerRow = new LinearLayout(this);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(0, 0, 0, dp(12));

        ImageView headerLogo = new ImageView(this);
        headerLogo.setImageResource(R.drawable.ic_launcher);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(46), dp(46));
        logoLp.setMarginEnd(dp(14));
        headerRow.addView(headerLogo, logoLp);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        TextView titleView = new TextView(this);
        titleView.setText("开机直达");
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleBox.addView(titleView);

        TextView subtitleView = new TextView(this);
        subtitleView.setText("第三方电视桌面（Launcher）开机直达助手");
        subtitleView.setTextColor(Color.parseColor("#94A3B8"));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        titleBox.addView(subtitleView);

        headerRow.addView(titleBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout badgeRow = new LinearLayout(this);
        badgeRow.setOrientation(LinearLayout.HORIZONTAL);
        badgeRow.setGravity(Gravity.CENTER_VERTICAL);

        adbBadgeView = createBadgeView();
        a11yBadgeView = createBadgeView();
        LinearLayout.LayoutParams badgeLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        badgeLp.setMarginStart(dp(10));
        badgeRow.addView(adbBadgeView);
        badgeRow.addView(a11yBadgeView, badgeLp);
        headerRow.addView(badgeRow);

        root.addView(headerRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Target app banner
        targetSummaryView = new TextView(this);
        targetSummaryView.setTextColor(Color.parseColor("#93C5FD"));
        targetSummaryView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        targetSummaryView.setBackground(createRoundedRect("#131C2E", "#1E293B", 10, 1));
        targetSummaryView.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout.LayoutParams bannerLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        bannerLp.bottomMargin = dp(14);
        root.addView(targetSummaryView, bannerLp);

        // Action buttons row
        LinearLayout actionRow = new LinearLayout(this);
        actionRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams actionRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        actionRowLp.bottomMargin = dp(18);

        btnOneClickA11y = createActionButton("一键开启无障碍");
        btnDebugSettings = createActionButton("开启 / 设置调试模式");
        btnLaunchNow = createActionButton("▶ 立即测试启动");

        btnOneClickA11y.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClickOneClickAccessibility();
            }
        });
        btnDebugSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDeveloperOptions();
            }
        });
        btnLaunchNow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (TextUtils.isEmpty(BootReceiver.getTargetPackage(MainActivity.this))) {
                    Toast.makeText(MainActivity.this,
                            "请先在下方列表选择一个开机直达的桌面或应用", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (!BootReceiver.launchTargetApp(MainActivity.this)) {
                    Toast.makeText(MainActivity.this,
                            "启动失败，请确认目标应用已安装", Toast.LENGTH_SHORT).show();
                }
            }
        });

        LinearLayout.LayoutParams btnLp1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnLp1.setMarginEnd(dp(10));
        LinearLayout.LayoutParams btnLp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnLp2.setMarginEnd(dp(10));
        LinearLayout.LayoutParams btnLp3 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);

        actionRow.addView(btnOneClickA11y, btnLp1);
        actionRow.addView(btnDebugSettings, btnLp2);
        actionRow.addView(btnLaunchNow, btnLp3);
        root.addView(actionRow, actionRowLp);

        // Section label
        TextView sectionLabel = new TextView(this);
        sectionLabel.setText("选择应用（遥控器上下选择，按确认键可设为开机直达 / 启动 / 禁用或启用）");
        sectionLabel.setTextColor(Color.parseColor("#CBD5E1"));
        sectionLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        sectionLabel.setPadding(0, 0, 0, dp(8));
        root.addView(sectionLabel);

        // App list
        listView = new ListView(this);
        listView.setBackgroundColor(Color.TRANSPARENT);
        listView.setDivider(null);
        listView.setDividerHeight(dp(8));
        listView.setSelector(createListFocusOverlay("#2838BDF8", "#38BDF8", 10));
        listView.setDrawSelectorOnTop(true);
        root.addView(listView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        adapter = new ArrayAdapter<AppEntry>(this, 0, entries) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                RowHolder holder;
                if (convertView == null) {
                    LinearLayout row = new LinearLayout(MainActivity.this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(dp(16), dp(12), dp(16), dp(12));

                    ImageView iconView = new ImageView(MainActivity.this);
                    LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(38), dp(38));
                    iconLp.setMarginEnd(dp(14));
                    row.addView(iconView, iconLp);

                    LinearLayout textCol = new LinearLayout(MainActivity.this);
                    textCol.setOrientation(LinearLayout.VERTICAL);
                    TextView labelView = new TextView(MainActivity.this);
                    labelView.setTextColor(Color.WHITE);
                    labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                    labelView.setTypeface(Typeface.DEFAULT_BOLD);
                    textCol.addView(labelView);

                    TextView pkgView = new TextView(MainActivity.this);
                    pkgView.setTextColor(Color.parseColor("#94A3B8"));
                    pkgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    textCol.addView(pkgView);

                    row.addView(textCol, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView tagView = new TextView(MainActivity.this);
                    tagView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                    tagView.setPadding(dp(10), dp(4), dp(10), dp(4));
                    row.addView(tagView);

                    holder = new RowHolder(iconView, labelView, pkgView, tagView);
                    row.setTag(holder);
                    convertView = row;
                } else {
                    holder = (RowHolder) convertView.getTag();
                }

                AppEntry item = getItem(position);
                if (item != null) {
                    boolean isSelected = item.packageName.equals(
                            BootReceiver.getTargetPackage(MainActivity.this));
                    holder.iconView.setImageDrawable(item.icon);
                    holder.labelView.setText(item.label);
                    holder.pkgView.setText(item.packageName);

                    if (!item.enabled) {
                        convertView.setBackground(
                                createRoundedRect("#131B2B", "#1E293B", 10, 1));
                        holder.tagView.setVisibility(View.VISIBLE);
                        holder.tagView.setText("已禁用");
                        holder.tagView.setTextColor(Color.parseColor("#F87171"));
                        holder.tagView.setBackground(
                                createRoundedRect("#451A1D", "#EF4444", 6, 1));
                    } else if (isSelected) {
                        convertView.setBackground(
                                createRoundedRect("#162844", "#3B82F6", 10, 1));
                        holder.tagView.setVisibility(View.VISIBLE);
                        holder.tagView.setText("★ 当前自启");
                        holder.tagView.setTextColor(Color.parseColor("#60A5FA"));
                        holder.tagView.setBackground(
                                createRoundedRect("#1E3A8A", "#3B82F6", 6, 1));
                    } else {
                        convertView.setBackground(
                                createRoundedRect("#131B2B", "#1E293B", 10, 1));
                        holder.tagView.setVisibility(View.GONE);
                    }
                }
                return convertView;
            }
        };

        listView.setAdapter(adapter);
        listView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                showAppActionDialog(entries.get(position));
            }
        });

        root.setAlpha(0f);
        frameRoot.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View splashOverlay = createSplashOverlay();
        frameRoot.addView(splashOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frameRoot);
        runSplashAnimation(root, splashOverlay);
    }

    private View createSplashOverlay() {
        LinearLayout overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(Color.parseColor("#0B0F17"));

        ImageView splashLogo = new ImageView(this);
        splashLogo.setId(android.R.id.icon);
        splashLogo.setImageResource(R.drawable.ic_launcher);
        splashLogo.setAlpha(0f);
        splashLogo.setScaleX(0.82f);
        splashLogo.setScaleY(0.82f);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(108), dp(108));
        logoLp.bottomMargin = dp(18);
        overlay.addView(splashLogo, logoLp);

        TextView splashTitle = new TextView(this);
        splashTitle.setId(android.R.id.title);
        splashTitle.setText("开机直达");
        splashTitle.setTextColor(Color.WHITE);
        splashTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        splashTitle.setTypeface(Typeface.DEFAULT_BOLD);
        splashTitle.setGravity(Gravity.CENTER);
        splashTitle.setAlpha(0f);
        splashTitle.setTranslationY(dp(10));
        overlay.addView(splashTitle);

        TextView splashSub = new TextView(this);
        splashSub.setId(android.R.id.text1);
        splashSub.setText("第三方电视桌面（Launcher）开机直达助手");
        splashSub.setTextColor(Color.parseColor("#94A3B8"));
        splashSub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        splashSub.setGravity(Gravity.CENTER);
        splashSub.setAlpha(0f);
        splashSub.setTranslationY(dp(10));
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subLp.topMargin = dp(6);
        overlay.addView(splashSub, subLp);

        return overlay;
    }

    private void runSplashAnimation(final View contentRoot, final View splashOverlay) {
        final View logo = splashOverlay.findViewById(android.R.id.icon);
        final View title = splashOverlay.findViewById(android.R.id.title);
        final View sub = splashOverlay.findViewById(android.R.id.text1);
        DecelerateInterpolator interp = new DecelerateInterpolator();

        logo.animate()
                .alpha(1f)
                .scaleX(1f)
                .scaleY(1f)
                .setDuration(320)
                .setInterpolator(interp)
                .start();

        title.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(100)
                .setDuration(280)
                .setInterpolator(interp)
                .start();

        sub.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(160)
                .setDuration(280)
                .setInterpolator(interp)
                .start();

        splashOverlay.postDelayed(new Runnable() {
            @Override
            public void run() {
                contentRoot.animate()
                        .alpha(1f)
                        .setDuration(260)
                        .start();
                splashOverlay.animate()
                        .alpha(0f)
                        .setDuration(260)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                splashOverlay.setVisibility(View.GONE);
                                btnOneClickA11y.requestFocus();
                            }
                        })
                        .start();
            }
        }, 720);
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadLaunchableApps();
        refreshStatusUi();
    }

    private void onClickOneClickAccessibility() {
        if (isAccessibilityServiceEnabled()) {
            Toast.makeText(this, "无障碍自启服务已开启，无需重复设置", Toast.LENGTH_SHORT).show();
            return;
        }
        if (autoEnableInProgress) {
            Toast.makeText(this, "正在连接本机 ADB，请留意电视授权弹窗...", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!isAdbEnabled()) {
            Toast.makeText(this,
                    "检测到调试模式未开启，请先点击「开启 / 设置调试模式」打开 ADB 调试",
                    Toast.LENGTH_LONG).show();
            openDeveloperOptions();
            return;
        }
        enableViaLocalAdbAsync();
    }

    private void refreshStatusUi() {
        boolean adbOn = isAdbEnabled();
        boolean a11yOn = isAccessibilityServiceEnabled();

        styleBadge(adbBadgeView,
                adbOn ? "ADB 调试：已开启" : "ADB 调试：未开启", adbOn);
        styleBadge(a11yBadgeView,
                a11yOn ? "无障碍自启：已开启" : "无障碍自启：未开启", a11yOn);

        btnOneClickA11y.setText(a11yOn ? "无障碍服务已开启 ✅" : "一键开启无障碍");
        btnDebugSettings.setText(adbOn ? "调试模式已开启 ✅" : "开启调试模式");

        String targetPkg = BootReceiver.getTargetPackage(this);
        if (TextUtils.isEmpty(targetPkg)) {
            targetSummaryView.setText("当前开机自启目标：未设置（请在下方列表选择第三方桌面或应用）");
        } else {
            String targetLabel = findLabelForPackage(targetPkg);
            targetSummaryView.setText("当前开机自启目标：★ " + targetLabel + "  (" + targetPkg + ")");
        }

        adapter.notifyDataSetChanged();
    }

    private void loadLaunchableApps() {
        entries.clear();
        PackageManager pm = getPackageManager();
        Map<String, AppEntry> found = new LinkedHashMap<>();

        Intent[] queries = new Intent[]{
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
                new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        };

        for (Intent query : queries) {
            List<ResolveInfo> list = pm.queryIntentActivities(
                    query, PackageManager.MATCH_DISABLED_COMPONENTS);
            for (ResolveInfo info : list) {
                if (info.activityInfo == null) continue;
                String pkg = info.activityInfo.packageName;
                if (getPackageName().equals(pkg) || found.containsKey(pkg)) continue;
                String label = info.loadLabel(pm).toString();
                Drawable icon = info.loadIcon(pm);
                boolean appEnabled = info.activityInfo.applicationInfo.enabled;
                found.put(pkg, new AppEntry(label, pkg, icon, appEnabled));
            }
        }

        List<AppEntry> sorted = new ArrayList<>(found.values());
        final Collator collator = Collator.getInstance(Locale.getDefault());
        Collections.sort(sorted, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                return collator.compare(a.label, b.label);
            }
        });
        entries.addAll(sorted);
    }

    private void showAppActionDialog(final AppEntry item) {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(createRoundedRect("#111A2B", "#2A3C5C", 14, 1));
        card.setPadding(dp(24), dp(22), dp(24), dp(20));

        // App icon + name + package header
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(0, 0, 0, dp(16));

        ImageView iconView = new ImageView(this);
        iconView.setImageDrawable(item.icon);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(46), dp(46));
        iconLp.setMarginEnd(dp(14));
        header.addView(iconView, iconLp);

        LinearLayout infoCol = new LinearLayout(this);
        infoCol.setOrientation(LinearLayout.VERTICAL);
        TextView nameView = new TextView(this);
        nameView.setText(item.label);
        nameView.setTextColor(Color.WHITE);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        nameView.setTypeface(Typeface.DEFAULT_BOLD);
        infoCol.addView(nameView);

        TextView pkgView = new TextView(this);
        pkgView.setText(item.packageName);
        pkgView.setTextColor(Color.parseColor("#94A3B8"));
        pkgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        infoCol.addView(pkgView);

        header.addView(infoCol, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(header);

        View divider = new View(this);
        divider.setBackgroundColor(Color.parseColor("#1E293B"));
        LinearLayout.LayoutParams divLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(1));
        divLp.bottomMargin = dp(16);
        card.addView(divider, divLp);

        if (item.enabled) {
            final boolean isCurrentTarget = item.packageName.equals(
                    BootReceiver.getTargetPackage(this));
            Button btnSetTarget = createDialogButton(
                    isCurrentTarget ? "取消开机直达" : "★ 设为开机直达目标");
            btnSetTarget.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    if (isCurrentTarget) {
                        BootReceiver.setTargetPackage(MainActivity.this, "");
                        BootReceiver.syncSystemBootConfigAsync(MainActivity.this, "", item.packageName);
                        Toast.makeText(MainActivity.this,
                                "已取消开机直达：" + item.label, Toast.LENGTH_SHORT).show();
                    } else {
                        String prev = BootReceiver.getTargetPackage(MainActivity.this);
                        BootReceiver.setTargetPackage(MainActivity.this, item.packageName);
                        BootReceiver.syncSystemBootConfigAsync(MainActivity.this, item.packageName, prev);
                        Toast.makeText(MainActivity.this,
                                "已设为开机直达：" + item.label, Toast.LENGTH_SHORT).show();
                    }
                    refreshStatusUi();
                }
            });
            card.addView(btnSetTarget, createDialogBtnParams());

            Button btnLaunch = createDialogButton("▶ 立即启动该应用");
            btnLaunch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    if (!BootReceiver.launchPackage(MainActivity.this, item.packageName)) {
                        Toast.makeText(MainActivity.this,
                                "启动失败，请确认目标应用状态正常", Toast.LENGTH_SHORT).show();
                    }
                }
            });
            card.addView(btnLaunch, createDialogBtnParams());

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Button btnAllowRestricted = createDialogButton("🔓 允许受限设置（无障碍/按键）");
                btnAllowRestricted.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dialog.dismiss();
                        allowRestrictedSettingsViaAdb(item);
                    }
                });
                card.addView(btnAllowRestricted, createDialogBtnParams());
            }

            Button btnDisable = createDialogButton("禁用该应用");
            btnDisable.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    toggleAppEnabledViaAdb(item);
                }
            });
            card.addView(btnDisable, createDialogBtnParams());
        } else {
            Button btnEnable = createDialogButton("启用该应用");
            btnEnable.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    toggleAppEnabledViaAdb(item);
                }
            });
            card.addView(btnEnable, createDialogBtnParams());
        }

        Button btnCancel = createDialogButton("取消");
        btnCancel.setTextColor(Color.parseColor("#94A3B8"));
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        LinearLayout.LayoutParams cancelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        card.addView(btnCancel, cancelLp);

        dialog.setContentView(card);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(dp(400), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private Button createDialogButton(String text) {
        Button btn = createActionButton(text);
        btn.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        btn.setPadding(dp(18), dp(12), dp(18), dp(12));
        return btn;
    }

    private LinearLayout.LayoutParams createDialogBtnParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        return lp;
    }

    private void allowRestrictedSettingsViaAdb(final AppEntry item) {
        if (!isAdbEnabled()) {
            Toast.makeText(this,
                    "检测到调试模式未开启，请先打开 ADB 调试",
                    Toast.LENGTH_LONG).show();
            openDeveloperOptions();
            return;
        }
        Toast.makeText(this, "正在通过本机 ADB 为 " + item.label + " 允许受限设置...",
                Toast.LENGTH_SHORT).show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                LocalAdbClient adb = null;
                try {
                    adb = new LocalAdbClient(MainActivity.this);
                    adb.connect("127.0.0.1", LOCAL_ADB_PORT, LOCAL_ADB_TIMEOUT_MS);
                    adb.runShell("appops set " + item.packageName + " ACCESS_RESTRICTED_SETTINGS allow");
                    String verify = adb.runShell("appops get " + item.packageName + " ACCESS_RESTRICTED_SETTINGS");
                    Log.i(TAG, "ADB appops ACCESS_RESTRICTED_SETTINGS for " + item.packageName + " -> " + verify);
                    if (TextUtils.isEmpty(verify) || !verify.contains("allow")) {
                        throw new IllegalStateException("系统未允许受限设置（" + verify + "）");
                    }

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    item.label + " 已允许受限设置 ✅",
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Exception e) {
                    Log.e(TAG, "Failed to allow restricted settings via ADB", e);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    "允许受限设置失败：" + e.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                } finally {
                    if (adb != null) {
                        adb.close();
                    }
                }
            }
        }).start();
    }

    private void toggleAppEnabledViaAdb(final AppEntry item) {
        if (!isAdbEnabled()) {
            Toast.makeText(this,
                    "检测到调试模式未开启，请先打开 ADB 调试",
                    Toast.LENGTH_LONG).show();
            openDeveloperOptions();
            return;
        }
        final boolean targetEnable = !item.enabled;
        final String actionName = targetEnable ? "启用" : "禁用";
        Toast.makeText(this, "正在通过本机 ADB " + actionName + " " + item.label + "...",
                Toast.LENGTH_SHORT).show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                LocalAdbClient adb = null;
                try {
                    adb = new LocalAdbClient(MainActivity.this);
                    adb.connect("127.0.0.1", LOCAL_ADB_PORT, LOCAL_ADB_TIMEOUT_MS);
                    String cmd = targetEnable
                            ? "pm enable " + item.packageName
                            : "pm disable-user --user 0 " + item.packageName;
                    final String result = adb.runShell(cmd);
                    Log.i(TAG, "ADB " + cmd + " -> " + result);

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!targetEnable && item.packageName.equals(
                                    BootReceiver.getTargetPackage(MainActivity.this))) {
                                BootReceiver.setTargetPackage(MainActivity.this, "");
                                BootReceiver.syncSystemBootConfigAsync(MainActivity.this, "", item.packageName);
                            }
                            loadLaunchableApps();
                            refreshStatusUi();
                            Toast.makeText(MainActivity.this,
                                    item.label + " 已" + actionName,
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Exception e) {
                    Log.e(TAG, "Failed to " + actionName + " app via ADB", e);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            Toast.makeText(MainActivity.this,
                                    actionName + "失败：" + e.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                } finally {
                    if (adb != null) {
                        adb.close();
                    }
                }
            }
        }).start();
    }

    private String findLabelForPackage(String pkg) {
        for (AppEntry entry : entries) {
            if (pkg.equals(entry.packageName)) {
                return entry.label;
            }
        }
        return pkg;
    }

    private void enableViaLocalAdbAsync() {
        autoEnableInProgress = true;
        btnOneClickA11y.setText("正在连接本机 ADB...");
        Toast.makeText(this,
                "正在尝试通过本机 ADB 开启无障碍，若弹出授权框请点击允许",
                Toast.LENGTH_LONG).show();

        final String serviceComponent =
                getPackageName() + "/" + BootAccessibilityService.class.getName();

        new Thread(new Runnable() {
            @Override
            public void run() {
                LocalAdbClient adb = null;
                try {
                    adb = new LocalAdbClient(MainActivity.this);
                    adb.connect("127.0.0.1", LOCAL_ADB_PORT, LOCAL_ADB_TIMEOUT_MS);

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        // Android 13+ restricts accessibility for sideloaded apps unless allowed via appops.
                        adb.runShell("appops set " + getPackageName() + " ACCESS_RESTRICTED_SETTINGS allow");
                    }
                    // Allow 3rd-party boot/accessibility processes on Hisense Android 14 firmware.
                    adb.runShell("setprop persist.vt.hi_intercept_proc 0");

                    String current = adb.runShell("settings get secure enabled_accessibility_services");
                    String updated;
                    if (TextUtils.isEmpty(current) || "null".equals(current)) {
                        updated = serviceComponent;
                    } else if (current.contains(serviceComponent)) {
                        updated = current;
                    } else {
                        updated = current + ":" + serviceComponent;
                    }

                    BootAccessibilityService.suppressNextAutoLaunch = true;
                    adb.runShell("settings put secure enabled_accessibility_services '" + updated + "'");
                    adb.runShell("settings put secure accessibility_enabled 1");

                    String verify = adb.runShell("settings get secure enabled_accessibility_services");
                    if (TextUtils.isEmpty(verify) || !verify.contains(serviceComponent)) {
                        throw new IllegalStateException("系统未允许开启无障碍服务（当前值：" + verify + "）");
                    }
                    Log.i(TAG, "Enabled accessibility service via local ADB");

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            autoEnableInProgress = false;
                            refreshStatusUi();
                            Toast.makeText(MainActivity.this,
                                    "无障碍自启服务已开启 ✅", Toast.LENGTH_SHORT).show();
                        }
                    });
                } catch (final Exception e) {
                    Log.e(TAG, "Local ADB auto-enable failed", e);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            autoEnableInProgress = false;
                            refreshStatusUi();
                            Toast.makeText(MainActivity.this,
                                    "本机 ADB 开启失败：" + e.getMessage(),
                                    Toast.LENGTH_LONG).show();
                        }
                    });
                } finally {
                    if (adb != null) {
                        adb.close();
                    }
                }
            }
        }).start();
    }

    private boolean openDeveloperOptions() {
        try {
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS);
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            Log.i(TAG, "Opened developer options");
            return true;
        } catch (Exception e) {
            Log.w(TAG, "Failed to open developer options: " + e.getMessage());
            Toast.makeText(this, "当前固件未开放开发者选项跳转", Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    private boolean isAdbEnabled() {
        return Settings.Global.getInt(getContentResolver(), Settings.Global.ADB_ENABLED, 0) == 1;
    }

    private boolean isAccessibilityServiceEnabled() {
        String enabledServices = Settings.Secure.getString(
                getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        );
        if (TextUtils.isEmpty(enabledServices)) {
            return false;
        }
        String targetComponent = getPackageName() + "/" + BootAccessibilityService.class.getName();
        return enabledServices.contains(targetComponent)
                || enabledServices.contains(getPackageName() + "/.BootAccessibilityService");
    }

    private TextView createBadgeView() {
        TextView tv = new TextView(this);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setPadding(dp(12), dp(6), dp(12), dp(6));
        return tv;
    }

    private void styleBadge(TextView badge, String text, boolean ok) {
        badge.setText(text);
        if (ok) {
            badge.setTextColor(Color.parseColor("#4ADE80"));
            badge.setBackground(createRoundedRect("#113322", "#22C55E", 20, 1));
        } else {
            badge.setTextColor(Color.parseColor("#F87171"));
            badge.setBackground(createRoundedRect("#3B1518", "#EF4444", 20, 1));
        }
    }

    private Button createActionButton(String text) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setAllCaps(false);
        btn.setTextColor(Color.WHITE);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setFocusable(true);
        btn.setPadding(dp(14), dp(12), dp(14), dp(12));
        btn.setBackground(createFocusCardDrawable("#182235", "#24344D", "#38BDF8", 10));
        return btn;
    }

    private GradientDrawable createRoundedRect(String fillHex, String strokeHex, int radiusDp, int strokeDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(Color.parseColor(fillHex));
        gd.setCornerRadius(dp(radiusDp));
        gd.setStroke(dp(strokeDp), Color.parseColor(strokeHex));
        return gd;
    }

    private StateListDrawable createListFocusOverlay(
            String focusedFill, String focusStroke, int radiusDp) {
        StateListDrawable sld = new StateListDrawable();
        GradientDrawable focused = createRoundedRect(focusedFill, focusStroke, radiusDp, 3);
        GradientDrawable empty = new GradientDrawable();
        empty.setColor(Color.TRANSPARENT);
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[]{android.R.attr.state_selected}, focused);
        sld.addState(new int[]{android.R.attr.state_pressed}, focused);
        sld.addState(new int[]{}, empty);
        return sld;
    }

    private StateListDrawable createFocusCardDrawable(
            String normalFill, String focusedFill, String focusStroke, int radiusDp) {
        StateListDrawable sld = new StateListDrawable();
        GradientDrawable focused = createRoundedRect(focusedFill, focusStroke, radiusDp, 2);
        GradientDrawable normal = createRoundedRect(normalFill, "#26334D", radiusDp, 1);
        sld.addState(new int[]{android.R.attr.state_focused}, focused);
        sld.addState(new int[]{android.R.attr.state_selected}, focused);
        sld.addState(new int[]{android.R.attr.state_pressed}, focused);
        sld.addState(new int[]{}, normal);
        return sld;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static class RowHolder {
        final ImageView iconView;
        final TextView labelView;
        final TextView pkgView;
        final TextView tagView;

        RowHolder(ImageView iconView, TextView labelView, TextView pkgView, TextView tagView) {
            this.iconView = iconView;
            this.labelView = labelView;
            this.pkgView = pkgView;
            this.tagView = tagView;
        }
    }

    private static class AppEntry {
        final String label;
        final String packageName;
        final Drawable icon;
        final boolean enabled;

        AppEntry(String label, String packageName, Drawable icon, boolean enabled) {
            this.label = label;
            this.packageName = packageName;
            this.icon = icon;
            this.enabled = enabled;
        }
    }
}
