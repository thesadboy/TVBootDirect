package com.local.tvboot;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.net.Uri;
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
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * TV-friendly dashboard to inspect ADB/accessibility status, one-click enable
 * accessibility via local ADB, open Developer Options, and pick any boot app.
 */
public class MainActivity extends Activity {

    private static final String TAG = "TVBoot";
    private static final int LOCAL_ADB_PORT = 5555;
    private static final int LOCAL_ADB_TIMEOUT_MS = 30000;

    private ImageView targetIconView;
    private TextView targetNameView;
    private TextView targetPkgView;
    private View targetCardView;
    private View a11yDotView;
    private TextView a11yStatusText;
    private View adbDotView;
    private TextView adbStatusText;
    private TextView transitionValueText;
    private TextView appCountView;
    private View rowOneClickA11y;
    private GridView appGridView;

    private final List<AppEntry> entries = new ArrayList<>();
    private ArrayAdapter<AppEntry> adapter;
    private boolean autoEnableInProgress = false;
    private String cachedTargetPkg = "";
    private int appsLoadSeq = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        BootReceiver.markCurrentBootHandled(this);

        FrameLayout frameRoot = new FrameLayout(this);
        frameRoot.setBackgroundColor(Color.parseColor("#090D16"));

        // Dual-pane TV layout: Left Control Rail + Right 2-Column App Grid
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setBackgroundColor(Color.parseColor("#090D16"));
        root.setPadding(dp(28), dp(24), dp(28), dp(24));

        // ================= LEFT CONTROL RAIL =================
        LinearLayout leftRail = new LinearLayout(this);
        leftRail.setOrientation(LinearLayout.VERTICAL);
        leftRail.setBackground(createRoundedRect("#0F1624", "#1D2A40", 16, 1));
        leftRail.setPadding(dp(20), dp(20), dp(20), dp(18));
        LinearLayout.LayoutParams railLp = new LinearLayout.LayoutParams(
                dp(304), ViewGroup.LayoutParams.MATCH_PARENT);
        railLp.setMarginEnd(dp(22));

        // 1. Brand header
        LinearLayout brandRow = new LinearLayout(this);
        brandRow.setOrientation(LinearLayout.HORIZONTAL);
        brandRow.setGravity(Gravity.CENTER_VERTICAL);

        ImageView headerLogo = new ImageView(this);
        headerLogo.setImageResource(R.drawable.ic_launcher);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(40), dp(40));
        logoLp.setMarginEnd(dp(12));
        brandRow.addView(headerLogo, logoLp);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);

        LinearLayout titleLine = new LinearLayout(this);
        titleLine.setOrientation(LinearLayout.HORIZONTAL);
        titleLine.setGravity(Gravity.CENTER_VERTICAL);

        TextView titleView = new TextView(this);
        titleView.setText("开机直达");
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleLine.addView(titleView);

        TextView versionBadge = new TextView(this);
        versionBadge.setText("v" + AppUpdater.getCurrentVersionName());
        versionBadge.setTextColor(Color.parseColor("#94A3B8"));
        versionBadge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        versionBadge.setTypeface(Typeface.MONOSPACE);
        versionBadge.setBackground(createRoundedRect("#162135", "#26354E", 99, 1));
        versionBadge.setPadding(dp(7), dp(1), dp(7), dp(1));
        LinearLayout.LayoutParams verLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        verLp.setMarginStart(dp(8));
        titleLine.addView(versionBadge, verLp);
        titleBox.addView(titleLine);

        TextView subtitleView = new TextView(this);
        subtitleView.setText("海信电视第三方桌面开机助手");
        subtitleView.setTextColor(Color.parseColor("#64748B"));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        titleBox.addView(subtitleView);

        brandRow.addView(titleBox, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        leftRail.addView(brandRow);

        // 2. Current Boot Target Card
        LinearLayout targetCard = new LinearLayout(this);
        targetCard.setOrientation(LinearLayout.VERTICAL);
        targetCard.setBackground(createRoundedRect("#141F33", "#253756", 12, 1));
        targetCard.setPadding(dp(14), dp(12), dp(14), dp(12));
        targetCardView = targetCard;

        TextView targetKicker = new TextView(this);
        targetKicker.setText("当前开机直达目标");
        targetKicker.setTextColor(Color.parseColor("#64748B"));
        targetKicker.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        targetCard.addView(targetKicker);

        LinearLayout targetContent = new LinearLayout(this);
        targetContent.setOrientation(LinearLayout.HORIZONTAL);
        targetContent.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tcLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tcLp.topMargin = dp(8);

        targetIconView = new ImageView(this);
        LinearLayout.LayoutParams tiLp = new LinearLayout.LayoutParams(dp(36), dp(36));
        tiLp.setMarginEnd(dp(10));
        targetContent.addView(targetIconView, tiLp);

        LinearLayout targetTexts = new LinearLayout(this);
        targetTexts.setOrientation(LinearLayout.VERTICAL);
        targetNameView = new TextView(this);
        targetNameView.setTextColor(Color.WHITE);
        targetNameView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f);
        targetNameView.setTypeface(Typeface.DEFAULT_BOLD);
        targetNameView.setSingleLine(true);
        targetNameView.setEllipsize(TextUtils.TruncateAt.END);
        targetTexts.addView(targetNameView);

        targetPkgView = new TextView(this);
        targetPkgView.setTextColor(Color.parseColor("#64748B"));
        targetPkgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        targetPkgView.setSingleLine(true);
        targetPkgView.setEllipsize(TextUtils.TruncateAt.END);
        targetTexts.addView(targetPkgView);

        targetContent.addView(targetTexts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        targetCard.addView(targetContent, tcLp);

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(16);
        leftRail.addView(targetCard, cardLp);

        // 3. System & Settings section label
        TextView railSectionLabel = new TextView(this);
        railSectionLabel.setText("系统与设置");
        railSectionLabel.setTextColor(Color.parseColor("#64748B"));
        railSectionLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        LinearLayout.LayoutParams rsLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rsLp.topMargin = dp(18);
        rsLp.bottomMargin = dp(8);
        leftRail.addView(railSectionLabel, rsLp);

        // Rail Row: Accessibility
        LinearLayout rowA11y = createRailStatusRow("无障碍自启", true);
        a11yDotView = rowA11y.getChildAt(0);
        a11yStatusText = (TextView) rowA11y.getChildAt(2);
        rowOneClickA11y = rowA11y;
        rowA11y.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onClickOneClickAccessibility();
            }
        });
        leftRail.addView(rowA11y, createRailItemLp(8));

        // Rail Row: ADB Debug
        LinearLayout rowAdb = createRailStatusRow("ADB 调试", true);
        adbDotView = rowAdb.getChildAt(0);
        adbStatusText = (TextView) rowAdb.getChildAt(2);
        rowAdb.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDeveloperOptions();
            }
        });
        leftRail.addView(rowAdb, createRailItemLp(8));

        // Rail Row: Transition Animation
        LinearLayout rowTransition = createRailStatusRow("开机过渡动画", false);
        transitionValueText = (TextView) rowTransition.getChildAt(1);
        rowTransition.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showTransitionSettingsDialog();
            }
        });
        leftRail.addView(rowTransition, createRailItemLp(12));

        // Rail Row: Primary Action - Launch Now
        TextView rowLaunch = new TextView(this);
        rowLaunch.setText("▶   立即测试启动");
        rowLaunch.setTextColor(Color.parseColor("#E0F2FE"));
        rowLaunch.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        rowLaunch.setTypeface(Typeface.DEFAULT_BOLD);
        rowLaunch.setGravity(Gravity.CENTER);
        rowLaunch.setPadding(dp(14), dp(11), dp(14), dp(11));
        rowLaunch.setBackground(createFocusCardDrawable("#132A46", "#1D4470", "#38BDF8", 10));
        rowLaunch.setFocusable(true);
        rowLaunch.setClickable(true);
        rowLaunch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String target = BootReceiver.getTargetPackage(MainActivity.this);
                if (TextUtils.isEmpty(target)) {
                    Toast.makeText(MainActivity.this,
                            "请先在右侧列表选择一个开机直达的桌面或应用", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (!BootReceiver.launchPackage(MainActivity.this, target)) {
                    Toast.makeText(MainActivity.this,
                            "启动失败，请确认目标应用已安装", Toast.LENGTH_SHORT).show();
                }
            }
        });
        leftRail.addView(rowLaunch, createRailItemLp(8));

        // Spacer pushes Check Update to bottom of rail
        View railSpacer = new View(this);
        leftRail.addView(railSpacer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Rail Footer: Check Update
        LinearLayout rowUpdate = createRailStatusRow("检查更新", false);
        TextView updateRight = (TextView) rowUpdate.getChildAt(1);
        updateRight.setText("v" + AppUpdater.getCurrentVersionName() + " ›");
        updateRight.setTextColor(Color.parseColor("#94A3B8"));
        rowUpdate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showCheckUpdateDialog();
            }
        });
        leftRail.addView(rowUpdate, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        root.addView(leftRail, railLp);

        // ================= RIGHT APP GRID PANE =================
        LinearLayout rightPane = new LinearLayout(this);
        rightPane.setOrientation(LinearLayout.VERTICAL);

        LinearLayout gridHeader = new LinearLayout(this);
        gridHeader.setOrientation(LinearLayout.HORIZONTAL);
        gridHeader.setGravity(Gravity.CENTER_VERTICAL);
        gridHeader.setPadding(dp(2), 0, dp(2), dp(12));

        TextView gridTitle = new TextView(this);
        gridTitle.setText("选择应用");
        gridTitle.setTextColor(Color.WHITE);
        gridTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        gridTitle.setTypeface(Typeface.DEFAULT_BOLD);
        gridHeader.addView(gridTitle);

        appCountView = new TextView(this);
        appCountView.setTextColor(Color.parseColor("#64748B"));
        appCountView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        LinearLayout.LayoutParams cntLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cntLp.setMarginStart(dp(10));
        gridHeader.addView(appCountView, cntLp);

        TextView gridHint = new TextView(this);
        gridHint.setText("方向键选择 · 确认键打开菜单");
        gridHint.setTextColor(Color.parseColor("#64748B"));
        gridHint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        gridHeader.addView(gridHint);

        rightPane.addView(gridHeader);

        appGridView = new GridView(this);
        appGridView.setNumColumns(2);
        appGridView.setHorizontalSpacing(dp(12));
        appGridView.setVerticalSpacing(dp(10));
        appGridView.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        appGridView.setBackgroundColor(Color.TRANSPARENT);
        appGridView.setSelector(createListFocusOverlay("#2638BDF8", "#38BDF8", 12));
        appGridView.setDrawSelectorOnTop(true);
        appGridView.setVerticalScrollBarEnabled(false);
        rightPane.addView(appGridView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        adapter = new ArrayAdapter<AppEntry>(this, 0, entries) {
            @Override
            public View getView(int position, View convertView, ViewGroup parent) {
                RowHolder holder;
                if (convertView == null) {
                    LinearLayout card = new LinearLayout(MainActivity.this);
                    card.setOrientation(LinearLayout.HORIZONTAL);
                    card.setGravity(Gravity.CENTER_VERTICAL);
                    card.setPadding(dp(14), dp(12), dp(14), dp(12));

                    ImageView iconView = new ImageView(MainActivity.this);
                    LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(dp(38), dp(38));
                    iconLp.setMarginEnd(dp(12));
                    card.addView(iconView, iconLp);

                    LinearLayout textCol = new LinearLayout(MainActivity.this);
                    textCol.setOrientation(LinearLayout.VERTICAL);
                    TextView labelView = new TextView(MainActivity.this);
                    labelView.setTextColor(Color.WHITE);
                    labelView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f);
                    labelView.setTypeface(Typeface.DEFAULT_BOLD);
                    labelView.setSingleLine(true);
                    labelView.setEllipsize(TextUtils.TruncateAt.END);
                    textCol.addView(labelView);

                    TextView pkgView = new TextView(MainActivity.this);
                    pkgView.setTextColor(Color.parseColor("#64748B"));
                    pkgView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                    pkgView.setSingleLine(true);
                    pkgView.setEllipsize(TextUtils.TruncateAt.END);
                    textCol.addView(pkgView);

                    card.addView(textCol, new LinearLayout.LayoutParams(
                            0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                    TextView tagView = new TextView(MainActivity.this);
                    tagView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
                    tagView.setSingleLine(true);
                    tagView.setPadding(dp(8), dp(3), dp(8), dp(3));
                    LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    tagLp.setMarginStart(dp(8));
                    card.addView(tagView, tagLp);

                    holder = new RowHolder(iconView, labelView, pkgView, tagView);
                    card.setTag(holder);
                    convertView = card;
                } else {
                    holder = (RowHolder) convertView.getTag();
                }

                AppEntry item = getItem(position);
                if (item != null) {
                    boolean isSelected = !TextUtils.isEmpty(cachedTargetPkg)
                            && cachedTargetPkg.equals(item.packageName);
                    holder.iconView.setImageDrawable(item.icon);
                    holder.iconView.setAlpha(item.enabled ? 1.0f : 0.45f);
                    holder.labelView.setText(item.label);
                    holder.labelView.setTextColor(item.enabled
                            ? Color.WHITE : Color.parseColor("#94A3B8"));
                    holder.pkgView.setText(item.packageName);

                    int styleState;
                    if (!item.enabled) {
                        styleState = item.isHome ? 1 : 2;
                    } else if (isSelected) {
                        styleState = item.isHome ? 3 : 4;
                    } else if (item.isHome) {
                        styleState = 5;
                    } else {
                        styleState = 6;
                    }

                    if (holder.styleState != styleState) {
                        holder.styleState = styleState;
                        if (styleState == 1 || styleState == 2) {
                            convertView.setBackground(createRoundedRect(
                                    "#0E1523", styleState == 1 ? "#4C1D24" : "#1A2538", 12, 1));
                            holder.tagView.setVisibility(View.VISIBLE);
                            holder.tagView.setText(styleState == 1 ? "桌面 · 已停用" : "已停用");
                            holder.tagView.setTextColor(Color.parseColor("#F87171"));
                            holder.tagView.setBackground(
                                    createRoundedRect("#3B161B", "#7F1D1D", 6, 1));
                        } else if (styleState == 3 || styleState == 4) {
                            convertView.setBackground(
                                    createRoundedRect("#132743", "#2B6CB0", 12, 1));
                            holder.tagView.setVisibility(View.VISIBLE);
                            holder.tagView.setText(styleState == 3 ? "桌面 · 开机目标" : "开机目标");
                            holder.tagView.setTextColor(Color.parseColor("#7DD3FC"));
                            holder.tagView.setBackground(
                                    createRoundedRect("#0F2942", "#38BDF8", 6, 1));
                        } else if (styleState == 5) {
                            convertView.setBackground(
                                    createRoundedRect("#101828", "#243052", 12, 1));
                            holder.tagView.setVisibility(View.VISIBLE);
                            holder.tagView.setText("桌面");
                            holder.tagView.setTextColor(Color.parseColor("#A5B4FC"));
                            holder.tagView.setBackground(
                                    createRoundedRect("#1E2542", "#6366F1", 6, 1));
                        } else {
                            convertView.setBackground(
                                    createRoundedRect("#101828", "#1C283E", 12, 1));
                            holder.tagView.setVisibility(View.GONE);
                        }
                    }
                }
                return convertView;
            }
        };

        appGridView.setAdapter(adapter);
        appGridView.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < entries.size()) {
                    showAppActionDialog(entries.get(position));
                }
            }
        });

        root.addView(rightPane, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));

        root.setAlpha(0f);
        frameRoot.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View splashOverlay = createSplashOverlay();
        frameRoot.addView(splashOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(frameRoot);
        runSplashAnimation(root, splashOverlay);
        handleInstallCommitIntent(getIntent());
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
                if (!isUiAlive()) return;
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
                                if (!isUiAlive()) return;
                                splashOverlay.setVisibility(View.GONE);
                                if (!entries.isEmpty()) {
                                    appGridView.requestFocus();
                                } else {
                                    rowOneClickA11y.requestFocus();
                                }
                            }
                        })
                        .start();
            }
        }, 720);
    }

    @Override
    protected void onResume() {
        super.onResume();
        BootReceiver.clearTargetIfUninstalled(this);
        String target = BootReceiver.getTargetPackage(this);
        BootReceiver.ensureBootReceiverEnabled(this);
        BootReceiver.syncDirectBootHomeComponent(this, target);
        boolean isLauncherTarget = !TextUtils.isEmpty(target)
                && !TextUtils.isEmpty(BootReceiver.findHomeActivityComponent(this, target));
        if (isLauncherTarget && isAdbEnabled()) {
            ResolveInfo currentHome = getPackageManager().resolveActivity(
                    new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0);
            String currentHomePkg = (currentHome != null && currentHome.activityInfo != null)
                    ? currentHome.activityInfo.packageName : "";
            String expectedHomePkg = getPackageName();
            if (!expectedHomePkg.equals(currentHomePkg)) {
                BootReceiver.syncSystemBootConfigAsync(this, target, null);
            }
        }
        loadLaunchableApps();
        refreshStatusUi();
        if (isAccessibilityServiceEnabled()) {
            BootReceiver.setAccessibilityDesired(this, true);
        } else if (!autoEnableInProgress && BootReceiver.isAccessibilityDesired(this) && isAdbEnabled()) {
            BootReceiver.trySelfHealAccessibilityAsync(this, new Runnable() {
                @Override
                public void run() {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isUiAlive()) {
                                refreshStatusUi();
                            }
                        }
                    });
                }
            });
        }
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
                    "检测到调试模式未开启，请先点击左侧「ADB 调试」打开调试模式",
                    Toast.LENGTH_LONG).show();
            openDeveloperOptions();
            return;
        }
        enableViaLocalAdbAsync();
    }

    private LinearLayout createRailStatusRow(String title, boolean withStatusDot) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(11), dp(14), dp(11));
        row.setBackground(createFocusCardDrawable("#141E30", "#1C3252", "#38BDF8", 10));
        row.setFocusable(true);
        row.setClickable(true);

        if (withStatusDot) {
            View dot = new View(this);
            LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(dp(8), dp(8));
            dotLp.setMarginEnd(dp(10));
            row.addView(dot, dotLp);
        }

        TextView label = new TextView(this);
        label.setText(title);
        label.setTextColor(Color.parseColor("#E2E8F0"));
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        label.setSingleLine(true);
        row.addView(label, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView value = new TextView(this);
        value.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        value.setSingleLine(true);
        row.addView(value);

        return row;
    }

    private LinearLayout.LayoutParams createRailItemLp(int bottomMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(bottomMarginDp);
        return lp;
    }

    private void setDotColor(View dot, String hexColor) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(Color.parseColor(hexColor));
        dot.setBackground(d);
    }

    private void refreshStatusUi() {
        refreshStatusUi(true);
    }

    private void refreshStatusUi(boolean resort) {
        boolean adbOn = isAdbEnabled();
        boolean a11yOn = isAccessibilityServiceEnabled();

        setDotColor(a11yDotView, a11yOn ? "#4ADE80" : "#FBBF24");
        if (autoEnableInProgress) {
            a11yStatusText.setText("连接中...");
            a11yStatusText.setTextColor(Color.parseColor("#93C5FD"));
        } else {
            a11yStatusText.setText(a11yOn ? "已开启" : "点击开启 ›");
            a11yStatusText.setTextColor(Color.parseColor(a11yOn ? "#4ADE80" : "#FBBF24"));
        }

        boolean animOn = TransitionConfig.isEnabled(this);
        setDotColor(adbDotView, adbOn ? "#4ADE80" : "#FBBF24");
        adbStatusText.setText(adbOn ? "已开启" : "去开启 ›");
        adbStatusText.setTextColor(Color.parseColor(adbOn ? "#4ADE80" : "#FBBF24"));

        transitionValueText.setText(animOn
                ? TransitionConfig.getStyleDisplayName(this) + " ›"
                : "已关闭 ›");
        transitionValueText.setTextColor(Color.parseColor(animOn ? "#93C5FD" : "#64748B"));

        String targetPkg = BootReceiver.getTargetPackage(this);
        cachedTargetPkg = targetPkg != null ? targetPkg : "";
        if (TextUtils.isEmpty(targetPkg)) {
            targetCardView.setBackground(createRoundedRect("#131C2D", "#1E293B", 12, 1));
            targetIconView.setVisibility(View.GONE);
            targetNameView.setText("未设置目标应用");
            targetNameView.setTextColor(Color.parseColor("#94A3B8"));
            targetPkgView.setText("在右侧选择第三方桌面或应用");
        } else {
            AppEntry targetEntry = findEntryForPackage(targetPkg);
            targetCardView.setBackground(createRoundedRect("#132743", "#2B6CB0", 12, 1));
            if (targetEntry != null && targetEntry.icon != null) {
                targetIconView.setVisibility(View.VISIBLE);
                targetIconView.setImageDrawable(targetEntry.icon);
            } else {
                targetIconView.setVisibility(View.GONE);
            }
            targetNameView.setText(targetEntry != null ? targetEntry.label : targetPkg);
            targetNameView.setTextColor(Color.WHITE);
            targetPkgView.setText(targetPkg);
        }

        if (resort) {
            sortAppList(entries, cachedTargetPkg);
        }
        appCountView.setText("共 " + entries.size() + " 个");
        adapter.notifyDataSetChanged();
    }

    private AppEntry findEntryForPackage(String pkg) {
        for (AppEntry entry : entries) {
            if (pkg.equals(entry.packageName)) {
                return entry;
            }
        }
        return null;
    }

    private static void sortAppList(List<AppEntry> list, final String targetPkg) {
        final Collator collator = Collator.getInstance(Locale.getDefault());
        Collections.sort(list, new Comparator<AppEntry>() {
            @Override
            public int compare(AppEntry a, AppEntry b) {
                boolean aTarget = !TextUtils.isEmpty(targetPkg) && targetPkg.equals(a.packageName);
                boolean bTarget = !TextUtils.isEmpty(targetPkg) && targetPkg.equals(b.packageName);
                if (aTarget != bTarget) return aTarget ? -1 : 1;
                if (a.enabled != b.enabled) return a.enabled ? -1 : 1;
                if (a.isHome != b.isHome) return a.isHome ? -1 : 1;
                return collator.compare(a.label, b.label);
            }
        });
    }

    private void loadLaunchableApps() {
        final int seq = ++appsLoadSeq;
        final String targetPkg = BootReceiver.getTargetPackage(this);
        final Context appCtx = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                PackageManager pm = appCtx.getPackageManager();
                Set<String> homePackages = new HashSet<>();
                List<ResolveInfo> homeList = pm.queryIntentActivities(
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
                        PackageManager.MATCH_DISABLED_COMPONENTS);
                for (ResolveInfo info : homeList) {
                    if (info.activityInfo != null) {
                        homePackages.add(info.activityInfo.packageName);
                    }
                }

                Map<String, AppEntry> found = new LinkedHashMap<>();
                Intent[] queries = new Intent[]{
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER),
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                        new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                };

                for (Intent query : queries) {
                    List<ResolveInfo> list = pm.queryIntentActivities(
                            query, PackageManager.MATCH_DISABLED_COMPONENTS);
                    for (ResolveInfo info : list) {
                        if (info.activityInfo == null) continue;
                        String pkg = info.activityInfo.packageName;
                        if (appCtx.getPackageName().equals(pkg) || found.containsKey(pkg)) continue;
                        String label = info.loadLabel(pm).toString();
                        Drawable icon = info.loadIcon(pm);
                        boolean appEnabled = info.activityInfo.applicationInfo.enabled;
                        found.put(pkg, new AppEntry(label, pkg, icon, appEnabled, homePackages.contains(pkg)));
                    }
                }

                final List<AppEntry> sorted = new ArrayList<>(found.values());
                sortAppList(sorted, targetPkg);

                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (seq != appsLoadSeq || !isUiAlive()) return;
                        entries.clear();
                        entries.addAll(sorted);
                        refreshStatusUi(false);
                    }
                });
            }
        }, "tvboot-load-apps").start();
    }

    private void showTransitionSettingsDialog() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(createRoundedRect("#111A2E", "#2A3A58", 16, 1));
        card.setPadding(dp(24), dp(20), dp(24), dp(20));

        TextView title = new TextView(this);
        title.setText("开机过渡动画设置");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        final TextView desc = new TextView(this);
        desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        LinearLayout.LayoutParams descLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        descLp.topMargin = dp(4);
        descLp.bottomMargin = dp(14);
        card.addView(desc, descLp);

        ScrollView scroll = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        // 1. Focusable Switch row (toggled via D-pad center/click, updated in-place)
        final LinearLayout switchRow = new LinearLayout(this);
        switchRow.setOrientation(LinearLayout.HORIZONTAL);
        switchRow.setGravity(Gravity.CENTER_VERTICAL);
        switchRow.setFocusable(true);
        switchRow.setClickable(true);
        switchRow.setPadding(dp(18), dp(12), dp(18), dp(12));
        switchRow.setBackground(createFocusCardDrawable("#182235", "#24344D", "#38BDF8", 10));

        final TextView switchLabel = new TextView(this);
        switchLabel.setText("启用开机过渡动画");
        switchLabel.setTextColor(Color.WHITE);
        switchLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        switchLabel.setTypeface(Typeface.DEFAULT_BOLD);
        switchRow.addView(switchLabel, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        final Switch toggleSwitch = new Switch(this);
        toggleSwitch.setFocusable(false);
        toggleSwitch.setClickable(false);
        switchRow.addView(toggleSwitch);
        list.addView(switchRow, createDialogBtnParams());

        // 2. Options container (shown/hidden in-place without recreating dialog)
        final LinearLayout optionsContainer = new LinearLayout(this);
        optionsContainer.setOrientation(LinearLayout.VERTICAL);

        final List<String[]> presetList = new ArrayList<>();
        presetList.add(new String[]{TransitionConfig.STYLE_ORBITAL_GLOW, "流光星环"});
        presetList.add(new String[]{TransitionConfig.STYLE_AURORA_WAVE, "星轨双环"});
        presetList.add(new String[]{TransitionConfig.STYLE_SOUND_BARS, "律动声波"});
        presetList.add(new String[]{TransitionConfig.STYLE_RIPPLE_RINGS, "静谧涟漪"});
        presetList.add(new String[]{TransitionConfig.STYLE_INFINITY_GLOW, "光语矩阵"});
        presetList.add(new String[]{TransitionConfig.STYLE_MINIMAL_PULSE, "极简呼吸"});
        if (SystemBootFrameLoader.isAvailable(this)) {
            presetList.add(new String[]{TransitionConfig.STYLE_SYSTEM_BOOT_FRAME, "系统开机画面"});
        }
        final String[][] presets = presetList.toArray(new String[0][]);
        final Button[] presetButtons = new Button[presets.length];
        final Button btnEditText = createDialogButton("");

        final Runnable updateDialogUi = new Runnable() {
            @Override
            public void run() {
                boolean enabled = TransitionConfig.isEnabled(MainActivity.this);
                String currentStyle = TransitionConfig.getStyle(MainActivity.this);
                String labelText = TransitionConfig.getLabelText(MainActivity.this);

                toggleSwitch.setChecked(enabled);
                desc.setText(enabled
                        ? "当前状态：已开启 · 效果：" + TransitionConfig.getStyleLabel(currentStyle)
                        : "当前状态：已关闭 · 冷启动将静默跳过自带桌面，直接进入目标桌面（按返回键退出）");
                desc.setTextColor(enabled ? Color.parseColor("#86EFAC") : Color.parseColor("#FCA5A5"));
                optionsContainer.setVisibility(enabled ? View.VISIBLE : View.GONE);

                for (int i = 0; i < presets.length; i++) {
                    boolean selected = presets[i][0].equals(currentStyle);
                    presetButtons[i].setText((selected ? "✓ " : "    ") + presets[i][1]
                            + (selected ? "（当前）" : ""));
                    presetButtons[i].setTextColor(selected ? Color.parseColor("#38BDF8") : Color.WHITE);
                }

                boolean isSystemBootFrame = TransitionConfig.STYLE_SYSTEM_BOOT_FRAME.equals(currentStyle);
                if (isSystemBootFrame) {
                    btnEditText.setVisibility(View.GONE);
                } else {
                    btnEditText.setVisibility(View.VISIBLE);
                    String displayLabel = TextUtils.isEmpty(labelText) ? "（不显示文字）" : labelText;
                    btnEditText.setText("✎ 启动提示文字：" + displayLabel);
                }
            }
        };

        switchRow.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean next = !TransitionConfig.isEnabled(MainActivity.this);
                TransitionConfig.setEnabled(MainActivity.this, next);
                refreshStatusUi();
                updateDialogUi.run();
            }
        });

        for (int i = 0; i < presets.length; i++) {
            final String styleKey = presets[i][0];
            Button btnPreset = createDialogButton("");
            btnPreset.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (TransitionConfig.STYLE_SYSTEM_BOOT_FRAME.equals(styleKey)) {
                        SystemBootFrameLoader.prewarmCacheAsync(MainActivity.this);
                    }
                    TransitionConfig.setStyle(MainActivity.this, styleKey);
                    refreshStatusUi();
                    updateDialogUi.run();
                }
            });
            presetButtons[i] = btnPreset;
            optionsContainer.addView(btnPreset, createDialogBtnParams());
        }

        btnEditText.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showEditTransitionTextDialog(updateDialogUi);
            }
        });
        optionsContainer.addView(btnEditText, createDialogBtnParams());

        // Keep dialog open when launching preview so Back returns straight to this settings dialog
        Button btnPreview = createDialogButton("▶ 立即预览当前过渡效果");
        btnPreview.setTextColor(Color.parseColor("#4ADE80"));
        btnPreview.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, TransitionPreviewActivity.class));
            }
        });
        optionsContainer.addView(btnPreview, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        list.addView(optionsContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        updateDialogUi.run();

        scroll.addView(list);
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        dialog.setContentView(card);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(dp(480), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
        switchRow.post(new Runnable() {
            @Override
            public void run() {
                switchRow.requestFocus();
            }
        });
    }

    private void showEditTransitionTextDialog(final Runnable onUpdated) {
        final Dialog editDialog = new Dialog(this);
        editDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(createRoundedRect("#111A2E", "#2A3A58", 16, 1));
        card.setPadding(dp(24), dp(20), dp(24), dp(20));

        TextView title = new TextView(this);
        title.setText("设置启动提示文字");
        title.setTextColor(Color.WHITE);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        TextView hint = new TextView(this);
        hint.setText("留空则仅显示纯动画，默认文字为「" + TransitionConfig.DEFAULT_LABEL_TEXT + "」");
        hint.setTextColor(Color.parseColor("#94A3B8"));
        hint.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        LinearLayout.LayoutParams hintLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hintLp.topMargin = dp(4);
        hintLp.bottomMargin = dp(12);
        card.addView(hint, hintLp);

        final EditText input = new EditText(this);
        input.setText(TransitionConfig.getLabelText(this));
        input.setSelection(input.getText().length());
        input.setSingleLine(true);
        input.setTextColor(Color.WHITE);
        input.setHint(TransitionConfig.DEFAULT_LABEL_TEXT);
        input.setHintTextColor(Color.parseColor("#64748B"));
        input.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        input.setBackground(createRoundedRect("#0B1220", "#38BDF8", 10, 1));
        input.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams inputLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        inputLp.bottomMargin = dp(14);
        card.addView(input, inputLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        Button btnSave = createActionButton("保存");
        btnSave.setTextColor(Color.parseColor("#4ADE80"));
        btnSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                TransitionConfig.setLabelText(MainActivity.this, input.getText().toString());
                if (onUpdated != null) {
                    onUpdated.run();
                }
                editDialog.dismiss();
            }
        });

        Button btnReset = createActionButton("恢复默认");
        btnReset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                TransitionConfig.setLabelText(MainActivity.this, TransitionConfig.DEFAULT_LABEL_TEXT);
                if (onUpdated != null) {
                    onUpdated.run();
                }
                editDialog.dismiss();
            }
        });

        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMarginEnd(dp(10));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(btnSave, lp1);
        btnRow.addView(btnReset, lp2);
        card.addView(btnRow);

        editDialog.setContentView(card);
        if (editDialog.getWindow() != null) {
            editDialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            editDialog.getWindow().setLayout(dp(440), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        editDialog.show();
        input.post(new Runnable() {
            @Override
            public void run() {
                input.requestFocus();
            }
        });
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
        pkgView.setText(item.isHome ? (item.packageName + "  ·  桌面应用") : item.packageName);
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

        LinearLayout.LayoutParams lastBtnLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);

        if (item.enabled) {
            final boolean isCurrentTarget = item.packageName.equals(
                    BootReceiver.getTargetPackage(this));
            String setTargetLabel = isCurrentTarget
                    ? "取消开机直达"
                    : (item.isHome ? "设为开机直达目标（同步主页键）" : "设为开机直达目标");
            Button btnSetTarget = createDialogButton(setTargetLabel);
            if (!isCurrentTarget) {
                btnSetTarget.setTextColor(Color.parseColor("#7DD3FC"));
            }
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

            Button btnLaunch = createDialogButton("立即启动该应用");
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
                Button btnAllowRestricted = createDialogButton("允许受限设置（无障碍/按键）");
                btnAllowRestricted.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        dialog.dismiss();
                        allowRestrictedSettingsViaAdb(item);
                    }
                });
                card.addView(btnAllowRestricted, createDialogBtnParams());
            }

            Button btnDisable = createDialogButton(item.isHome ? "停用该桌面应用" : "停用该应用");
            btnDisable.setTextColor(Color.parseColor(item.isHome ? "#FCA5A5" : "#CBD5E1"));
            btnDisable.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    if (item.isHome) {
                        showDisableHomeConfirmDialog(item);
                    } else {
                        toggleAppEnabledViaAdb(item);
                    }
                }
            });
            card.addView(btnDisable, lastBtnLp);
        } else {
            Button btnEnable = createDialogButton("启用该应用");
            btnEnable.setTextColor(Color.parseColor("#4ADE80"));
            btnEnable.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    dialog.dismiss();
                    toggleAppEnabledViaAdb(item);
                }
            });
            card.addView(btnEnable, lastBtnLp);
        }

        dialog.setContentView(card);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            dialog.getWindow().setLayout(dp(420), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    private void showDisableHomeConfirmDialog(final AppEntry item) {
        final Dialog confirmDialog = new Dialog(this);
        confirmDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(createRoundedRect("#111A2B", "#7F1D1D", 14, 1));
        card.setPadding(dp(24), dp(22), dp(24), dp(20));

        TextView title = new TextView(this);
        title.setText("确认停用桌面应用？");
        title.setTextColor(Color.parseColor("#FCA5A5"));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(title);

        TextView msg = new TextView(this);
        msg.setText("「" + item.label + "」属于桌面类应用（Launcher）。\n\n"
                + "停用后可能导致系统缺少默认桌面，或在卸载其他第三方桌面后无法回到主界面。"
                + "请确认电视上至少保留一个可正常使用的桌面后再继续。");
        msg.setTextColor(Color.parseColor("#CBD5E1"));
        msg.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        msg.setLineSpacing(dp(3), 1.0f);
        LinearLayout.LayoutParams msgLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        msgLp.topMargin = dp(12);
        msgLp.bottomMargin = dp(18);
        card.addView(msg, msgLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);

        Button btnCancel = createActionButton("取消");
        btnCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDialog.dismiss();
            }
        });

        Button btnConfirm = createActionButton("仍然停用");
        btnConfirm.setTextColor(Color.parseColor("#F87171"));
        btnConfirm.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmDialog.dismiss();
                toggleAppEnabledViaAdb(item);
            }
        });

        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp1.setMarginEnd(dp(10));
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(btnCancel, lp1);
        btnRow.addView(btnConfirm, lp2);
        card.addView(btnRow);

        confirmDialog.setContentView(card);
        if (confirmDialog.getWindow() != null) {
            confirmDialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            confirmDialog.getWindow().setLayout(dp(460), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        confirmDialog.show();
        btnCancel.requestFocus();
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
        if (!BootReceiver.isSafeShellToken(item.packageName)) {
            Toast.makeText(this, "包名格式异常，已取消操作", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "正在通过本机 ADB 为 " + item.label + " 允许受限设置...",
                Toast.LENGTH_SHORT).show();

        final Context appCtx = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                LocalAdbClient adb = null;
                try {
                    adb = new LocalAdbClient(appCtx);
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
                            if (!isUiAlive()) return;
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
                            if (!isUiAlive()) return;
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
        if (!BootReceiver.isSafeShellToken(item.packageName)) {
            Toast.makeText(this, "包名格式异常，已取消操作", Toast.LENGTH_SHORT).show();
            return;
        }
        final boolean targetEnable = !item.enabled;
        final String actionName = targetEnable ? "启用" : "停用";
        Toast.makeText(this, "正在通过本机 ADB " + actionName + " " + item.label + "...",
                Toast.LENGTH_SHORT).show();

        final Context appCtx = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                LocalAdbClient adb = null;
                try {
                    adb = new LocalAdbClient(appCtx);
                    adb.connect("127.0.0.1", LOCAL_ADB_PORT, LOCAL_ADB_TIMEOUT_MS);
                    String cmd = targetEnable
                            ? "pm enable " + item.packageName
                            : "pm disable-user --user 0 " + item.packageName;
                    final String result = adb.runShell(cmd);
                    Log.i(TAG, "ADB " + cmd + " -> " + result);

                    if (!targetEnable && item.packageName.equals(BootReceiver.getTargetPackage(appCtx))) {
                        BootReceiver.setTargetPackage(appCtx, "");
                        BootReceiver.syncSystemBootConfigAsync(appCtx, "", item.packageName);
                    }

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!isUiAlive()) return;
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
                            if (!isUiAlive()) return;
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

    private void enableViaLocalAdbAsync() {
        autoEnableInProgress = true;
        refreshStatusUi();
        Toast.makeText(this,
                "正在尝试通过本机 ADB 开启无障碍，若弹出授权框请点击允许",
                Toast.LENGTH_LONG).show();

        final Context appCtx = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                LocalAdbClient adb = null;
                try {
                    adb = new LocalAdbClient(appCtx);
                    adb.connect("127.0.0.1", LOCAL_ADB_PORT, LOCAL_ADB_TIMEOUT_MS);
                    BootReceiver.hardenAndEnableAccessibility(adb, appCtx, true);
                    BootReceiver.setAccessibilityDesired(appCtx, true);
                    Log.i(TAG, "Enabled accessibility service via local ADB");

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!isUiAlive()) return;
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
                            if (!isUiAlive()) return;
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
        return BootReceiver.isAccessibilityServiceEnabled(this);
    }

    private boolean isUiAlive() {
        return !isFinishing()
                && (Build.VERSION.SDK_INT < Build.VERSION_CODES.JELLY_BEAN_MR1 || !isDestroyed());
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

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleInstallCommitIntent(intent);
    }

    private void handleInstallCommitIntent(Intent intent) {
        if (intent == null || !AppUpdater.ACTION_INSTALL_COMMIT.equals(intent.getAction())) {
            return;
        }
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                try {
                    startActivity(confirm);
                } catch (Exception e) {
                    Log.e(TAG, "Failed to launch install confirmation", e);
                    Toast.makeText(this, "无法调起系统安装界面：" + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            Toast.makeText(this, "更新安装成功", Toast.LENGTH_SHORT).show();
        } else if (status != PackageInstaller.STATUS_FAILURE_ABORTED) {
            String msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            Log.w(TAG, "Install commit failed status=" + status + " msg=" + msg);
            Toast.makeText(this, "安装未完成：" + (TextUtils.isEmpty(msg) ? ("错误码 " + status) : msg),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void showCheckUpdateDialog() {
        final Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setBackground(createRoundedRect("#111827", "#26334D", 16, 1));
        container.setPadding(dp(26), dp(22), dp(26), dp(22));

        TextView titleView = new TextView(this);
        titleView.setText("检查更新");
        titleView.setTextColor(Color.WHITE);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        container.addView(titleView);

        TextView currentVerView = new TextView(this);
        currentVerView.setText("当前版本：v" + AppUpdater.getCurrentVersionName());
        currentVerView.setTextColor(Color.parseColor("#94A3B8"));
        currentVerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        currentVerView.setPadding(0, dp(4), 0, dp(14));
        container.addView(currentVerView);

        final TextView statusView = new TextView(this);
        statusView.setText("正在连接 GitHub 检查最新版本...");
        statusView.setTextColor(Color.parseColor("#E2E8F0"));
        statusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        container.addView(statusView);

        final ScrollView notesScroll = new ScrollView(this);
        notesScroll.setVisibility(View.GONE);
        notesScroll.setBackground(createRoundedRect("#0B1220", "#1E293B", 10, 1));
        notesScroll.setPadding(dp(14), dp(10), dp(14), dp(10));
        final TextView notesView = new TextView(this);
        notesView.setTextColor(Color.parseColor("#CBD5E1"));
        notesView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        notesView.setLineSpacing(dp(3), 1.0f);
        notesScroll.addView(notesView);
        LinearLayout.LayoutParams notesLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(140));
        notesLp.topMargin = dp(12);
        container.addView(notesScroll, notesLp);

        final ProgressBar progressBar = new ProgressBar(
                this, null, android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);
        progressBar.setVisibility(View.GONE);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(8));
        pbLp.topMargin = dp(14);
        container.addView(progressBar, pbLp);

        final TextView progressText = new TextView(this);
        progressText.setTextColor(Color.parseColor("#93C5FD"));
        progressText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        progressText.setVisibility(View.GONE);
        progressText.setPadding(0, dp(6), 0, 0);
        container.addView(progressText);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams btnRowLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        btnRowLp.topMargin = dp(18);

        final Button primaryBtn = createActionButton("立即下载并安装");
        primaryBtn.setVisibility(View.GONE);
        LinearLayout.LayoutParams pLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        pLp.setMarginEnd(dp(10));
        btnRow.addView(primaryBtn, pLp);

        final Button closeBtn = createActionButton("关闭");
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dialog.dismiss();
            }
        });
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btnRow.addView(closeBtn, cLp);
        container.addView(btnRow, btnRowLp);

        dialog.setContentView(container);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(dp(500), ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        final AtomicBoolean dialogDismissed = new AtomicBoolean(false);
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(DialogInterface d) {
                dialogDismissed.set(true);
            }
        });
        dialog.show();
        closeBtn.requestFocus();

        final Runnable[] runCheckHolder = new Runnable[1];
        runCheckHolder[0] = new Runnable() {
            @Override
            public void run() {
                statusView.setText("正在连接 GitHub 检查最新版本...");
                statusView.setTextColor(Color.parseColor("#E2E8F0"));
                notesScroll.setVisibility(View.GONE);
                primaryBtn.setVisibility(View.GONE);
                progressBar.setVisibility(View.GONE);
                progressText.setVisibility(View.GONE);

                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            final AppUpdater.ReleaseInfo info = AppUpdater.fetchLatestRelease();
                            final boolean hasUpdate = AppUpdater.isNewerVersion(
                                    info.versionName, AppUpdater.getCurrentVersionName());
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (!isUiAlive() || !dialog.isShowing()) return;
                                    if (hasUpdate) {
                                        statusView.setText("发现新版本：" + info.tagName);
                                        statusView.setTextColor(Color.parseColor("#38BDF8"));
                                        if (!TextUtils.isEmpty(info.releaseNotes)) {
                                            notesView.setText(info.releaseNotes);
                                            notesScroll.setVisibility(View.VISIBLE);
                                        }
                                        if (!TextUtils.isEmpty(info.apkUrl)) {
                                            primaryBtn.setText("立即下载并安装");
                                            primaryBtn.setEnabled(true);
                                            primaryBtn.setVisibility(View.VISIBLE);
                                            primaryBtn.setOnClickListener(new View.OnClickListener() {
                                                @Override
                                                public void onClick(View v) {
                                                    startUpdateDownloadAndInstall(
                                                            dialog, dialogDismissed, info, statusView,
                                                            progressBar, progressText, primaryBtn);
                                                }
                                            });
                                            primaryBtn.requestFocus();
                                        }
                                    } else {
                                        statusView.setText("当前已是最新版本（最新：" + info.tagName + "）");
                                        statusView.setTextColor(Color.parseColor("#4ADE80"));
                                        closeBtn.requestFocus();
                                    }
                                }
                            });
                        } catch (final Exception e) {
                            Log.w(TAG, "Check update failed", e);
                            runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    if (!isUiAlive() || !dialog.isShowing()) return;
                                    statusView.setText("检查更新失败：" + e.getMessage()
                                            + "\n请确认电视网络可访问 GitHub。");
                                    statusView.setTextColor(Color.parseColor("#FBBF24"));
                                    primaryBtn.setText("重试");
                                    primaryBtn.setEnabled(true);
                                    primaryBtn.setVisibility(View.VISIBLE);
                                    primaryBtn.setOnClickListener(new View.OnClickListener() {
                                        @Override
                                        public void onClick(View v) {
                                            runCheckHolder[0].run();
                                        }
                                    });
                                    primaryBtn.requestFocus();
                                }
                            });
                        }
                    }
                }, "tvboot-check-update").start();
            }
        };
        runCheckHolder[0].run();
    }

    private void startUpdateDownloadAndInstall(
            final Dialog dialog,
            final AtomicBoolean cancelled,
            final AppUpdater.ReleaseInfo info,
            final TextView statusView,
            final ProgressBar progressBar,
            final TextView progressText,
            final Button primaryBtn) {
        primaryBtn.setEnabled(false);
        primaryBtn.setText("正在下载...");
        statusView.setText("正在下载 " + info.tagName + " ...");
        statusView.setTextColor(Color.parseColor("#93C5FD"));
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(info.apkSize <= 0);
        progressBar.setProgress(0);
        progressText.setVisibility(View.VISIBLE);
        progressText.setText("准备下载...");

        final Context appCtx = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    // On Android 8+, ensure unknown-sources install permission is granted.
                    // If local ADB is available, grant it silently so TV users don't get stuck.
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            && !appCtx.getPackageManager().canRequestPackageInstalls()) {
                        if (isAdbEnabled()) {
                            LocalAdbClient adb = null;
                            try {
                                adb = new LocalAdbClient(appCtx);
                                adb.connect("127.0.0.1", LOCAL_ADB_PORT, 8000);
                                adb.runShell("appops set " + appCtx.getPackageName()
                                        + " REQUEST_INSTALL_PACKAGES allow");
                            } catch (Exception ignored) {
                            } finally {
                                if (adb != null) {
                                    adb.close();
                                }
                            }
                        }
                    }

                    final File apkFile = AppUpdater.downloadApk(
                            appCtx, info.apkUrl, info.apkSize, cancelled,
                            new AppUpdater.ProgressListener() {
                                @Override
                                public void onProgress(final long downloaded, final long total) {
                                    runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (!isUiAlive() || !dialog.isShowing()) return;
                                            if (total > 0) {
                                                int pct = (int) Math.min(100, (downloaded * 100L) / total);
                                                progressBar.setIndeterminate(false);
                                                progressBar.setProgress(pct);
                                                progressText.setText(String.format(Locale.US,
                                                        "已下载 %d%%（%.2f / %.2f MB）",
                                                        pct,
                                                        downloaded / 1048576.0,
                                                        total / 1048576.0));
                                            } else {
                                                progressBar.setIndeterminate(true);
                                                progressText.setText(String.format(Locale.US,
                                                        "已下载 %.2f MB",
                                                        downloaded / 1048576.0));
                                            }
                                        }
                                    });
                                }
                            });

                    if (cancelled.get()) {
                        return;
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            && !appCtx.getPackageManager().canRequestPackageInstalls()) {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (!isUiAlive() || !dialog.isShowing()) return;
                                statusView.setText("安装包已下载，请先允许本应用「安装未知应用」，授权后再次点击安装。");
                                statusView.setTextColor(Color.parseColor("#FBBF24"));
                                primaryBtn.setEnabled(true);
                                primaryBtn.setText("前往授权 / 立即安装");
                                primaryBtn.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                                                && !getPackageManager().canRequestPackageInstalls()) {
                                            try {
                                                Intent permIntent = new Intent(
                                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                        Uri.parse("package:" + getPackageName()));
                                                startActivity(permIntent);
                                            } catch (Exception ex) {
                                                Toast.makeText(MainActivity.this,
                                                        "无法打开授权页，请在系统设置中允许安装未知应用",
                                                        Toast.LENGTH_LONG).show();
                                            }
                                            return;
                                        }
                                        if (apkFile.exists() && apkFile.length() > 0) {
                                            commitDownloadedApkAsync(
                                                    dialog, cancelled, apkFile, statusView,
                                                    progressBar, primaryBtn);
                                        } else {
                                            startUpdateDownloadAndInstall(
                                                    dialog, cancelled, info, statusView,
                                                    progressBar, progressText, primaryBtn);
                                        }
                                    }
                                });
                            }
                        });
                        return;
                    }

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isUiAlive() && dialog.isShowing()) {
                                statusView.setText("下载完成，正在调起系统安装...");
                                progressBar.setIndeterminate(true);
                            }
                        }
                    });

                    if (cancelled.get()) {
                        return;
                    }
                    AppUpdater.installApkWithPackageInstaller(appCtx, apkFile);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isUiAlive() && dialog.isShowing()) {
                                dialog.dismiss();
                            }
                        }
                    });
                } catch (AppUpdater.DownloadCancelledException ignored) {
                    Log.i(TAG, "Update download cancelled by user");
                } catch (final Exception e) {
                    Log.e(TAG, "Update download/install failed", e);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!isUiAlive() || !dialog.isShowing()) return;
                            statusView.setText("更新失败：" + e.getMessage());
                            statusView.setTextColor(Color.parseColor("#F87171"));
                            progressBar.setVisibility(View.GONE);
                            primaryBtn.setEnabled(true);
                            primaryBtn.setText("重试下载");
                        }
                    });
                }
            }
        }, "tvboot-download-update").start();
    }

    private void commitDownloadedApkAsync(
            final Dialog dialog,
            final AtomicBoolean cancelled,
            final File apkFile,
            final TextView statusView,
            final ProgressBar progressBar,
            final Button primaryBtn) {
        primaryBtn.setEnabled(false);
        statusView.setText("正在调起系统安装...");
        statusView.setTextColor(Color.parseColor("#93C5FD"));
        progressBar.setVisibility(View.VISIBLE);
        progressBar.setIndeterminate(true);
        final Context appCtx = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    if (cancelled.get()) return;
                    AppUpdater.installApkWithPackageInstaller(appCtx, apkFile);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isUiAlive() && dialog.isShowing()) {
                                dialog.dismiss();
                            }
                        }
                    });
                } catch (final Exception e) {
                    Log.e(TAG, "Install downloaded APK failed", e);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!isUiAlive() || !dialog.isShowing()) return;
                            statusView.setText("安装调起失败：" + e.getMessage());
                            statusView.setTextColor(Color.parseColor("#F87171"));
                            progressBar.setVisibility(View.GONE);
                            primaryBtn.setEnabled(true);
                            primaryBtn.setText("重试安装");
                        }
                    });
                }
            }
        }, "tvboot-commit-update").start();
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static class RowHolder {
        final ImageView iconView;
        final TextView labelView;
        final TextView pkgView;
        final TextView tagView;
        int styleState = 0;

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
        final boolean isHome;

        AppEntry(String label, String packageName, Drawable icon, boolean enabled, boolean isHome) {
            this.label = label;
            this.packageName = packageName;
            this.icon = icon;
            this.enabled = enabled;
            this.isHome = isHome;
        }
    }
}
